package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.repository.CreditorRequestRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestDocumentRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.jobs.JobContext;
import br.com.gestorcobranca.shared.jobs.JobHandler;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import br.com.gestorcobranca.shared.storage.MalwareScanner;
import br.com.gestorcobranca.shared.storage.MalwareScanner.MalwareScanUnavailableException;
import br.com.gestorcobranca.shared.storage.MalwareScanner.ScanResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Verificação de malware do documento anexado pelo credor a uma mensagem ({@code creditorrequest.document_scan}), como
 * ator de sistema no tenant — mesmo comportamento das evidências de reclamação (decisão 1889): limpo ou verificação
 * desligada → cópia para {@link FileCategory#CREDITOR_REQUEST_DOCUMENT} e remoção da quarentena; infectado → conteúdo
 * apagado, {@code MALWARE_DETECTED} e auditoria; verificador indisponível → nova tentativa; na última, {@code FAILED}
 * com o conteúdo apagado (nunca liberado sem veredito). Payload só com o id.
 */
@Component
class CreditorRequestDocumentScanJob implements JobHandler<CreditorRequestDocumentScanJob.Payload> {

    static final String TYPE = "creditorrequest.document_scan";
    static final int MAX_ATTEMPTS = 8;
    private static final Logger LOG = LoggerFactory.getLogger(CreditorRequestDocumentScanJob.class);

    record Payload(UUID documentId) {
    }

    private final RequestDocumentRepository documents;
    private final CreditorRequestRepository requests;
    private final FileStorage fileStorage;
    private final MalwareScanner scanner;
    private final CreditorRequestFileCleanup fileCleanup;
    private final AuditTrail auditTrail;
    private final AccessLogger accessLogger;
    private final BusinessEventLogger businessEvents;
    private final CreditorRequestMetrics metrics;
    private final Clock clock;

    CreditorRequestDocumentScanJob(RequestDocumentRepository documents, CreditorRequestRepository requests,
                                   FileStorage fileStorage, MalwareScanner scanner,
                                   CreditorRequestFileCleanup fileCleanup, AuditTrail auditTrail,
                                   AccessLogger accessLogger, BusinessEventLogger businessEvents,
                                   CreditorRequestMetrics metrics, Clock clock) {
        this.documents = documents;
        this.requests = requests;
        this.fileStorage = fileStorage;
        this.scanner = scanner;
        this.fileCleanup = fileCleanup;
        this.auditTrail = auditTrail;
        this.accessLogger = accessLogger;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<Payload> payloadType() {
        return Payload.class;
    }

    @Override
    public int maxAttempts() {
        return MAX_ATTEMPTS;
    }

    @Override
    public void handle(JobContext context, Payload payload) {
        RequestDocument document = documents.findByIdForUpdate(payload.documentId()).orElse(null);
        if (document == null || !document.isPending()) {
            return;
        }
        CreditorRequest request = requests.findById(document.getRequestId()).orElseThrow();
        document.attempt();
        Instant started = Instant.now(clock);
        String quarantineKey = document.getFileKey();
        ScanResult result;
        try (InputStream in = fileStorage.open(quarantineKey)) {
            result = scanner.scan(in);
        } catch (MalwareScanUnavailableException e) {
            metrics.documentScan(scanner.engine(), "unavailable");
            if (context.attempt() >= maxAttempts()) {
                document.failed(Instant.now(clock));
                documents.save(document);
                fileCleanup.deleteAfterCommit(quarantineKey);
                auditTrail.record(AuditEntry.of("creditor_request.document_failed", "dispute", request.getContextId())
                        .creditor(request.getCreditorId())
                        .meta("requestId", request.getId())
                        .meta("documentId", document.getId())
                        .meta("sha256", document.getSha256()));
                LOG.atError().addKeyValue("documentId", document.getId())
                        .log("Documento de mensagem do credor sem veredito de malware após todas as tentativas; não liberado");
                return;
            }
            throw e;
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao ler o documento da quarentena", e);
        }
        metrics.documentScanDuration(scanner.engine(), Duration.between(started, Instant.now(clock)));
        Instant now = Instant.now(clock);
        String eventType;
        if (result.verdict() == MalwareScanner.Verdict.INFECTED) {
            document.infected(scanner.engine(), result.signature(), now);
            documents.save(document);
            fileCleanup.deleteAfterCommit(quarantineKey);
            auditTrail.record(AuditEntry.of("creditor_request.document_infected", "dispute", request.getContextId())
                    .creditor(request.getCreditorId())
                    .meta("requestId", request.getId())
                    .meta("documentId", document.getId())
                    .meta("sha256", document.getSha256())
                    .meta("engine", scanner.engine())
                    .meta("signature", document.getSignature()));
            accessLogger.log(AccessEvent.anonymous(AccessEventType.MALWARE_DETECTED, context.tenantId(), null,
                    Map.of("resource", "creditor_request_document", "resourceId", document.getId().toString(),
                            "creditorId", request.getCreditorId().toString(), "sha256", document.getSha256(),
                            "signature", String.valueOf(document.getSignature()))));
            LOG.atWarn().addKeyValue("documentId", document.getId()).addKeyValue("signature", document.getSignature())
                    .log("Documento de mensagem do credor com malware: conteúdo apagado, não liberado");
            eventType = BusinessEventTypes.CREDITOR_REQUEST_DOCUMENT_INFECTED;
        } else {
            StoredFile stored;
            try (InputStream in = fileStorage.open(quarantineKey)) {
                // nome neutro também na chave liberada: o nome original fica só cifrado no banco
                stored = fileStorage.store(FileCategory.CREDITOR_REQUEST_DOCUMENT,
                        CreditorRequestService.neutralName(document.getContentType()), document.getContentType(), in,
                        document.getSize());
            } catch (IOException e) {
                throw new UncheckedIOException("Falha ao ler o documento da quarentena", e);
            }
            fileCleanup.deleteOnRollback(stored.key());
            if (!stored.sha256().equals(document.getSha256())) {
                throw new IllegalStateException("O documento mudou na quarentena");
            }
            document.release(result.verdict() == MalwareScanner.Verdict.CLEAN ? RequestDocument.Verdict.CLEAN
                    : RequestDocument.Verdict.NOT_SCANNED, scanner.engine(), stored.key(), now);
            documents.save(document);
            fileCleanup.deleteAfterCommit(quarantineKey);
            auditTrail.record(AuditEntry.of("creditor_request.document_released", "dispute", request.getContextId())
                    .creditor(request.getCreditorId())
                    .meta("requestId", request.getId())
                    .meta("documentId", document.getId())
                    .meta("sha256", document.getSha256())
                    .meta("verdict", document.getVerdict()));
            eventType = BusinessEventTypes.CREDITOR_REQUEST_DOCUMENT_RELEASED;
        }
        metrics.documentScan(scanner.engine(), result.verdict().name().toLowerCase(Locale.ROOT));
        businessEvents.log(CreditorRequestEvents.base(eventType, request)
                .attr("verdict", document.getVerdict())
                .attr("engine", scanner.engine())
                .attr("attempts", document.getAttempts())
                .attr("minutesInQuarantine", Duration.between(document.getCreatedAt(), now).toMinutes()));
    }
}
