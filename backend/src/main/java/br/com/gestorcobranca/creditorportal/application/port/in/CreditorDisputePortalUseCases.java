package br.com.gestorcobranca.creditorportal.application.port.in;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Contestações no portal do credor (fatia 5): as que a assessoria pediu a posição do credor, a ficha com o pedido e os
 * documentos dele, e a resposta (posição, resumo e até 5 documentos, pela quarentena). A resposta nunca resolve a
 * contestação. Records próprios, com a lista de campos permitidos ao credor.
 */
public interface CreditorDisputePortalUseCases {

    List<DisputeItem> disputes();

    DisputeDetail dispute(UUID disputeId);

    DocumentContent download(UUID disputeId, UUID documentId);

    DisputeDetail respond(UUID disputeId, RespondCommand command, List<Upload> documents);

    /**
     * Declaração de recebimento do produto devolvido (fase C1): sem efeito até uma pessoa da assessoria confirmar.
     * {@code idempotencyKey} obrigatória.
     */
    DisputeDetail reportReturn(UUID disputeId, ReturnReportCommand command, String idempotencyKey);

    /** @param outcome RECEIVED ou NOT_RECEIVED; @param reportedOn só em RECEIVED; @param note opcional (até 1000) */
    record ReturnReportCommand(String outcome, LocalDate reportedOn, String note) {
    }

    /** @param situation AWAITING_YOU, ANSWERED ou CLOSED; @param outcome UPHELD, REJECTED, PARTIALLY_UPHELD ou WITHDRAWN */
    record DisputeItem(UUID id, String protocol, String type, String situation, String outcome, Instant openedAt,
                       BigDecimal disputedAmount, int titleCount, LocalDate requestedDueDate, boolean overdue,
                       Instant lastResponseAt, Instant closedAt) {
    }

    record TitleItem(UUID titleId, String externalId, Integer installmentNumber, LocalDate dueDate, BigDecimal openBalance) {
    }

    record DocumentItem(UUID id, String fileName, long size, String sha256) {
    }

    record RequestItem(UUID id, int sequenceNumber, Instant sentAt, LocalDate requestedDueDate, boolean awaiting,
                       boolean overdue, String subject, String body, List<DocumentItem> documents) {
    }

    /**
     * @param origin            CREDITOR_PORTAL, INTEGRATION ou AGENCY
     * @param note              só a escrita no portal
     * @param commercialOutcome desfecho comercial (contestação de produto): REFUSED, RETURN_ACCEPTED,
     *                          EXCHANGE_OR_REPAIR, DISCOUNT ou CANCELLATION; nulo = não informado
     */
    record ResponseItem(UUID id, UUID requestId, String position, String origin, String note, Instant receivedAt,
                        List<DocumentItem> documents, int documentsInVerification, int documentsRejected,
                        String commercialOutcome, BigDecimal outcomeAmount, LocalDate returnDueDate) {
    }

    /** @param product dados estruturados da alegação de produto (nunca o relato do devedor); nulo = outro tipo */
    record DisputeDetail(DisputeItem dispute, List<TitleItem> titles, List<RequestItem> requests,
                         List<ResponseItem> responses, ProductClaimItem product, ProductReturnItem productReturn) {
    }

    /**
     * Etapa da devolução na assessoria (decisão 1863); nula = não aguardou devolução.
     *
     * @param status    AWAITING, RECEIVED, NOT_RETURNED ou CANCELLED
     * @param awaitedOn início da espera: o recebimento informado não pode ser anterior (fase C1)
     */
    record ProductReturnItem(String status, LocalDate dueDate, boolean overdue, LocalDate receivedOn,
                             ReturnReportItem report, LocalDate awaitedOn) {
    }

    /**
     * Declaração de recebimento mais recente do credor (fase C1); nula = nenhuma.
     *
     * @param outcome       RECEIVED ou NOT_RECEIVED
     * @param status        OPEN (a assessoria confirma), CONFIRMED, DECLINED ou SUPERSEDED
     * @param mine          feita pela própria pessoa
     * @param declineReason motivo da assessoria para não confirmar (só em DECLINED)
     */
    record ReturnReportItem(String outcome, LocalDate reportedOn, Instant reportedAt, boolean mine, String status,
                            Instant decidedAt, String declineReason) {
    }

    /** @param request RETURN, EXCHANGE, REPAIR ou DISCOUNT */
    record ProductClaimItem(String invoiceNumber, LocalDate receivedOn, String request, BigDecimal affectedAmount) {
    }

    /** Desfecho comercial só na contestação de produto ou serviço (mesmas regras da assessoria). */
    record RespondCommand(UUID requestId, String position, String note, String commercialOutcome,
                          BigDecimal outcomeAmount, LocalDate returnDueDate) {

        public RespondCommand(UUID requestId, String position, String note) {
            this(requestId, position, note, null, null, null);
        }
    }

    record Upload(String fileName, String contentType, long size, InputStream content) {
    }

    record DocumentContent(String fileName, String contentType, long size, String sha256, InputStream content) {
    }
}
