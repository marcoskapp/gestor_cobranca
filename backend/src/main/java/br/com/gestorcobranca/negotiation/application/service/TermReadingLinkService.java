package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.TermReadingLinkProperties;
import br.com.gestorcobranca.negotiation.application.port.in.TermReadingLinkUseCases;
import br.com.gestorcobranca.negotiation.application.port.out.NegotiationLocks;
import br.com.gestorcobranca.negotiation.application.port.out.TermLinkRoutes;
import br.com.gestorcobranca.negotiation.application.port.spi.TermReadingMessenger;
import br.com.gestorcobranca.negotiation.application.service.ProposalEvaluator.Result;
import br.com.gestorcobranca.negotiation.domain.model.proposal.Proposal;
import br.com.gestorcobranca.negotiation.domain.model.proposal.ProposalStatus;
import br.com.gestorcobranca.negotiation.domain.model.term.TermReadingLink;
import br.com.gestorcobranca.negotiation.domain.repository.ProposalRepository;
import br.com.gestorcobranca.negotiation.domain.repository.TermReadingLinkRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Link de leitura do termo de acordo. A emissão (autenticada, por quem tem alçada sobre a proposta) reavalia a
 * proposta, monta o termo com o documento mascarado, guarda o PDF e devolve a URL com o token no fragmento; o banco
 * guarda só o SHA-256 do token. A abertura pública acha a assessoria pela rota global e lê o link sob RLS.
 */
@Service
@Transactional
class TermReadingLinkService implements TermReadingLinkUseCases {

    static final String RESOURCE = "term_reading_link";
    private static final String TOKEN_PATTERN = "[A-Za-z0-9_-]{43}";
    private static final String PROCESS = "negotiation.term-link";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Locale PT_BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", PT_BR);

    private final ProposalService proposalService;
    private final ProposalRepository proposals;
    private final TermReadingLinkRepository links;
    private final TermLinkRoutes routes;
    private final TermLinkRevoker revoker;
    private final NegotiationLocks locks;
    private final TermIssuer termIssuer;
    private final TermModelResolver models;
    private final TermReadingMessenger messenger;
    private final FileStorage fileStorage;
    private final TenantExecution tenantExecution;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AuditTrail auditTrail;
    private final AccessLogger accessLogger;
    private final NegotiationMetrics metrics;
    private final TermReadingLinkProperties properties;
    private final Clock clock;

