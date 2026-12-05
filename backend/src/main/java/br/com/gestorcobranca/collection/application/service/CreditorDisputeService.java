package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorResponseCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputedTitle;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.EvidenceUpload;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorDisputeUseCases;
import br.com.gestorcobranca.collection.domain.model.CreditorRequestStatus;
import br.com.gestorcobranca.collection.domain.model.CreditorResponseSource;
import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.model.DisputeCreditorRequest;
import br.com.gestorcobranca.collection.domain.model.DisputeCreditorResponse;
import br.com.gestorcobranca.collection.domain.model.DisputeDocumentQuarantine;
import br.com.gestorcobranca.collection.domain.model.DisputeEvidence;
import br.com.gestorcobranca.collection.domain.model.DisputeStatus;
import br.com.gestorcobranca.collection.domain.repository.DisputeCreditorRequestRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeCreditorResponseRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeDocumentQuarantineRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeEvidenceRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeReturnReportRepository;
import br.com.gestorcobranca.collection.domain.model.DisputeReturnReport;
import br.com.gestorcobranca.collection.domain.model.ReturnReportOutcome;
import br.com.gestorcobranca.collection.domain.model.ReturnReportStatus;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.idempotency.IdempotencyService;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Contestações no portal do credor (ADR 0011, fatia 5). Mostra só o que o credor precisa para responder ao pedido da
 * assessoria — protocolo, natureza, títulos (número no credor, vencimento e saldo), valor contestado, o pedido como foi
 * enviado e os documentos dele — nunca o relato do devedor, o responsável, as notas internas nem o resumo que a
 * assessoria registrou de respostas recebidas por outro canal. A resposta usa o mesmo canal da assessoria
 * ({@link DisputeCreditorChannel#respond}) com a origem {@code CREDITOR_PORTAL}: instante do servidor, documentos pela
 * quarentena, pedido marcado como respondido e a contestação continua aberta.
 */
@Service
@Transactional
class CreditorDisputeService implements CreditorDisputeUseCases {

    private static final String RESOURCE = "dispute";
    /** Teto de proteção dos pedidos que aguardam o credor (todos entram na lista). */
    static final int AWAITING_LIMIT = 2000;
    /** Pedidos mais recentes considerados para as respondidas e encerradas. */
    static final int RECENT_LIMIT = 300;
    private static final Set<CreditorRequestStatus> AWAITING = Set.of(CreditorRequestStatus.QUEUED,
            CreditorRequestStatus.SENT, CreditorRequestStatus.FAILED);
    private static final String RETURN_REPORT_SCOPE = "collection.creditor_return_report";
    /** Finalidade do HMAC da observação na impressão do pedido idempotente (SEG-20261205-70, como a decisão 1463). */
    static final String NOTE_DIGEST_PURPOSE = "collection.return_report_note";
    private static final java.util.regex.Pattern IDEMPOTENCY_KEY = java.util.regex.Pattern.compile("[A-Za-z0-9._:-]{8,80}");

    private final DisputeRepository disputes;
    private final DisputeCreditorRequestRepository requests;
    private final DisputeCreditorResponseRepository responses;
    private final DisputeEvidenceRepository evidences;
    private final DisputeDocumentQuarantineRepository quarantine;
    private final DisputeViews views;
    private final DisputeCreditorChannel channel;
    private final FileStorage fileStorage;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final Clock clock;
    private final CreditorPortalReadTimeout readTimeout;
    private final DisputeReturnReportRepository returnReports;
    private final IdempotencyService idempotency;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final CollectionMetrics metrics;
    private final BlindIndex blindIndex;

    CreditorDisputeService(DisputeRepository disputes, DisputeCreditorRequestRepository requests,
                           DisputeCreditorResponseRepository responses, DisputeEvidenceRepository evidences,
                           DisputeDocumentQuarantineRepository quarantine, DisputeViews views,
                           DisputeCreditorChannel channel, FileStorage fileStorage, AccessScope accessScope,
                           CurrentActor currentActor, AccessLogger accessLogger, Clock clock,
                           CreditorPortalReadTimeout readTimeout, DisputeReturnReportRepository returnReports,
                           IdempotencyService idempotency, AuditTrail auditTrail, BusinessEventLogger businessEvents,
                           CollectionMetrics metrics, BlindIndex blindIndex) {
        this.disputes = disputes;
        this.requests = requests;
        this.responses = responses;
        this.evidences = evidences;
        this.quarantine = quarantine;
        this.views = views;
        this.channel = channel;
        this.fileStorage = fileStorage;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.clock = clock;
        this.readTimeout = readTimeout;
        this.returnReports = returnReports;
        this.idempotency = idempotency;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.blindIndex = blindIndex;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditorDisputeSummary> disputes() {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        // todas as que aguardam o credor (com um teto só de proteção) e as mais recentes já respondidas ou encerradas;
        // o resumo de cada contestação usa todos os pedidos dela, nunca só os que entraram no corte
        Set<UUID> disputeIds = new LinkedHashSet<>();
        requests.findAwaitingByCreditorId(creditorId, AWAITING_LIMIT).forEach(r -> disputeIds.add(r.getDisputeId()));
        requests.findRecentByCreditorId(creditorId, RECENT_LIMIT).forEach(r -> disputeIds.add(r.getDisputeId()));
        return summaries(creditorId, disputeIds);
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorDisputesAwaiting awaiting(int limit) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        readTimeout.apply();
        Guard.require(limit >= 0 && limit <= AWAITING_LIMIT, "dispute.awaiting_limit_invalid", "Limite inválido");
        // mesmo caminho da lista: os pedidos que aguardam e o resumo de cada contestação (situação AWAITING_YOU)
        Set<UUID> disputeIds = new LinkedHashSet<>();
        requests.findAwaitingByCreditorId(creditorId, AWAITING_LIMIT).forEach(r -> disputeIds.add(r.getDisputeId()));
        LocalDate today = CollectionViews.today(clock);
        LocalDate soon = today.plusDays(DUE_SOON_DAYS);
        List<CreditorAwaitingDispute> all = summaries(creditorId, disputeIds).stream()
                .filter(d -> "AWAITING_YOU".equals(d.situation()))
                .map(d -> new CreditorAwaitingDispute(d.id(), d.protocol(), d.type(), d.requestedDueDate(), d.overdue(),
                        !d.overdue() && d.requestedDueDate() != null && !d.requestedDueDate().isAfter(soon)))
                .sorted(Comparator.comparing(CreditorAwaitingDispute::requestedDueDate,
                        Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(CreditorAwaitingDispute::id))
                .toList();
        return new CreditorDisputesAwaiting(all.size(), (int) all.stream().filter(CreditorAwaitingDispute::dueSoon).count(),
                (int) all.stream().filter(CreditorAwaitingDispute::overdue).count(),
                all.subList(0, Math.min(limit, all.size())));
    }

    /** Resumo de cada contestação do credor com pedido, calculado sobre todos os pedidos e respostas dela. */
    private List<CreditorDisputeSummary> summaries(UUID creditorId, Set<UUID> disputeIds) {
        if (disputeIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<DisputeCreditorRequest>> byDispute = requests.findByDisputeIdIn(disputeIds).stream()
                .collect(Collectors.groupingBy(DisputeCreditorRequest::getDisputeId));
        Map<UUID, List<DisputeCreditorResponse>> answers = responses.findByDisputeIdIn(byDispute.keySet()).stream()
                .collect(Collectors.groupingBy(DisputeCreditorResponse::getDisputeId));
        LocalDate today = CollectionViews.today(clock);
        return disputes.findByIdIn(byDispute.keySet()).stream()
                .filter(d -> d.getCreditorId().equals(creditorId))
                .map(d -> summary(d, byDispute.getOrDefault(d.getId(), List.of()), answers.getOrDefault(d.getId(), List.of()), today))
                .sorted(LIST_ORDER).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorDisputeDetail dispute(UUID disputeId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        Dispute d = load(disputeId, creditorId);
        return detail(d);
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorDocumentContent download(UUID disputeId, UUID documentId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        Dispute d = load(disputeId, creditorId);
        DisputeEvidence evidence = evidences.findById(documentId)
                .filter(e -> e.getDisputeId().equals(d.getId()))
                .filter(e -> shownToCreditor(d).contains(e.getId()))
                .orElseThrow(() -> ResourceNotFoundException.of("dispute_evidence", documentId));
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "dispute_evidence", "resourceId", documentId.toString(),
                        "category", FileCategory.EVIDENCE.name(), "origin", "creditor_portal")));
        return new CreditorDocumentContent(evidence.getFileName(), evidence.getContentType(), evidence.getSize(),
                evidence.getSha256(), fileStorage.open(evidence.getFileKey()));
    }

    @Override
    public CreditorDisputeDetail respond(UUID disputeId, CreditorDisputeResponseCommand command,
                                         List<CreditorDocumentUpload> documents) {
        UUID creditorId = creditor(Permission.CREDITOR_DISPUTE_RESPOND);
        Guard.require(command != null && command.requestId() != null, "dispute_response.request_required",
                "Informe o pedido que está respondendo");
        Dispute d = load(disputeId, creditorId);
        DisputeCreditorRequest request = requests.findByDisputeIdOrderBySequenceNumberAsc(d.getId()).stream()
                .filter(r -> r.getId().equals(command.requestId())).findFirst()
                .orElseThrow(() -> new BusinessRuleException("dispute_response.request_invalid",
                        "Pedido não pertence à contestação"));
        Guard.requireState(d.getStatus().isOpen(), "dispute.not_open", "A contestação já foi encerrada");
        Guard.requireState(AWAITING.contains(request.getStatus()), "dispute_response.not_awaiting",
                "Este pedido já foi respondido ou cancelado");
        List<EvidenceUpload> uploads = documents == null ? List.of() : documents.stream()
                .map(f -> new EvidenceUpload(f.fileName(), f.contentType(), f.size(), f.content())).toList();
        channel.respond(d, new CreditorResponseCommand(command.position(), command.note(), request.getId(), null,
                        command.commercialOutcome(), command.outcomeAmount(), command.returnDueDate()),
                uploads, CreditorResponseSource.CREDITOR_PORTAL);
        return detail(d);
    }

    @Override
    public CreditorDisputeDetail reportReturn(UUID disputeId, CreditorReturnReportCommand command,
                                              String idempotencyKey) {
        UUID creditorId = creditor(Permission.CREDITOR_DISPUTE_RESPOND);
        Guard.require(idempotencyKey != null && IDEMPOTENCY_KEY.matcher(idempotencyKey).matches(),
                "dispute.return_report_key_invalid", "Envio sem identificador válido. Atualize a página e tente de novo.");
        Guard.require(command != null, "dispute.return_report_outcome_required", "Informe se recebeu o produto");
        Dispute d = load(disputeId, creditorId);
        String hash = requestHash(d, command);
        String scopedKey = "cu:" + currentActor.actorId() + ":" + idempotencyKey;
        if (idempotency.find(RETURN_REPORT_SCOPE, scopedKey, hash).isPresent()) {
            // repetição: nada é gravado e a versão da contestação não muda
            return detail(d);
        }
        // versão incrementada no commit: a declaração e o registro da devolução pela assessoria não passam os dois
        disputes.forceVersionIncrement(d);
        ReturnReportOutcome outcome = CollectionEnums.parse(ReturnReportOutcome.class, command.outcome(),
                "dispute.return_report_outcome_invalid", "Recebimento");
        idempotency.execute(RETURN_REPORT_SCOPE, scopedKey, hash, () -> {
            Instant now = Instant.now(clock);
            UUID by = currentActor.actorId();
            DisputeReturnReport report = DisputeReturnReport.report(d, outcome, command.reportedOn(), command.note(), by,
                    now, waitStart(d), CollectionViews.today(clock));
            // a aberta (se houver) sai antes de a nova entrar: nunca duas abertas (índice único)
            DisputeReturnReport superseded = returnReports.findFirstByDisputeIdAndStatus(d.getId(),
                    ReturnReportStatus.OPEN).orElse(null);
            if (superseded != null && superseded.supersede(by, now)) {
                returnReports.saveAndFlush(superseded);
                auditTrail.record(AuditEntry.of("dispute.return_report_superseded", RESOURCE, d.getId())
                        .creditor(d.getCreditorId())
                        .change("reportStatus", ReturnReportStatus.OPEN, ReturnReportStatus.SUPERSEDED)
                        .meta("reportId", superseded.getId())
                        .meta("cause", "new_report"));
            }
            DisputeReturnReport saved = returnReports.save(report);
            // o que o credor declarou, nunca a observação (texto livre)
            AuditEntry entry = AuditEntry.of("dispute.return_reported", RESOURCE, d.getId())
                    .creditor(d.getCreditorId())
                    .created("reportId", saved.getId())
                    .created("outcome", saved.getOutcome())
                    .created("reportedOn", saved.getReportedOn())
                    .meta("returnDueDate", saved.getReturnDueDate())
                    .meta("noteInformed", saved.getNote() != null);
            if (superseded != null) {
                entry.meta("supersededReportId", superseded.getId());
            }
            auditTrail.record(entry);
            metrics.disputeReturn("reported");
            businessEvents.log(DisputeEvents.withoutDebtor(BusinessEventTypes.DISPUTE_RETURN_REPORTED_BY_CREDITOR, d)
                    .attr("outcome", saved.getOutcome())
                    .attr("afterDueDate", CollectionViews.today(clock).isAfter(saved.getReturnDueDate())));
            return saved.getId();
        });
        return detail(d);
    }

    /** Início da espera (as abertas antes da fase C1 não o têm: vale o dia da abertura da contestação). */
    private static LocalDate waitStart(Dispute d) {
        LocalDate awaitedOn = d.getProductReturn() == null ? null : d.getProductReturn().getAwaitedOn();
        return awaitedOn != null ? awaitedOn : d.getOpenedAt().atZone(TimeConfig.BUSINESS_ZONE).toLocalDate();
    }

    /**
     * Impressão do pedido para a idempotência. A observação entra como HMAC por assessoria (chave de blind index), nunca
     * em claro nem com hash sem chave, que seria reversível por força bruta (SEG-20261205-70); nula e em branco são iguais.
     */
    private String requestHash(Dispute d, CreditorReturnReportCommand c) {
        String note = c.note() == null || c.note().isBlank() ? ""
                : blindIndex.of(d.getTenantId(), NOTE_DIGEST_PURPOSE, c.note().strip());
        String canonical = String.join("|", d.getId().toString(), String.valueOf(c.outcome()),
                String.valueOf(c.reportedOn()), note);
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ apoio

    private UUID creditor(Permission permission) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(permission);
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /** Contestação do credor com ao menos um pedido a ele; outro credor → 404 com {@code SCOPE_DENIED} (RS-06). */
    private Dispute load(UUID disputeId, UUID creditorId) {
        Dispute d = disputes.findById(disputeId)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, disputeId));
        accessScope.requireVisible(RESOURCE, disputeId, d.getCreditorId());
        if (!d.getCreditorId().equals(creditorId) || requests.countByDisputeId(d.getId()) == 0) {
            throw ResourceNotFoundException.of(RESOURCE, disputeId);
        }
        return d;
    }

    private CreditorDisputeDetail detail(Dispute d) {
        List<DisputeCreditorRequest> ofDispute = requests.findByDisputeIdOrderBySequenceNumberAsc(d.getId());
        List<DisputeCreditorResponse> answers = responses.findByDisputeIdOrderByReceivedAtAsc(d.getId());
        Map<UUID, DisputeEvidence> evidenceById = evidences.findByDisputeIdOrderByCreatedAtAsc(d.getId()).stream()
                .collect(Collectors.toMap(DisputeEvidence::getId, e -> e, (a, b) -> a, LinkedHashMap::new));
        List<DisputeDocumentQuarantine> quarantined = quarantine.findByDisputeId(d.getId()).stream()
                .filter(q -> q.getCreditorResponseId() != null).toList();
        LocalDate today = CollectionViews.today(clock);
        List<CreditorDisputedTitle> titles = views.titles(d).stream()
                .map(CreditorDisputeService::title).toList();
        List<CreditorDisputeRequest> requestItems = ofDispute.stream().map(r -> new CreditorDisputeRequest(r.getId(),
                r.getSequenceNumber(), r.getSentAt(), r.getRequestedDueDate(), AWAITING.contains(r.getStatus()),
                AWAITING.contains(r.getStatus()) && r.getRequestedDueDate().isBefore(today), withoutSecureLink(r.getSubject()),
                withoutSecureLink(r.getBody()), r.getEvidenceIds().stream().map(evidenceById::get).filter(Objects::nonNull)
                .map(CreditorDisputeService::document).toList())).toList();
        List<CreditorDisputeResponse> responseItems = answers.stream().map(r -> new CreditorDisputeResponse(r.getId(),
                r.getRequestId(), r.getPosition().name(), origin(r.getSource()),
                r.getSource() == CreditorResponseSource.CREDITOR_PORTAL ? r.getNote() : null, r.getReceivedAt(),
                evidenceById.values().stream().filter(e -> r.getId().equals(e.getCreditorResponseId()))
                        .map(CreditorDisputeService::document).toList(),
                (int) quarantined.stream().filter(q -> r.getId().equals(q.getCreditorResponseId()))
                        .filter(DisputeDocumentQuarantine::isPending).count(),
                (int) quarantined.stream().filter(q -> r.getId().equals(q.getCreditorResponseId()))
                        .filter(q -> q.getStatus() == DisputeDocumentQuarantine.Status.INFECTED
                                || q.getStatus() == DisputeDocumentQuarantine.Status.FAILED).count(),
                r.getCommercialOutcome() == null ? null : r.getCommercialOutcome().name(),
                CollectionViews.amount(r.getOutcomeAmount()), r.getReturnDueDate())).toList();
        // só os dados estruturados da alegação de produto: o relato livre do devedor nunca vai ao credor por aqui
        var claim = CollectionViews.product(d);
        CreditorProductClaim product = claim == null ? null : new CreditorProductClaim(claim.invoiceNumber(),
                claim.receivedOn(), claim.request(), claim.affectedAmount());
        var ret = d.getProductReturn();
        DisputeReturnReport latest = ret == null ? null
                : returnReports.findFirstByDisputeIdOrderByReportedAtDesc(d.getId()).orElse(null);
        UUID me = currentActor.actorId();
        CreditorReturnReport report = latest == null ? null : new CreditorReturnReport(latest.getOutcome().name(),
                latest.getReportedOn(), latest.getReportedAt(), latest.getReportedBy().equals(me),
                latest.getStatus().name(), latest.getDecidedAt(), latest.getDeclineReason());
        CreditorProductReturn productReturn = ret == null ? null : new CreditorProductReturn(ret.getStatus().name(),
                ret.getDueDate(), ret.isOverdue(), ret.getReceivedOn(), report, waitStart(d));
        return new CreditorDisputeDetail(summary(d, ofDispute, answers, today), titles, requestItems, responseItems,
                product, productReturn);
    }

    /** Documentos que o credor pode baixar: os enviados nos pedidos e os trazidos pelas respostas do credor. */
    private Set<UUID> shownToCreditor(Dispute d) {
        Set<UUID> ids = new HashSet<>();
        requests.findByDisputeIdOrderBySequenceNumberAsc(d.getId()).forEach(r -> ids.addAll(r.getEvidenceIds()));
        evidences.findByDisputeIdOrderByCreatedAtAsc(d.getId()).stream()
                .filter(e -> e.getCreditorResponseId() != null).forEach(e -> ids.add(e.getId()));
        return ids;
    }

    private static CreditorDisputeSummary summary(Dispute d, List<DisputeCreditorRequest> ofDispute,
                                                  List<DisputeCreditorResponse> answers, LocalDate today) {
        boolean open = d.getStatus().isOpen();
        List<DisputeCreditorRequest> awaiting = open
                ? ofDispute.stream().filter(r -> AWAITING.contains(r.getStatus())).toList() : List.of();
        LocalDate due = !awaiting.isEmpty()
                ? awaiting.stream().map(DisputeCreditorRequest::getRequestedDueDate).min(Comparator.naturalOrder()).orElseThrow()
                : ofDispute.stream().max(Comparator.comparingInt(DisputeCreditorRequest::getSequenceNumber))
                        .map(DisputeCreditorRequest::getRequestedDueDate).orElse(null);
        String situation = !open ? "CLOSED" : awaiting.isEmpty() ? "ANSWERED" : "AWAITING_YOU";
        String outcome = open ? null : d.getStatus() == DisputeStatus.WITHDRAWN ? "WITHDRAWN"
                : d.getOutcome() == null ? null : d.getOutcome().name();
        Instant lastResponse = answers.stream().map(DisputeCreditorResponse::getReceivedAt)
                .max(Comparator.naturalOrder()).orElse(null);
        return new CreditorDisputeSummary(d.getId(), DisputeTexts.protocol(d.getId()), d.getType().name(), situation,
                outcome, d.getOpenedAt(), CollectionViews.amount(d.getDisputedAmount()), d.getTitleIds().size(), due,
                !awaiting.isEmpty() && due.isBefore(today), lastResponse, open ? null : d.getResolvedAt());
    }

    /** Aguardando primeiro (prazo mais próximo), depois respondidas e encerradas (mais recentes primeiro). */
    private static final Comparator<CreditorDisputeSummary> LIST_ORDER = Comparator
            .comparingInt((CreditorDisputeSummary s) -> switch (s.situation()) {
                case "AWAITING_YOU" -> 0;
                case "ANSWERED" -> 1;
                default -> 2;
            })
            .thenComparing(s -> s.situation().equals("AWAITING_YOU") ? s.requestedDueDate() : null,
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(CreditorDisputeSummary::openedAt, Comparator.reverseOrder());

    /**
     * O assunto e o texto do pedido como foram enviados, sem o link seguro das evidências: o token é um segredo do e-mail, e no portal
     * os documentos do pedido estão na própria ficha.
     */
    static String withoutSecureLink(String body) {
        return body == null ? null : SECURE_LINK.matcher(body).replaceAll("os documentos estão na ficha desta contestação, no portal");
    }

    private static final java.util.regex.Pattern SECURE_LINK = java.util.regex.Pattern.compile(
            "\\S*" + java.util.regex.Pattern.quote(DisputeCreditorChannel.LINK_PATH) + "[A-Za-z0-9_-]+");

    private static String origin(CreditorResponseSource source) {
        return switch (source) {
            case CREDITOR_PORTAL -> "CREDITOR_PORTAL";
            case PUBLIC_API -> "INTEGRATION";
            case MANUAL, EMAIL -> "AGENCY";
        };
    }

    private static CreditorDisputedTitle title(DisputedTitle t) {
        return new CreditorDisputedTitle(t.externalId(), t.installmentNumber(), t.dueDate(), t.openBalance());
    }

    private static CreditorDisputeDocument document(DisputeEvidence e) {
        return new CreditorDisputeDocument(e.getId(), e.getFileName(), e.getSize(), e.getSha256());
    }
}
