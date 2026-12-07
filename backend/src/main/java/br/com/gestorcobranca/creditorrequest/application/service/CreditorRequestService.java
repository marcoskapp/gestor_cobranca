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
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestMessageRepository;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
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
    private final CreditorRequestFileCleanup fileCleanup;
    private final JobQueue jobQueue;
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
                           CreditorRequestFileCleanup fileCleanup, JobQueue jobQueue, IdempotencyService idempotency,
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
        this.fileCleanup = fileCleanup;
        this.jobQueue = jobQueue;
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
        List<Checked> files = check(uploads == null ? List.of() : uploads);
        String hash = requestHash(ctx, body, files);
        UUID person = currentActor.actorId();
        String scopedKey = "cu:" + person + ":" + idempotencyKey;
        if (idempotency.find(IDEMPOTENCY_SCOPE, scopedKey, hash).isPresent()) {
            // repetição: nada é gravado e nenhum teto é gasto
            return conversation(ctx);
        }
        // arquivos gravados na quarentena ANTES das travas (decisão 1898): sob a trava do credor só contagem e inserts
        List<StoredFile> stored = new ArrayList<>();
        for (Checked file : files) {
            // nome neutro na chave do armazenamento: o nome original (pode ter nome ou CPF) fica só cifrado no banco
            StoredFile s = fileStorage.store(FileCategory.QUARANTINE, neutralName(file.contentType()),
                    file.contentType(), new ByteArrayInputStream(file.bytes()), file.bytes().length);
            fileCleanup.deleteOnRollback(s.key());
            stored.add(s);
            Guard.requireState(s.sha256().equals(file.sha256()), "creditor_request.document_changed",
                    "O documento mudou durante o envio. Tente de novo");
        }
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
            stored.forEach(s -> fileCleanup.deleteAfterCommit(s.key()));
            return conversation(ctx);
        }
        Instant now = Instant.now(clock);
        CreditorRequest request = requests.findOpenForUpdate(ContextType.DISPUTE, ctx.id()).orElse(null);
        long bytes = files.stream().mapToLong(f -> f.bytes().length).sum();
        MessageLimits.Usage usage = queries.usage(ctx.creditorId(), ctx.id(), request == null ? null : request.getId(),
                MessageLimits.startOfDay(now, TimeConfig.BUSINESS_ZONE));
        MessageLimits.exceeded(usage, files.size(), bytes).ifPresent(limit -> {
            // nada foi gravado no banco até aqui: o evento e a métrica da recusa ficam na mesma transação, que é
            // confirmada (noRollbackFor), sem abrir uma segunda conexão (SEG-20261205-77); os arquivos saem
            stored.forEach(s -> fileCleanup.deleteAfterCommit(s.key()));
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
            List<UUID> documentIds = new ArrayList<>();
            for (int i = 0; i < files.size(); i++) {
                Checked file = files.get(i);
                StoredFile s = stored.get(i);
                RequestDocument doc = documents.save(new RequestDocument(conversation, message, s.key(),
                        file.fileName(), file.contentType(), s.size(), s.sha256()));
                jobQueue.enqueue(CreditorRequestDocumentScanJob.TYPE,
                        new CreditorRequestDocumentScanJob.Payload(doc.getId()), null,
                        "creditor_request_document_scan:" + doc.getId());
                documentIds.add(doc.getId());
                businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_DOCUMENT_QUARANTINED,
                        conversation).attr("contentType", doc.getContentType()).attr("size", doc.getSize()));
            }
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
                        .isPresent())
                .orElseThrow(() -> ResourceNotFoundException.of("creditor_request_document", documentId));
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "creditor_request_document", "resourceId", documentId.toString(),
                        "category", FileCategory.CREDITOR_REQUEST_DOCUMENT.name(), "origin", "creditor_portal")));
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
        List<ConversationMessage> items = messages.findByRequestIdInOrderByCreatedAtAscSequenceNumberAsc(ids).stream()
                .sorted(Comparator.comparing(RequestMessage::getCreatedAt))
                .map(m -> new ConversationMessage(m.getId(), m.getSequenceNumber(), m.getKind().name(),
                        author(m, me), m.getCreatedAt(), m.getBody(),
                        byMessage.getOrDefault(m.getId(), List.of()).stream().map(CreditorRequestService::document)
                                .toList()))
                .toList();
        boolean awaiting = open != null && open.isAwaitingAgency();
        return new DisputeConversation(!ctx.open(), awaiting,
                awaiting ? open.getAgencyDueOn() : null, awaiting && open.isAgencyOverdue(today), items);
    }

    /** O credor nunca vê quem respondeu na assessoria: só "Assessoria". */
    private static String author(RequestMessage m, UUID me) {
        if (m.getAuthorType() == AuthorType.CREDITOR) {
            return me.equals(m.getAuthorId()) ? "YOU" : "TEAM";
        }
        return "AGENCY";
    }

    private static ConversationDocument document(RequestDocument d) {
        String status = switch (d.getStatus()) {
            case PENDING_SCAN -> "IN_VERIFICATION";
            case AVAILABLE -> "AVAILABLE";
            case REJECTED -> "REJECTED";
            case FAILED, REMOVED -> "UNAVAILABLE";
        };
        boolean available = d.isAvailable();
        return new ConversationDocument(d.getId(), d.getFileName(), d.getSize(), status,
                available && d.getVerdict() == RequestDocument.Verdict.NOT_SCANNED, available ? d.getSha256() : null);
    }

    /** Documento conferido antes de qualquer gravação: tamanho lido (não o declarado), tipo pelo conteúdo, PDF sem ativo. */
    private static List<Checked> check(List<DocumentUpload> uploads) {
        Guard.require(uploads.size() <= MessageLimits.DOCUMENTS_PER_MESSAGE, "creditor_request.too_many_documents",
                "No máximo %d documentos por mensagem".formatted(MessageLimits.DOCUMENTS_PER_MESSAGE));
        List<Checked> checked = new ArrayList<>();
        for (DocumentUpload upload : uploads) {
            Guard.require(upload != null && upload.content() != null, "creditor_request.document_empty",
                    "Um dos documentos está vazio");
            byte[] bytes;
            try {
                bytes = upload.content().readNBytes(Math.toIntExact(MessageLimits.DOCUMENT_MAX_BYTES) + 1);
            } catch (IOException e) {
                throw new UncheckedIOException("Falha ao ler o documento enviado", e);
            }
            Guard.require(bytes.length > 0, "creditor_request.document_empty", "Um dos documentos está vazio");
            Guard.require(bytes.length <= MessageLimits.DOCUMENT_MAX_BYTES, "creditor_request.document_too_large",
                    "Cada documento pode ter até 10 MB");
            String type = FileSignatures.detect(bytes, Math.min(bytes.length, FileSignatures.HEADER_BYTES))
                    .orElseThrow(() -> new BusinessRuleException("creditor_request.document_type_invalid",
                            "Os documentos devem ser PDF, PNG ou JPEG (conferido pelo conteúdo do arquivo)"));
            if ("application/pdf".equals(type)) {
                switch (PdfActiveContent.inspect(bytes)) {
                    case ACTIVE_CONTENT -> throw new BusinessRuleException("creditor_request.document_pdf_active_content",
                            "Um PDF contém JavaScript ou conteúdo ativo e foi recusado por segurança. Gere o arquivo de novo sem scripts (por exemplo, \"imprimir como PDF\")");
                    case UNREADABLE -> throw new BusinessRuleException("creditor_request.document_pdf_unreadable",
                            "Não foi possível abrir um dos PDFs para conferir (protegido por senha ou corrompido). Envie o arquivo sem senha");
                    case SAFE -> {
                        // segue
                    }
                }
            }
            checked.add(new Checked(upload.fileName(), type, bytes, sha256(bytes)));
        }
        return checked;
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

    static String neutralName(String contentType) {
        return switch (contentType) {
            case "application/pdf" -> "documento.pdf";
            case "image/png" -> "documento.png";
            default -> "documento.jpg";
        };
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Checked(String fileName, String contentType, byte[] bytes, String sha256) {
    }
}
