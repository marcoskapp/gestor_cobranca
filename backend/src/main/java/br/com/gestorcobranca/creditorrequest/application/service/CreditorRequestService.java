package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.service.RequestContextPolicy.Context;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.MessageText;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.AuthorType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.repository.CreditorRequestRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestDocumentRepository;
import br.com.gestorcobranca.creditorrequest.application.service.RequestDocumentIntake.Checked;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestMessageRepository;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.identity.application.port.in.UserDisplayNames;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.idempotency.IdempotencyService;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileSignatures;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import br.com.gestorcobranca.shared.storage.PdfActiveContent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Mensagens da pessoa do credor na contestação (fase C2). Ordem do envio (decisão 1898; SEG-20261205-73 e -77):
 * permissão (no contexto) → conferência do texto e dos documentos → idempotência (a repetição devolve a conversa sem
 * gastar teto nem gravar arquivo) → arquivos na quarentena (fora da trava) → trava do credor (espera curta) e do
 * devedor → devedor anonimizado recusado → idempotência relida → tetos diários contados no banco → gravação (mensagem,
 * documentos, job de verificação na mesma transação). A recusa por teto confirma a transação só com o evento da recusa;
 * arquivo gravado por envio recusado, repetido ou desfeito é apagado.
 */
@Service
@Transactional
class CreditorRequestService implements CreditorRequestUseCases {

