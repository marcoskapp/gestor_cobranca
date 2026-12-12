package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.collection.application.port.in.requests.CaseRequestContexts;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Effect;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.MessageKind;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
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
import java.util.UUID;

/**
 * Reações da conversa aos fatos dos outros módulos (decisões 1886 e 1892), como ator de sistema no tenant: a
 * contestação encerrada encerra a conversa; o pedido formal ao credor registra o fato e tira a conversa da pendência;
 * o devedor anonimizado recusa mensagens novas, esquece os nomes de arquivo, mantém a conversa da contestação e apaga
 * as instruções (decisões 1892 revista e 1899; SEG-20261205-75); o prazo de retenção {@code CREDITOR_REQUESTS} apaga o
 * texto e os documentos dos pedidos encerrados. Auditoria só com contagens e ids.
 */
@Service
@Transactional
class CreditorRequestReactions {

    private final CreditorRequestRepository requests;
    private final RequestMessageRepository messages;
    private final RequestDocumentRepository documents;
    private final CreditorRequestFileCleanup fileCleanup;
    private final CreditorRequestQueries queries;
    private final InstructionLocations locations;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final Clock clock;

    CreditorRequestReactions(CreditorRequestRepository requests, RequestMessageRepository messages,
                             RequestDocumentRepository documents, CreditorRequestFileCleanup fileCleanup,
                             CreditorRequestQueries queries, InstructionLocations locations, AuditTrail auditTrail,
                             BusinessEventLogger businessEvents, Clock clock) {
        this.requests = requests;
        this.messages = messages;
        this.documents = documents;
        this.fileCleanup = fileCleanup;
        this.queries = queries;
        this.locations = locations;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.clock = clock;
    }

    /**
     * Título que saiu da suspensão: se a assessoria retomou uma suspensão pedida no portal, o credor recebe a mensagem do
     * sistema no pedido de origem — o que o debt guardou na retomada (decisões 1935 e 1958), não uma busca por data.
     * Sem retomada registrada no debt, nada a fazer; a última retomada fica no título mesmo com uma suspensão seguinte, e
     * a conferência do {@code RESUMED} sob trava ignora a repetição. Idempotente.
     */
    void titleLeftSuspension(UUID titleId) {
        TitleRequestContexts.TitleContext t = locations.titleForSystem(titleId);
        if (t.creditorReleasedRequestId() == null || t.creditorReleaseReason() == null) {
            return;
        }
        resumed(t.creditorReleasedRequestId(), ContextType.TITLE, titleId, t.creditorReleaseReason(), "title");
    }

    /**
     * Marca do credor retirada do caso pela assessoria ({@code CaseCreditorHoldChanged}, decisão 1957): a mesma mensagem
     * no pedido de origem que o collection guardou na retomada. A última retomada fica no caso mesmo que a marca seja
     * posta de novo antes desta reação (decisão 1958); repetida, a conferência do {@code RESUMED} sob trava a ignora.
     */
    void caseHoldReleased(UUID caseId) {
        CaseRequestContexts.CaseContext c = locations.caseForSystem(caseId);
        if (c.releasedRequestId() == null || c.releaseReason() == null) {
            return;
        }
        resumed(c.releasedRequestId(), ContextType.CASE, caseId, c.releaseReason(), "case");
    }

