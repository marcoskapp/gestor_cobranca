package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.repository.CreditorRequestRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestDocumentRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestMessageRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Reações da conversa aos fatos dos outros módulos (decisões 1886 e 1892), como ator de sistema no tenant: a
 * contestação encerrada encerra a conversa; o pedido formal ao credor registra o fato e tira a conversa da pendência;
 * o devedor anonimizado apaga o texto e os documentos (SEG-20261205-75; decisão 1899). Auditoria só com contagens e ids.
 */
@Service
@Transactional
class CreditorRequestReactions {

    private final CreditorRequestRepository requests;
    private final RequestMessageRepository messages;
    private final RequestDocumentRepository documents;
    private final CreditorRequestFileCleanup fileCleanup;
    private final CreditorRequestQueries queries;
    private final AuditTrail auditTrail;
    private final Clock clock;

    CreditorRequestReactions(CreditorRequestRepository requests, RequestMessageRepository messages,
                             RequestDocumentRepository documents, CreditorRequestFileCleanup fileCleanup,
                             CreditorRequestQueries queries, AuditTrail auditTrail, Clock clock) {
        this.requests = requests;
        this.messages = messages;
        this.documents = documents;
        this.fileCleanup = fileCleanup;
        this.queries = queries;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    /** Contestação resolvida ou retirada: a conversa aberta fica só leitura e sai da pendência. */
    void disputeClosed(UUID disputeId) {
        requests.findOpenForUpdate(ContextType.DISPUTE, disputeId).ifPresent(request -> {
            if (request.closeByContext(Instant.now(clock))) {
                requests.save(request);
                auditTrail.record(AuditEntry.of("creditor_request.closed", "dispute", disputeId)
                        .creditor(request.getCreditorId())
                        .meta("requestId", request.getId())
                        .meta("reason", "CONTEXT_CLOSED"));
            }
        });
    }

    /**
     * Pedido formal da assessoria ao credor: registrado na conversa aberta (se houver) e a conversa deixa de aguardar a
     * assessoria — o pedido é a resposta. Sem conversa aberta, nada a fazer (a assessoria não abre conversa).
     */
    void formalRequestSent(UUID disputeId, UUID creditorId, UUID formalRequestId) {
        requests.findOpenForUpdate(ContextType.DISPUTE, disputeId)
                .filter(r -> r.getCreditorId().equals(creditorId))
                .ifPresent(request -> {
                    int sequence = request.agencyAnswer(Instant.now(clock));
                    RequestMessage message = messages.save(RequestMessage.formalRequest(request, sequence,
                            formalRequestId));
                    requests.save(request);
                    auditTrail.record(AuditEntry.of("creditor_request.formal_request_recorded", "dispute", disputeId)
                            .creditor(request.getCreditorId())
                            .meta("requestId", request.getId())
                            .meta("messageId", message.getId())
                            .meta("formalRequestId", formalRequestId));
                });
    }

    /**
     * Devedor anonimizado: em todas as conversas dele (também as de contestação encerrada), o texto sai, os documentos
     * são apagados — também a cópia do documento já juntado, que continua como evidência no collection (AQ-02) — e o
     * nome de todos os arquivos sai. Antes, a trava exclusiva do devedor espera os envios em curso e o devedor fica
     * registrado como anonimizado: envio depois disso é recusado (decisão 1899). Idempotente.
     */
    void debtorAnonymized(UUID debtorId, UUID sourceEventId) {
        Instant now = Instant.now(clock);
        queries.lockDebtorForAnonymization(debtorId);
        queries.markDebtorAnonymized(debtorId, now, sourceEventId);
        for (CreditorRequest request : requests.findByDebtorIdForUpdate(debtorId)) {
            int texts = 0;
            for (RequestMessage message : messages.findByRequestIdOrderBySequenceNumberAsc(request.getId())) {
                if (message.anonymize(now)) {
                    messages.save(message);
                    texts++;
                }
            }
            int removed = 0;
            int names = 0;
            List<RequestDocument> docs = documents.findByRequestIdOrderByCreatedAtAsc(request.getId());
            for (RequestDocument doc : docs) {
                boolean removable = doc.getStatus() == RequestDocument.Status.PENDING_SCAN
                        || doc.getStatus() == RequestDocument.Status.AVAILABLE;
                if (removable) {
                    fileCleanup.deleteAfterCommit(doc.remove(now));
                    documents.save(doc);
                    removed++;
                } else if (doc.forgetName()) {
                    documents.save(doc);
                    names++;
                }
            }
            if (texts + removed + names > 0) {
                auditTrail.record(AuditEntry.of("creditor_request.anonymized", "dispute", request.getContextId())
                        .creditor(request.getCreditorId())
                        .meta("requestId", request.getId())
                        .meta("texts", texts)
                        .meta("documentsRemoved", removed)
                        .meta("namesRemoved", names));
            }
        }
    }
}