    static final String IDEMPOTENCY_SCOPE = "creditorrequest.message";
    /** Finalidade do HMAC do texto na impressão do pedido idempotente (nunca SHA-256 sem chave, como a 1463). */
    static final String TEXT_DIGEST_PURPOSE = "creditor_request.message_text";
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,80}");
    private static final String RESOURCE = "dispute";

    private final RequestContextPolicy disputes;
    private final CreditorRequestRepository requests;
    private final RequestMessageRepository messages;
    private final RequestDocumentRepository documents;
    private final CreditorRequestQueries queries;
    private final AgencyCalendar calendar;
    private final FileStorage fileStorage;
    private final RequestDocumentIntake intake;
    private final UserDisplayNames userNames;
    private final IdempotencyService idempotency;
    private final BlindIndex blindIndex;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final CreditorRequestMetrics metrics;
    private final Clock clock;

    CreditorRequestService(DisputeContextPolicy disputes, CreditorRequestRepository requests,
                           RequestMessageRepository messages, RequestDocumentRepository documents,
                           CreditorRequestQueries queries, AgencyCalendar calendar, FileStorage fileStorage,
                           RequestDocumentIntake intake, UserDisplayNames userNames, IdempotencyService idempotency,
                           BlindIndex blindIndex, CurrentActor currentActor, AccessLogger accessLogger,
                           AuditTrail auditTrail, BusinessEventLogger businessEvents, CreditorRequestMetrics metrics,
                           Clock clock) {
        this.disputes = disputes;
        this.requests = requests;
        this.messages = messages;
        this.documents = documents;
        this.queries = queries;
        this.calendar = calendar;
        this.fileStorage = fileStorage;
        this.intake = intake;
        this.userNames = userNames;
        this.idempotency = idempotency;
        this.blindIndex = blindIndex;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public DisputeConversation disputeConversation(UUID disputeId) {
        Context ctx = disputes.forCreditorRead(disputeId);
        return conversation(ctx);
    }

    @Override
    @Transactional(noRollbackFor = LimitExceededException.class)
    public DisputeConversation postDisputeMessage(UUID disputeId, String text, List<DocumentUpload> uploads,
                                                  String idempotencyKey) {
        // permissão, credor do ator, contestação visível e aberta (FOR SHARE até o fim da transação)
        Context ctx = disputes.forCreditorPost(disputeId);
        Guard.require(idempotencyKey != null && IDEMPOTENCY_KEY.matcher(idempotencyKey).matches(),
                "creditor_request.key_invalid", "Envio sem identificador válido. Atualize a página e tente de novo.");
        String body = MessageText.normalize(text);
        List<Checked> files = intake.check(uploads);
        String hash = requestHash(ctx, body, files);
        UUID person = currentActor.actorId();
        String scopedKey = "cu:" + person + ":" + idempotencyKey;
        if (idempotency.find(IDEMPOTENCY_SCOPE, scopedKey, hash).isPresent()) {
            // repetição: nada é gravado e nenhum teto é gasto
            return conversation(ctx);
        }
        // arquivos gravados na quarentena ANTES das travas (decisão 1898): sob a trava do credor só contagem e inserts
        List<StoredFile> stored = intake.store(files);
        // tetos do credor contados e gravados por uma transação de cada vez (SEG-20261205-73), com espera curta
        // (SEG-20261205-77: 429 creditor_request.busy); a anonimização do devedor espera os envios em curso (1899)
        queries.lockCreditor(ctx.creditorId());
        if (ctx.debtorId() != null) {
            queries.lockDebtorForPost(ctx.debtorId());
            Guard.requireState(!queries.isDebtorAnonymized(ctx.debtorId()), "creditor_request.debtor_anonymized",
                    "Os dados do devedor desta contestação foram eliminados: a conversa ficou só para leitura.");
        }
        // a mesma chave enviada ao mesmo tempo: a segunda vê, já sob a trava, o que a primeira gravou (RC-06)
        if (idempotency.find(IDEMPOTENCY_SCOPE, scopedKey, hash).isPresent()) {
            intake.discard(stored);
            return conversation(ctx);
        }
        Instant now = Instant.now(clock);
        CreditorRequest request = requests.findOpenForUpdate(ContextType.DISPUTE, ctx.id()).orElse(null);
        long bytes = RequestDocumentIntake.bytes(files);
        MessageLimits.Usage usage = queries.usage(ctx.creditorId(), ctx.id(), request == null ? null : request.getId(),
                MessageLimits.startOfDay(now, TimeConfig.BUSINESS_ZONE));
        MessageLimits.exceeded(usage, files.size(), bytes).ifPresent(limit -> {
            // nada foi gravado no banco até aqui: o evento e a métrica da recusa ficam na mesma transação, que é
            // confirmada (noRollbackFor), sem abrir uma segunda conexão (SEG-20261205-77); os arquivos saem
            intake.discard(stored);
            metrics.dailyLimit(limit);
            businessEvents.log(BusinessEvent.of(BusinessEventTypes.CREDITOR_REQUEST_DAILY_LIMIT).creditor(ctx.creditorId())
                    .reference("dispute", ctx.id()).attr("context", "dispute").attr("limit", limit));
            throw new LimitExceededException("creditor_request.daily_limit",
                    "O limite diário de mensagens ou documentos foi atingido. Tente de novo amanhã ou fale com a assessoria.",
                    MessageLimits.secondsUntilMidnight(now, TimeConfig.BUSINESS_ZONE));
        });
        CreditorRequest conversation = request != null ? request
                : requests.saveAndFlush(CreditorRequest.forDispute(ctx.creditorId(), ctx.id(), ctx.reference(),
                ctx.debtorId(), person, now));
        idempotency.execute(IDEMPOTENCY_SCOPE, scopedKey, hash, () -> {
            LocalDate today = now.atZone(TimeConfig.BUSINESS_ZONE).toLocalDate();
            boolean wasAwaiting = conversation.isAwaitingAgency();
            int sequence = conversation.creditorMessage(now, calendar.agencyDueOn(today));
            RequestMessage message = messages.save(RequestMessage.text(conversation, sequence, AuthorType.CREDITOR,
                    person, body));
            List<UUID> documentIds = intake.register(conversation, message, files, stored);
            requests.save(conversation);
            // só ids, quantidades, tamanhos e SHA-256: nunca o texto nem o nome do arquivo
            auditTrail.record(AuditEntry.of("creditor_request.message_sent", RESOURCE, ctx.id())
                    .creditor(ctx.creditorId())
                    .created("requestId", conversation.getId())
                    .created("messageId", message.getId())
                    .created("sequence", sequence)
                    .created("documents", documentIds.size())
                    .meta("direction", "from_creditor")
                    .meta("documentIds", documentIds.stream().map(UUID::toString).collect(Collectors.joining(",")))
                    .meta("sha256", files.stream().map(Checked::sha256).collect(Collectors.joining(",")))
                    .meta("bytes", bytes)
                    .meta("agencyDueOn", conversation.getAgencyDueOn()));
            metrics.message("from_creditor", "dispute");
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_MESSAGE_SENT, conversation)
                    .attr("direction", "from_creditor")
                    .attr("documents", documentIds.size())
                    .attr("awaitingBefore", wasAwaiting));
            return message.getId();
        });
        return conversation(ctx);
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentContent download(UUID disputeId, UUID documentId) {
        Context ctx = disputes.forCreditorRead(disputeId);
        // a cadeia documento → mensagem → conversa → contestação → credor do ator; qualquer quebra → o mesmo 404
        RequestDocument doc = documents.findById(documentId)
                .filter(RequestDocument::isAvailable)
                .filter(d -> d.getCreditorId().equals(ctx.creditorId()))
                .filter(d -> requests.findById(d.getRequestId())
                        .filter(r -> r.getContextType() == ContextType.DISPUTE && r.getContextId().equals(ctx.id())
                                && r.getCreditorId().equals(ctx.creditorId()))
                        .isPresent())
                .filter(d -> messages.findById(d.getMessageId()).filter(m -> m.getRequestId().equals(d.getRequestId()))
                        // documento enviado pela assessoria: só quem responde contestações (decisão 1893 revista)
                        .filter(m -> m.getAuthorType() != AuthorType.USER
                                || currentActor.get().has(Permission.CREDITOR_DISPUTE_RESPOND))
                        .isPresent())
                .orElseThrow(() -> ResourceNotFoundException.of("creditor_request_document", documentId));
        boolean fromAgency = messages.findById(doc.getMessageId())
                .filter(m -> m.getAuthorType() == AuthorType.USER).isPresent();
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "creditor_request_document", "resourceId", documentId.toString(),
                        "category", FileCategory.CREDITOR_REQUEST_DOCUMENT.name(), "origin", "creditor_portal",
                        "direction", fromAgency ? "to_creditor" : "from_creditor")));
        return new DocumentContent(doc.getFileName(), doc.getContentType(), doc.getSize(), doc.getSha256(),
                fileStorage.open(doc.getFileKey()));
    }

    // ------------------------------------------------------------------ apoio

    private DisputeConversation conversation(Context ctx) {
        List<CreditorRequest> ofDispute = requests.findByContextTypeAndContextIdOrderByCreatedAtAsc(ContextType.DISPUTE,
                ctx.id()).stream().filter(r -> r.getCreditorId().equals(ctx.creditorId())).toList();
        LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        CreditorRequest open = ofDispute.stream().filter(CreditorRequest::isOpen).findFirst().orElse(null);
        if (ofDispute.isEmpty()) {
            return new DisputeConversation(!ctx.open(), false, null, false, List.of());
        }
        List<UUID> ids = ofDispute.stream().map(CreditorRequest::getId).toList();
        Map<UUID, List<RequestDocument>> byMessage = documents.findByRequestIdInOrderByCreatedAtAsc(ids).stream()
                .collect(Collectors.groupingBy(RequestDocument::getMessageId));
        UUID me = currentActor.actorId();
        boolean responder = currentActor.get().has(Permission.CREDITOR_DISPUTE_RESPOND);
        List<RequestMessage> all = messages.findByRequestIdInOrderByCreatedAtAscSequenceNumberAsc(ids).stream()
                .sorted(Comparator.comparing(RequestMessage::getCreatedAt)).toList();
        // forma reduzida do nome de quem respondeu na assessoria (decisão 1893 revista); nunca o id nem o e-mail
        Map<UUID, String> agencyNames = userNames.shortNamesForCreditor(all.stream()
                        .filter(m -> m.getAuthorType() == AuthorType.USER && m.getAuthorId() != null)
                        .map(RequestMessage::getAuthorId).distinct().limit(UserDisplayNames.MAX_IDS).toList())
                .stream().collect(Collectors.toMap(UserDisplayNames.UserName::id, UserDisplayNames.UserName::name,
                        (a, b) -> a));
        List<ConversationMessage> items = all.stream()
                .map(m -> {
                    boolean agency = m.getAuthorType() == AuthorType.USER;
                    return new ConversationMessage(m.getId(), m.getSequenceNumber(), m.getKind().name(),
                            author(m, me), agency ? agencyNames.get(m.getAuthorId()) : null, m.getCreatedAt(),
                            m.getBody(), byMessage.getOrDefault(m.getId(), List.of()).stream()
                            .map(d -> document(d, agency, !agency || responder)).toList());
                })
                .toList();
        boolean awaiting = open != null && open.isAwaitingAgency();
        return new DisputeConversation(!ctx.open(), awaiting,
                awaiting ? open.getAgencyDueOn() : null, awaiting && open.isAgencyOverdue(today), items);
    }

    /** Autor para o credor: a própria pessoa, outra pessoa do credor (sem nome) ou a assessoria. */
    private static String author(RequestMessage m, UUID me) {
        if (m.getAuthorType() == AuthorType.CREDITOR) {
            return me.equals(m.getAuthorId()) ? "YOU" : "TEAM";
        }
        return "AGENCY";
    }

    /** Documento de instrução (só o credor envia documentos nas instruções). */
    static ConversationDocument document(RequestDocument d) {
        return document(d, false, true);
    }

    static ConversationDocument document(RequestDocument d, boolean fromAgency, boolean downloadable) {
        String status = switch (d.getStatus()) {
            case PENDING_SCAN -> "IN_VERIFICATION";
            case AVAILABLE -> "AVAILABLE";
            case REJECTED -> "REJECTED";
            case FAILED, REMOVED -> "UNAVAILABLE";
        };
        boolean available = d.isAvailable();
        // documento da assessoria para quem não o baixa: sem o nome original, que costuma trazer dado do devedor
        // (SEG-20261211-01)
        String name = fromAgency && !downloadable ? null : d.getFileName();
        return new ConversationDocument(d.getId(), name, d.getSize(), status,
                available && d.getVerdict() == RequestDocument.Verdict.NOT_SCANNED, available ? d.getSha256() : null,
                fromAgency, downloadable && available);
    }

    /**
     * Impressão do pedido para a idempotência: o texto entra como HMAC por assessoria (chave de blind index), nunca em
     * claro nem com hash sem chave; os documentos pelo SHA-256, na ordem do envio.
     */
    private String requestHash(Context ctx, String body, List<Checked> files) {
        String text = blindIndex.of(currentActor.tenantId(), TEXT_DIGEST_PURPOSE, body);
        String canonical = ctx.type().name() + "|" + ctx.id() + "|" + text + "|"
                + files.stream().map(Checked::sha256).collect(Collectors.joining(","));
        return sha256(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static String sha256(byte[] bytes) {
        return RequestDocumentIntake.sha256(bytes);
    }

}