    TermReadingLinkService(ProposalService proposalService, ProposalRepository proposals,
                           TermReadingLinkRepository links, TermLinkRoutes routes, TermLinkRevoker revoker,
                           NegotiationLocks locks, TermIssuer termIssuer, TermModelResolver models, TermReadingMessenger messenger,
                           FileStorage fileStorage, TenantExecution tenantExecution, AccessScope accessScope,
                           CurrentActor currentActor, AuditTrail auditTrail, AccessLogger accessLogger,
                           NegotiationMetrics metrics, TermReadingLinkProperties properties, Clock clock) {
        this.proposalService = proposalService;
        this.proposals = proposals;
        this.links = links;
        this.routes = routes;
        this.revoker = revoker;
        this.locks = locks;
        this.termIssuer = termIssuer;
        this.models = models;
        this.messenger = messenger;
        this.fileStorage = fileStorage;
        this.tenantExecution = tenantExecution;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.auditTrail = auditTrail;
        this.accessLogger = accessLogger;
        this.metrics = metrics;
        this.properties = properties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ emissão e envio

    @Override
    public IssuedLink issue(UUID proposalId, UUID representativeId) {
        Actor actor = currentActor.get();
        Proposal p = acceptable(proposalId);
        return issue(actor, p, representativeId);
    }

    private IssuedLink issue(Actor actor, Proposal p, UUID representativeId) {
        Guard.require(actor.isUser() || actor.isAssistant(), "term_link.actor_invalid",
                "O link de leitura é emitido pelo atendente ou pelo assistente");
        // serializa as emissões do devedor (mesma trava da formalização): dois links ativos da proposta são impossíveis
        locks.lockDebtor(p.getDebtorId());
        Result r = proposalService.reevaluate(actor, p);
        TermIssuer.Prepared prepared = termIssuer.prepare(
                ProposalService.termSubject(p, r, p.getChannel(), representativeId), TermIssuer.Purpose.READING_LINK);
        revoker.revokeProposal(p.getId(), TermReadingLink.REISSUED);
        Instant now = Instant.now(clock);
        Instant expiresAt = expiry(now, p.getValidUntil());
        String token = newToken();
        String origin = actor.isAssistant() ? "ASSISTANT" : "AGENT";
        TermReadingLink link = new TermReadingLink(p.getId(), p.getCreditorId(), p.getDebtorId(), sha256(token),
                new TermReadingLink.Term(prepared.reference().model(), prepared.reference().templateId(),
                        prepared.reference().contentDigest()), origin, actor.type().name(), actor.id(), expiresAt);
        StoredFile file = termIssuer.storeReading(prepared);
        link.attachFile(file.key(), file.sha256());
        links.save(link);
        routes.register(link.getTokenHash(), actor.tenantId(), link.getId(), expiresAt);
        auditTrail.record(AuditEntry.of("negotiation.term_link_issued", RESOURCE, link.getId())
                .creditor(p.getCreditorId()).meta("proposalId", p.getId()).meta("origin", origin)
                .meta("termModel", link.getTermModel()).meta("termTemplateId", link.getTermTemplateId())
                .meta("termContentDigest", link.getTermDigest()).meta("fileSha256", file.sha256())
                .meta("expiresAt", expiresAt));
        metrics.termLinkIssued(origin);
        metrics.termPreviewed(TermIssuer.Purpose.READING_LINK.name());
        String url = properties.publicBaseUrl() + "/termo#" + token;
        return new IssuedLink(link.getId(), url, expiresAt, link.getTermDigest(), link.getTermModel(),
                message(url, expiresAt, p));
    }

    @Override
    public void recordDispatch(UUID linkId, String channel, UUID messageId, String status) {
        accessScope.requirePermission(Permission.AGREEMENT_FORMALIZE);
        TermReadingLink link = links.findById(linkId).orElseThrow(() -> new ResourceNotFoundException(RESOURCE, linkId));
        Proposal p = proposalService.loadVisible(link.getProposalId());
        accessScope.requireCreditor(p.getCreditorId());
        Actor actor = currentActor.get();
        Guard.require(actor.id().equals(link.getIssuedById()), "term_link.not_issuer",
                "Só quem emitiu o link registra o envio");
        link.dispatched(channel, messageId, status, Instant.now(clock));
        links.save(link);
        if ("FAILED".equals(status)) {
            revoker.revoke(link, TermReadingLink.DISPATCH_FAILED);
        }
        auditTrail.record(AuditEntry.of("negotiation.term_link_dispatched", RESOURCE, link.getId())
                .creditor(link.getCreditorId()).meta("proposalId", link.getProposalId()).meta("channel", channel)
                .meta("messageId", messageId).meta("status", status));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChannelOption> channels(UUID proposalId) {
        Proposal p = acceptable(proposalId);
        return messenger.check(p.getDebtorId(), p.getCreditorId()).stream()
                .map(c -> new ChannelOption(c.channel(), c.allowed(), c.reasons(), c.nextAllowedAt(), c.contactId(),
                        c.maskedContact())).toList();
    }

    @Override
    public SentLink send(UUID proposalId, SendCommand command) {
        Actor actor = currentActor.get();
        Guard.require(actor.isUser(), "term_link.send_requires_user", "O envio pelo atendimento é feito por um usuário");
        String channel = command == null || command.channel() == null ? null : command.channel().trim().toUpperCase();
        Guard.require("EMAIL".equals(channel) || "WHATSAPP".equals(channel), "term_link.channel_invalid",
                "Envie o link por e-mail ou WhatsApp");
        Proposal p = acceptable(proposalId);
        IssuedLink issued = issue(actor, p, command.representativeId());
        TermReadingMessenger.Sent sent = messenger.send(new TermReadingMessenger.Notice(issued.linkId(),
                p.getDebtorId(), p.getCreditorId(), p.getCaseId(), channel, command.contactId(),
                "Termo do acordo para leitura", issued.message()));
        recordDispatch(issued.linkId(), channel, sent.messageId(), "FAILED".equals(sent.status()) ? "FAILED" : "QUEUED");
        List<String> reasons = sent.failureDetail() == null || sent.failureDetail().isBlank() ? List.of()
                : List.of(sent.failureDetail().split(","));
        return new SentLink(issued.linkId(), sent.messageId(), sent.status(), reasons, issued.expiresAt(),
                issued.termVersion());
    }

    /**
     * Texto fixo da mensagem com o link (o mesmo para atendente e assistente): sem dado pessoal além do que o próprio
     * devedor já sabe da proposta (valor total e parcelas).
     */
    static String message(String url, Instant expiresAt, Proposal p) {
        return "Segue o link para ler o termo completo do acordo antes de confirmar: " + url + "\n"
                + "Valor total: " + NumberFormat.getCurrencyInstance(PT_BR).format(p.getTotalAmount().amount())
                + " em " + p.getInstallments() + (p.getInstallments() == 1 ? " parcela" : " parcelas") + ".\n"
                + "O link vale até " + UNTIL.format(expiresAt.atZone(TimeConfig.BUSINESS_ZONE)) + ".\n"
                + "Depois de ler, responda a esta mensagem para confirmar se aceita o acordo.";
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LinkStatus> latest(UUID proposalId) {
        accessScope.requirePermission(Permission.AGREEMENT_FORMALIZE);
        Proposal p = proposalService.loadVisible(proposalId);
        accessScope.requireCreditor(p.getCreditorId());
        Instant now = Instant.now(clock);
        return links.findByProposal(p.getId()).stream().findFirst().map(l -> new LinkStatus(l.getId(),
                l.getTermDigest(), l.getTermModel(), l.getOrigin(), l.getCreatedAt(), l.getExpiresAt(), l.getChannel(),
                l.getMessageId(), l.getDispatchedAt(), l.getDispatchStatus(), l.getOpenCount(), l.getLastOpenedAt(),
                l.getRevokedAt(), l.getRevokeReason(), l.usableAt(now), l.delivered()));
    }

    /** Proposta visível ao ator, no escopo, dentro da validade e aceitável (rascunho ou aprovada). */
    private Proposal acceptable(UUID proposalId) {
        accessScope.requirePermission(Permission.AGREEMENT_FORMALIZE);
        Proposal p = proposalService.loadVisible(proposalId);
        accessScope.requireCreditor(p.getCreditorId());
        proposalService.requireOpen(p);
        Guard.requireState(p.getStatus() == ProposalStatus.DRAFT || p.getStatus() == ProposalStatus.APPROVED,
                "proposal.not_acceptable", "A proposta não pode ser aceita na situação " + p.getStatus());
        return p;
    }

    /** Validade: a do link, nunca além do fim do último dia de validade da proposta. */
    private Instant expiry(Instant now, LocalDate validUntil) {
        Instant byLink = now.plus(properties.validity());
        Instant byProposal = validUntil.plusDays(1).atStartOfDay(TimeConfig.BUSINESS_ZONE).toInstant();
        return byLink.isBefore(byProposal) ? byLink : byProposal;
    }

    // ------------------------------------------------------------------ abertura pública

    /**
     * A rota (tabela global) leva à assessoria; o link e a proposta são lidos no tenant, sob RLS, como ator de
     * sistema. Qualquer recusa responde o mesmo 404 (sem revelar se o link existiu). O arquivo é aberto no contexto da
     * assessoria e entregue sem transação presa.
     */
    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ReadingFile open(String token, String clientIp) {
        if (token == null || !token.matches(TOKEN_PATTERN)) {
            reject(null, "malformed", clientIp);
        }
        TermLinkRoutes.Route route = routes.find(sha256(token)).orElse(null);
        if (route == null) {
            reject(null, "unknown", clientIp);
        }
        Instant now = Instant.now(clock);
        if (!now.isBefore(route.expiresAt())) {
            reject(route.tenantId(), "expired", clientIp);
        }
        AtomicReference<Served> served = new AtomicReference<>();
        String outcome = tenantExecution.callInTenant(route.tenantId(), PROCESS, () -> {
            TermReadingLink link = links.findForOpening(route.linkId()).orElse(null);
            if (link == null || link.getRevokedAt() != null || link.getFileKey() == null) {
                return "revoked";
            }
            if (!link.usableAt(now)) {
                return "expired";
            }
            if (link.getOpenCount() >= properties.maxOpens()) {
                return "exhausted";
            }
            Proposal p = proposals.findById(link.getProposalId()).orElse(null);
            LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
            if (p == null || !(p.getStatus() == ProposalStatus.DRAFT || p.getStatus() == ProposalStatus.APPROVED)
                    || p.isExpiredOn(today)) {
                revoker.revoke(link, TermReadingLink.PROPOSAL_CLOSED);
                return "proposal_closed";
            }
            if (!models.effective(link.getCreditorId(), today).model().equals(link.getTermModel())) {
                // o credor publicou ou aposentou um modelo: o texto do link deixou de ser o que vale no aceite
                revoker.revoke(link, TermReadingLink.TERM_CHANGED);
                return "term_changed";
            }
            link.opened(now);
            links.save(link);
            accessLogger.log(AccessEvent.anonymous(AccessEventType.TERM_LINK_OPENED, route.tenantId(), null,
                    Map.of("resource", RESOURCE, "resourceId", link.getId().toString(), "proposalId",
                            link.getProposalId().toString(), "opens", Integer.toString(link.getOpenCount()), "ip",
                            String.valueOf(clientIp))));
            served.set(new Served(link.getFileKey()));
            return "served";
        });
        if (!"served".equals(outcome)) {
            reject(route.tenantId(), outcome, clientIp);
        }
        AtomicReference<InputStream> content = new AtomicReference<>();
        tenantExecution.withTenantContext(route.tenantId(), PROCESS,
                () -> content.set(fileStorage.open(served.get().fileKey())));
        metrics.termLinkOpened("served");
        return new ReadingFile("termo-acordo-leitura.pdf", -1, content.get());
    }

    private record Served(String fileKey) {
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public void rateLimited(String clientIp) {
        metrics.termLinkOpened("rate_limited");
        accessLogger.log(AccessEvent.anonymous(AccessEventType.TERM_LINK_REJECTED, null, null,
                Map.of("reason", "rate_limited", "ip", String.valueOf(clientIp))));
    }

    private void reject(UUID tenantId, String reason, String clientIp) {
        metrics.termLinkOpened(reason);
        accessLogger.log(AccessEvent.anonymous(AccessEventType.TERM_LINK_REJECTED, tenantId, null,
                Map.of("reason", reason, "ip", String.valueOf(clientIp))));
        throw ResourceNotFoundException.of(RESOURCE, null);
    }

    // ------------------------------------------------------------------ apoio

    /** Token de 256 bits em base64url, sem preenchimento (43 caracteres). */
    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