    /**
     * Mensagem {@code RESUMED:<motivo>} no pedido de origem, conferido (suspensão imediata do mesmo título ou caso). A
     * existência da mensagem é conferida depois de travar o pedido: duas reações ao mesmo tempo gravam uma só.
     */
    private void resumed(UUID requestId, ContextType type, UUID ownerId, String releaseReason, String target) {
        requests.findByIdForUpdate(requestId)
                .filter(r -> r.getEffect() == Effect.IMMEDIATE && r.getContextType() == type)
                .filter(r -> ownerId.equals(type == ContextType.TITLE ? r.getTitleId() : r.getCaseId()))
                .filter(r -> !messages.existsByRequestIdAndSystemCodeStartingWith(r.getId(), "RESUMED"))
                .ifPresent(r -> {
                    Instant now = Instant.now(clock);
                    RequestMessage message = messages.save(RequestMessage.system(r, r.systemRecord(now),
                            MessageKind.SITUATION_CHANGED, "RESUMED:" + releaseReason));
                    requests.save(r);
                    auditTrail.record(AuditEntry.of("creditor_request.resumed", "creditor_request", r.getId())
                            .creditor(r.getCreditorId())
                            .meta("messageId", message.getId())
                            .meta("target", target)
                            .meta("releaseReason", releaseReason));
                    businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_RESUMED, r)
                            .attr("target", target).attr("reason", releaseReason));
                });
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
     * Devedor anonimizado (decisões 1892 revista e 1899). Antes, a trava exclusiva do devedor espera os envios em curso
     * (do credor e da assessoria) e o devedor fica registrado como anonimizado: envio depois disso é recusado dos dois
     * lados. Na conversa da contestação, o texto e os documentos ficam — também a cópia dos já juntados —, para o
     * exercício regular de direitos (LGPD art. 7º VI), até o prazo de retenção; só os nomes de arquivo saem. Nas
     * instruções do Portal 3 (inclusive "Situação do devedor", que pode trazer dado sensível), o texto sai e os
     * documentos são apagados, como antes. Idempotente.
     */
    void debtorAnonymized(UUID debtorId, UUID sourceEventId) {
        Instant now = Instant.now(clock);
        queries.lockDebtorForAnonymization(debtorId);
        queries.markDebtorAnonymized(debtorId, now, sourceEventId);
        for (CreditorRequest request : requests.findByDebtorIdForUpdate(debtorId)) {
            if (request.getContextType() == ContextType.DISPUTE) {
                keepDisputeConversation(request, now);
                continue;
            }
            // instrução aberta do devedor encerra (Portal 3): o texto sai e não há mais o que fazer nela
            if (request.closeByAnonymization(now)) {
                requests.save(request);
                auditTrail.record(AuditEntry.of("creditor_request.closed", "creditor_request", request.getId())
                        .creditor(request.getCreditorId())
                        .meta("reason", "ANONYMIZED"));
            }
            Erased erased = erase(request, now);
            if (erased.any()) {
                auditTrail.record(AuditEntry.of("creditor_request.anonymized", "creditor_request", request.getId())
                        .creditor(request.getCreditorId())
                        .meta("requestId", request.getId())
                        .meta("scope", "INSTRUCTION")
                        .meta("texts", erased.texts())
                        .meta("documentsRemoved", erased.documents())
                        .meta("namesRemoved", erased.names()));
            }
        }
    }

    /** Contestação: texto e documentos ficam (até a retenção); só o nome original de cada arquivo sai. */
    private void keepDisputeConversation(CreditorRequest request, Instant now) {
        int names = 0;
        int documentsKept = 0;
        for (RequestDocument doc : documents.findByRequestIdOrderByCreatedAtAsc(request.getId())) {
            if (doc.forgetName()) {
                documents.save(doc);
                names++;
            }
            if (doc.getFileKey() != null) {
                documentsKept++;
            }
        }
        int textsKept = (int) messages.findByRequestIdOrderBySequenceNumberAsc(request.getId()).stream()
                .filter(m -> m.getBody() != null).count();
        auditTrail.record(AuditEntry.of("creditor_request.anonymized", "dispute", request.getContextId())
                .creditor(request.getCreditorId())
                .meta("requestId", request.getId())
                .meta("scope", "DISPUTE")
                .meta("textsKept", textsKept)
                .meta("documentsKept", documentsKept)
                .meta("namesRemoved", names));
    }

    /**
     * Prazo de retenção {@code CREDITOR_REQUESTS} vencido (pedido encerrado antes do corte, conferido de novo sob a
     * trava do pedido): o texto sai, os documentos são apagados — também a cópia dos já juntados; a evidência fica no
     * collection — e os nomes de arquivo saem. Idempotente. @return se apagou algo
     */
    boolean retentionExpired(UUID requestId, Instant closedBefore) {
        Instant now = Instant.now(clock);
        return requests.findByIdForUpdate(requestId)
                .filter(r -> !r.isOpen() && r.getClosedAt() != null && r.getClosedAt().isBefore(closedBefore))
                .map(r -> {
                    Erased erased = erase(r, now);
                    if (erased.any()) {
                        // na contestação, na trilha da contestação (como a anonimização e a resposta)
                        boolean dispute = r.getContextType() == ContextType.DISPUTE;
                        auditTrail.record(AuditEntry.of("creditor_request.retention_erased",
                                        dispute ? "dispute" : "creditor_request", dispute ? r.getContextId() : r.getId())
                                .creditor(r.getCreditorId())
                                .meta("requestId", r.getId())
                                .meta("contextType", r.getContextType().name())
                                .meta("texts", erased.texts())
                                .meta("documentsRemoved", erased.documents())
                                .meta("namesRemoved", erased.names()));
                    }
                    return erased.any();
                })
                .orElse(false);
    }

    /** Texto fora, documentos com arquivo apagados (o arquivo sai depois do commit) e nomes esquecidos. */
    private Erased erase(CreditorRequest request, Instant now) {
        int texts = 0;
        for (RequestMessage message : messages.findByRequestIdOrderBySequenceNumberAsc(request.getId())) {
            if (message.eraseText(now)) {
                messages.save(message);
                texts++;
            }
        }
        int removed = 0;
        int names = 0;
        for (RequestDocument doc : documents.findByRequestIdOrderByCreatedAtAsc(request.getId())) {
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
        return new Erased(texts, removed, names);
    }

    private record Erased(int texts, int documents, int names) {

        boolean any() {
            return texts + documents + names > 0;
        }
    }
}
