package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases;
import br.com.gestorcobranca.creditorrequest.application.service.RequestDocumentIntake.Checked;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.idempotency.IdempotencyService;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries.QueuePage;
import br.com.gestorcobranca.creditorrequest.application.service.RequestContextPolicy.Context;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.MessageText;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.AuthorType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.repository.CreditorRequestRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestDocumentRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestMessageRepository;
import br.com.gestorcobranca.identity.application.port.in.UserDisplayNames;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Mensagens do credor na assessoria (decisão 1891): ler exige {@code DISPUTE_WORK} ou {@code DISPUTE_MANAGE} e a
 * contestação no escopo (a regra é do collection, pela {@link RequestContextPolicy}); responder (com documentos pela
 * quarentena, decisão 1893 revista) e juntar seguem quem trabalha a contestação. Ordem das travas: contestação (no
 * collection) → devedor (compartilhada) → usuário (tetos da assessoria) → conversa → documento.
 */
@Service
@Transactional
class CreditorRequestDeskService implements CreditorRequestDeskUseCases {

    private static final String RESOURCE = "creditor_request";
    private static final Set<String> SITUATIONS = Set.of("AWAITING", "ANSWERED", "CLOSED");
    static final String IDEMPOTENCY_SCOPE = "creditorrequest.reply";
    /** Finalidade do HMAC do texto na impressão da resposta idempotente (nunca SHA-256 sem chave). */
    static final String REPLY_DIGEST_PURPOSE = "creditor_request.reply_text";
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,80}");

    private final RequestContextPolicy disputes;
    private final CreditorRequestRepository requests;
    private final RequestMessageRepository messages;
    private final RequestDocumentRepository documents;
    private final CreditorRequestQueries queries;
    private final UserDisplayNames userNames;
    private final FileStorage fileStorage;
    private final RequestDocumentIntake intake;
    private final IdempotencyService idempotency;
    private final BlindIndex blindIndex;
    private final CurrentActor currentActor;
    private final AccessScope accessScope;
    private final AccessLogger accessLogger;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final CreditorRequestMetrics metrics;
    private final Clock clock;

    CreditorRequestDeskService(DisputeContextPolicy disputes, CreditorRequestRepository requests,
                               RequestMessageRepository messages, RequestDocumentRepository documents,
                               CreditorRequestQueries queries, UserDisplayNames userNames, FileStorage fileStorage,
                               RequestDocumentIntake intake, IdempotencyService idempotency, BlindIndex blindIndex,
                               CurrentActor currentActor, AccessScope accessScope, AccessLogger accessLogger,
                               AuditTrail auditTrail, BusinessEventLogger businessEvents,
                               CreditorRequestMetrics metrics, Clock clock) {
        this.disputes = disputes;
        this.requests = requests;
        this.messages = messages;
        this.documents = documents;
        this.queries = queries;
        this.userNames = userNames;
        this.fileStorage = fileStorage;
        this.intake = intake;
        this.idempotency = idempotency;
        this.blindIndex = blindIndex;
        this.currentActor = currentActor;
        this.accessScope = accessScope;
        this.accessLogger = accessLogger;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public DeskConversation conversationOfDispute(UUID disputeId) {
        Context ctx = disputes.forAgencyRead(disputeId);
        DeskConversation view = view(ctx);
        if (!view.messages().isEmpty()) {
            // uma vez por abertura: o texto do credor pode trazer dado pessoal
            accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(),
                    Map.of("resource", RESOURCE, "resourceId", String.valueOf(view.requestId()),
                            "disputeId", disputeId.toString(), "fields", "messages",
                            // conversa mantida depois da anonimização (decisão 1892 revista): só como prova
                            "anonymizedDebtor", String.valueOf(ctx.debtorId() != null
                                    && queries.isDebtorAnonymized(ctx.debtorId())))));
        }
        return view;
    }

    @Override
    @Transactional(noRollbackFor = LimitExceededException.class)
    public DeskConversation reply(UUID requestId, String text, List<DocumentUpload> uploads, String idempotencyKey) {
        UUID contextId = requests.findContextIdById(requestId)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId));
        Context ctx = disputes.forAgencyWork(contextId);
        // contestação já encerrada, antes de a reação fechar a conversa: a resposta também é recusada (RC-01)
        Guard.requireState(ctx.open(), "creditor_request.closed",
                "A contestação foi encerrada: a conversa ficou só para leitura");
        Guard.require(idempotencyKey != null && IDEMPOTENCY_KEY.matcher(idempotencyKey).matches(),
                "creditor_request.key_invalid", "Envio sem identificador válido. Atualize a página e tente de novo.");
        String body = MessageText.normalize(text);
        // a mesma conferência dos documentos do credor, antes de qualquer gravação (decisão 1893 revista)
        List<Checked> files = intake.check(uploads == null ? List.of() : uploads.stream()
                .map(u -> new CreditorRequestUseCases.DocumentUpload(u.fileName(), u.contentType(), u.size(),
                        u.content()))
                .toList());
        UUID user = currentActor.actorId();
        String scopedKey = "u:" + user + ":" + idempotencyKey;
        String hash = replyHash(requestId, body, files);
        if (idempotency.find(IDEMPOTENCY_SCOPE, scopedKey, hash).isPresent()) {
            // repetição: nada é gravado
            return view(ctx);
        }
        long bytes = RequestDocumentIntake.bytes(files);
        if (!files.isEmpty()) {
            // pré-conferência sem trava: teto já atingido não grava nada na quarentena (SEG-20261211-04); a conferência
            // sob as travas, mais abaixo, continua sendo a que vale
            refuseOverAgencyCaps(ctx, requestId, user, files.size(), bytes, Instant.now(clock), List.of());
        }
        // arquivos na quarentena ANTES das travas, como no envio do credor (decisão 1898)
        List<StoredFile> stored = intake.store(files);
        // ordem das travas: devedor (compartilhada; a anonimização espera e o envio depois dela é recusado, 1899) →
        // usuário (tetos da assessoria) → conversa
        if (ctx.debtorId() != null) {
            queries.lockDebtorForPost(ctx.debtorId());
            if (queries.isDebtorAnonymized(ctx.debtorId())) {
                intake.discard(stored);
                Guard.requireState(false, "creditor_request.debtor_anonymized",
                        "Os dados do devedor desta contestação foram eliminados: a conversa ficou só para leitura.");
            }
        }
        if (!files.isEmpty()) {
            queries.lockAgencyUser(user);
        }
        CreditorRequest request = requests.findByIdForUpdate(requestId)
                .filter(r -> r.getContextType() == ctx.type() && r.getCreditorId().equals(ctx.creditorId()))
                .orElse(null);
        if (request == null) {
            intake.discard(stored);
            throw ResourceNotFoundException.of(RESOURCE, requestId);
        }
        if (!request.isOpen()) {
            intake.discard(stored);
            request.requireOpen();
        }
        // a mesma chave enviada ao mesmo tempo: a segunda vê, já sob a trava, o que a primeira gravou
        if (idempotency.find(IDEMPOTENCY_SCOPE, scopedKey, hash).isPresent()) {
            intake.discard(stored);
            return view(ctx);
        }
        Instant now = Instant.now(clock);
        refuseOverAgencyCaps(ctx, request.getId(), user, files.size(), bytes, now, stored);
        LocalDate today = now.atZone(TimeConfig.BUSINESS_ZONE).toLocalDate();
        boolean overdue = request.isAgencyOverdue(today);
        boolean wasAwaiting = request.isAwaitingAgency();
        idempotency.execute(IDEMPOTENCY_SCOPE, scopedKey, hash, () -> {
            int sequence = request.agencyAnswer(now);
            RequestMessage message = messages.save(RequestMessage.text(request, sequence, AuthorType.USER, user,
                    body));
            List<UUID> documentIds = intake.register(request, message, files, stored);
            requests.save(request);
            // só ids, quantidades, tamanhos e SHA-256: nunca o texto nem o nome do arquivo
            auditTrail.record(AuditEntry.of("creditor_request.message_answered", "dispute", ctx.id())
                    .creditor(ctx.creditorId())
                    .created("requestId", request.getId())
                    .created("messageId", message.getId())
                    .created("sequence", sequence)
                    .created("documents", documentIds.size())
                    .meta("direction", "to_creditor")
                    .meta("overdue", overdue)
                    .meta("documentIds", documentIds.stream().map(UUID::toString).collect(Collectors.joining(",")))
                    .meta("sha256", files.stream().map(Checked::sha256).collect(Collectors.joining(",")))
                    .meta("bytes", bytes));
            metrics.message("to_creditor", "dispute");
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_MESSAGE_ANSWERED,
                            request)
                    .attr("direction", "to_creditor")
                    .attr("answeredPending", wasAwaiting)
                    .attr("overdue", overdue)
                    .attr("documents", documentIds.size()));
            return message.getId();
        });
        return view(ctx);
    }

    /**
     * Impressão da resposta para a idempotência: o texto entra como HMAC por assessoria (finalidade própria), nunca em
     * claro nem com hash sem chave; os documentos pelo SHA-256, na ordem do envio.
     */
    private String replyHash(UUID requestId, String body, List<Checked> files) {
        String digest = blindIndex.of(currentActor.tenantId(), REPLY_DIGEST_PURPOSE, body);
        String canonical = requestId + "|" + digest + "|"
                + files.stream().map(Checked::sha256).collect(Collectors.joining(","));
        return RequestDocumentIntake.sha256(canonical.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public DeskConversation attachAsEvidence(UUID requestId, UUID documentId) {
        UUID contextId = requests.findContextIdById(requestId)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId));
        Context ctx = disputes.forAgencyWork(contextId);
        if (ctx.debtorId() != null) {
            // trava compartilhada do devedor: a anonimização em curso espera, e a juntada depois dela é recusada
            // (decisão 2065); ordem contestação → devedor → conversa → documento
            queries.lockDebtorForPost(ctx.debtorId());
        }
        CreditorRequest request = requests.findById(requestId)
                .filter(r -> r.getContextType() == ctx.type() && r.getCreditorId().equals(ctx.creditorId()))
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId));
        RequestDocument doc = documents.findByIdForUpdate(documentId)
                .filter(d -> d.getRequestId().equals(request.getId()))
                // só documento enviado pelo credor: a evidência nasce com a origem "do credor" (decisão 1893 revista)
                .filter(d -> messages.findById(d.getMessageId())
                        .filter(m -> m.getAuthorType() == AuthorType.CREDITOR).isPresent())
                .orElseThrow(() -> ResourceNotFoundException.of("creditor_request_document", documentId));
        if (doc.getAttachedEvidenceId() != null) {
            // repetição (ou duas aceitações seguidas): a mesma evidência
            return view(ctx);
        }
        // devedor anonimizado: a conversa fica só como prova (decisão 1892 revista), sem cópia nova no collection
        Guard.requireState(ctx.debtorId() == null || !queries.isDebtorAnonymized(ctx.debtorId()),
                "creditor_request.debtor_anonymized",
                "Os dados do devedor desta contestação foram eliminados: o documento não pode mais virar evidência.");
        Guard.requireState(doc.isAvailable(), "creditor_request.document_unavailable",
                "O documento ainda está em verificação ou foi recusado; não pode virar evidência");
        UUID evidenceId;
        try (InputStream in = fileStorage.open(doc.getFileKey())) {
            evidenceId = disputes.attach(ctx.id(), doc.getId(), doc.getContentType(), doc.getSize(),
                    doc.getSha256(), in);
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao ler o documento do credor", e);
        }
        Instant now = Instant.now(clock);
        doc.attach(evidenceId, currentActor.actorId(), now);
        documents.save(doc);
        auditTrail.record(AuditEntry.of("creditor_request.document_attached", "dispute", ctx.id())
                .creditor(ctx.creditorId())
                .created("evidenceId", evidenceId)
                .meta("requestId", request.getId())
                .meta("documentId", doc.getId())
                .meta("sha256", doc.getSha256())
                .meta("size", doc.getSize()));
        metrics.documentAttached();
        businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_DOCUMENT_ATTACHED, request)
                .attr("contentType", doc.getContentType()));
        return view(ctx);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<QueueItem> search(RequestQuery query, PageQuery page) {
        Actor actor = currentActor.get();
        if (!actor.isUser()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        if (!actor.has(Permission.DISPUTE_MANAGE)) {
            accessScope.requirePermission(Permission.DISPUTE_WORK);
        }
        String situation = query.situation() == null || query.situation().isBlank() ? null : query.situation();
        Guard.require(situation == null || SITUATIONS.contains(situation), "creditor_request.situation_invalid",
                "Situação inválida");
        Set<UUID> scope = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        UUID creditorId = query.creditorId();
        if (creditorId != null && !accessScope.canAccessCreditor(creditorId)) {
            // credor fora do escopo: lista vazia, sem revelar se existe
            scope = Set.of();
        }
        Set<UUID> disputeIds = query.mine() ? disputes.assignedToCurrentUser() : null;
        LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        QueuePage result = queries.queue(scope, disputeIds, creditorId, situation,
                query.overdue() ? today : null, page.page() * page.size(), page.size());
        List<QueueItem> items = result.rows().stream().map(r -> new QueueItem(r.requestId(), r.disputeId(),
                r.protocol(), r.creditorId(), situation(r.status(), r.awaitingAgencySince()),
                r.awaitingAgencySince(), r.agencyDueOn(),
                r.agencyDueOn() != null && r.awaitingAgencySince() != null && r.agencyDueOn().isBefore(today),
                r.lastMessageAt(), r.lastCreditorMessageAt())).toList();
        int totalPages = page.size() == 0 ? 0 : (int) ((result.total() + page.size() - 1) / page.size());
        return new PageResponse<>(items, page.page(), page.size(), result.total(), totalPages);
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentContent openDocument(UUID requestId, UUID documentId) {
        UUID contextId = requests.findContextIdById(requestId)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId));
        Context ctx = disputes.forAgencyRead(contextId);
        RequestDocument doc = documents.findById(documentId)
                .filter(d -> d.getRequestId().equals(requestId) && d.getCreditorId().equals(ctx.creditorId()))
                .filter(RequestDocument::isAvailable)
                .orElseThrow(() -> ResourceNotFoundException.of("creditor_request_document", documentId));
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "creditor_request_document", "resourceId", documentId.toString(),
                        "category", FileCategory.CREDITOR_REQUEST_DOCUMENT.name(), "origin", "internal")));
        return new DocumentContent(doc.getFileName(), doc.getContentType(), doc.getSize(), doc.getSha256(),
                doc.getVerdict() == RequestDocument.Verdict.NOT_SCANNED, fileStorage.open(doc.getFileKey()));
    }

    // ------------------------------------------------------------------ apoio

    private static String situation(String status, Instant awaitingSince) {
        if ("CLOSED".equals(status)) {
            return "CLOSED";
        }
        return awaitingSince != null ? "AWAITING" : "ANSWERED";
    }

    private DeskConversation view(Context ctx) {
        List<CreditorRequest> ofContext = requests.findByContextTypeAndContextIdOrderByCreatedAtAsc(ContextType.DISPUTE,
                ctx.id()).stream().filter(r -> r.getCreditorId().equals(ctx.creditorId())).toList();
        if (ofContext.isEmpty()) {
            return new DeskConversation(null, ctx.id(), false, false, null, null, false, List.of());
        }
        CreditorRequest current = ofContext.stream().filter(CreditorRequest::isOpen).findFirst()
                .orElse(ofContext.get(ofContext.size() - 1));
        List<UUID> ids = ofContext.stream().map(CreditorRequest::getId).toList();
        Map<UUID, List<RequestDocument>> byMessage = documents.findByRequestIdInOrderByCreatedAtAsc(ids).stream()
                .collect(Collectors.groupingBy(RequestDocument::getMessageId));
        List<RequestMessage> all = messages.findByRequestIdInOrderByCreatedAtAscSequenceNumberAsc(ids).stream()
                .sorted(Comparator.comparing(RequestMessage::getCreatedAt)).toList();
        Set<UUID> fromAgency = all.stream().filter(m -> m.getAuthorType() == AuthorType.USER)
                .map(RequestMessage::getId).collect(Collectors.toSet());
        // só nomes de usuários da assessoria; a pessoa do credor aparece como "pessoa do credor" na tela
        Map<UUID, String> names = userNames.resolve(all.stream()
                        .filter(m -> m.getAuthorType() == AuthorType.USER && m.getAuthorId() != null)
                        .map(RequestMessage::getAuthorId).distinct().limit(UserDisplayNames.MAX_IDS).toList())
                .stream().collect(Collectors.toMap(UserDisplayNames.UserName::id, UserDisplayNames.UserName::name,
                        (a, b) -> a));
        LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        List<DeskMessage> items = all.stream().map(m -> new DeskMessage(m.getId(), m.getSequenceNumber(),
                m.getKind().name(), m.getAuthorType().name(),
                // id só do usuário da assessoria; o da pessoa do credor não sai (RC-10)
                m.getAuthorType() == AuthorType.USER ? m.getAuthorId() : null,
                m.getAuthorType() == AuthorType.USER ? names.get(m.getAuthorId()) : null, m.getCreatedAt(),
                m.getBody(), m.getAnonymizedAt() != null,
                byMessage.getOrDefault(m.getId(), List.of()).stream().map(document(fromAgency)).toList())).toList();
        boolean awaiting = current.isAwaitingAgency();
        return new DeskConversation(current.getId(), ctx.id(), current.isOpen() && ctx.open(), awaiting,
                current.getAwaitingAgencySince(), awaiting ? current.getAgencyDueOn() : null,
                awaiting && current.isAgencyOverdue(today), items);
    }

    private static Function<RequestDocument, DeskDocument> document(Set<UUID> agencyMessages) {
        return d -> new DeskDocument(d.getId(), d.getFileName(), d.getContentType(), d.getSize(), d.getSha256(),
                d.getStatus().name(), d.getVerdict() == null ? null : d.getVerdict().name(),
                d.getAttachedEvidenceId(), d.getAttachedAt(), agencyMessages.contains(d.getMessageId()));
    }

    /** Tetos da assessoria (decisão 2069): estouro → arquivos descartados, evento e métrica da recusa, 429. */
    private void refuseOverAgencyCaps(Context ctx, UUID requestId, UUID user, int documents, long bytes, Instant now,
            List<StoredFile> stored) {
        MessageLimits.agencyExceeded(queries.agencyUsage(ctx.id(), requestId, user,
                MessageLimits.startOfDay(now, TimeConfig.BUSINESS_ZONE)), documents, bytes).ifPresent(limit -> {
            intake.discard(stored);
            metrics.dailyLimit(limit);
            businessEvents.log(BusinessEvent.of(BusinessEventTypes.CREDITOR_REQUEST_DAILY_LIMIT)
                    .creditor(ctx.creditorId()).reference("dispute", ctx.id())
                    .attr("context", "dispute").attr("limit", limit));
            throw new LimitExceededException("creditor_request.daily_limit",
                    "O limite diário de documentos enviados ao credor foi atingido. Envie o restante amanhã.",
                    MessageLimits.secondsUntilMidnight(now, TimeConfig.BUSINESS_ZONE));
        });
    }
}
