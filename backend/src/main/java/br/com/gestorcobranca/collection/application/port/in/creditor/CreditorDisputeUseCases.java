package br.com.gestorcobranca.collection.application.port.in.creditor;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Contestações no portal do credor (ADR 0011, fatia 5). O credor vem sempre do ator {@code CREDITOR}; o portal só
 * mostra as contestações em que a assessoria pediu a posição do credor, e contestação de outro credor (ou sem pedido)
 * responde 404 igual, com {@code SCOPE_DENIED} quando for de outro credor. A resposta registra a posição e os documentos
 * (pela quarentena), encerra o "aguardando o credor" do pedido e <b>nunca</b> resolve a contestação: quem decide é a
 * assessoria (decisões 784 e 798).
 */
public interface CreditorDisputeUseCases {

    /** Contestações com pedido ao credor: as que aguardam a resposta primeiro (pelo prazo), depois as demais. */
    List<CreditorDisputeSummary> disputes();

    CreditorDisputeDetail dispute(UUID disputeId);

    /**
     * Contestações que aguardam a resposta do credor — o mesmo filtro da situação {@code AWAITING_YOU} da lista
     * ({@link #disputes()}): contestação aberta com pedido na fila, enviado ou com falha de envio. As contagens valem
     * para todas (até o teto de proteção da lista); os itens vêm pelo prazo, os vencidos primeiro, até {@code limit}.
     * Vence logo = prazo de hoje até {@value #DUE_SOON_DAYS} dias, ainda não vencido.
     */
    CreditorDisputesAwaiting awaiting(int limit);

    int DUE_SOON_DAYS = 2;

    /**
     * Documento enviado no pedido da assessoria ou trazido por uma resposta do credor (já liberado da quarentena);
     * registra {@code FILE_DOWNLOADED}. O chamador fecha o stream.
     */
    CreditorDocumentContent download(UUID disputeId, UUID documentId);

    /** Responde a um pedido que aguarda o credor ({@code CREDITOR_DISPUTE_RESPOND}); o instante é o do servidor. */
    CreditorDisputeDetail respond(UUID disputeId, CreditorDisputeResponseCommand command,
                                  List<CreditorDocumentUpload> documents);

    /**
     * Declara se recebeu o produto devolvido ({@code CREDITOR_DISPUTE_RESPOND}; fase C1, decisões 1876–1882), na
     * contestação aberta que aguarda a devolução (senão 409). <b>Sem efeito</b> na contestação: vira pendência na
     * assessoria, onde uma pessoa confirma ou recusa com motivo. "Não recebi" só depois do prazo da devolução; a data do
     * recebimento nem futura nem anterior ao início da espera (422). Nova declaração substitui a aberta. Instante e
     * relógio do servidor; {@code idempotencyKey} (8 a 80 caracteres) obrigatória: a repetição com a mesma chave e o
     * mesmo conteúdo devolve a ficha sem gravar de novo, com outro conteúdo → 409.
     */
    CreditorDisputeDetail reportReturn(UUID disputeId, CreditorReturnReportCommand command, String idempotencyKey);

    /**
     * @param outcome    RECEIVED ou NOT_RECEIVED
     * @param reportedOn quando recebeu (só em RECEIVED)
     * @param note       observação opcional (até 1000 caracteres; nunca vai para log, evento ou métrica)
     */
    record CreditorReturnReportCommand(String outcome, LocalDate reportedOn, String note) {
    }

    /**
     * @param type             natureza da contestação (NOT_RECOGNIZED, ALREADY_PAID, WRONG_AMOUNT, FRAUD, PRESCRIBED,
     *                         PRODUCT_OR_SERVICE ou OTHER)
     * @param situation        AWAITING_YOU (há pedido sem resposta), ANSWERED (respondida, em análise pela assessoria)
     *                         ou CLOSED (contestação encerrada)
     * @param outcome          resultado quando encerrada: UPHELD, REJECTED, PARTIALLY_UPHELD ou WITHDRAWN (o devedor
     *                         desistiu); nulo enquanto aberta
     * @param requestedDueDate prazo pedido ao credor (o do pedido que aguarda; sem pedido aguardando, o do último)
     * @param overdue          há pedido aguardando com o prazo vencido
     */
    record CreditorDisputeSummary(UUID id, String protocol, String type, String situation, String outcome,
                                  Instant openedAt, BigDecimal disputedAmount, int titleCount,
                                  LocalDate requestedDueDate, boolean overdue, Instant lastResponseAt,
                                  Instant closedAt) {
    }

    /** @param titleId título (link para a ficha do título, Portal 2); @param externalId número do título no credor */
    record CreditorDisputedTitle(UUID titleId, String externalId, Integer installmentNumber, LocalDate dueDate,
                                 BigDecimal openBalance) {
    }

    record CreditorDisputeDocument(UUID id, String fileName, long size, String sha256) {
    }

    /**
     * Pedido da assessoria ao credor, com o assunto e o texto como foram enviados por e-mail.
     *
     * @param awaiting a assessoria aguarda a resposta deste pedido
     */
    record CreditorDisputeRequest(UUID id, int sequenceNumber, Instant sentAt, LocalDate requestedDueDate,
                                  boolean awaiting, boolean overdue, String subject, String body,
                                  List<CreditorDisputeDocument> documents) {
    }

    /**
     * @param position  CONFIRMS_DEBT, ACCEPTS_CLAIM, PARTIAL ou INFORMATION
     * @param origin    CREDITOR_PORTAL (no portal), INTEGRATION (pela API pública) ou AGENCY (registrada pela
     *                  assessoria a partir de outro canal)
     * @param note      resumo da resposta — só o escrito no portal (o resumo registrado pela assessoria é dela)
     * @param documents documentos já liberados da quarentena
     * @param commercialOutcome desfecho comercial (contestação de produto): REFUSED, RETURN_ACCEPTED,
     *                          EXCHANGE_OR_REPAIR, DISCOUNT ou CANCELLATION; nulo = não informado
     */
    record CreditorDisputeResponse(UUID id, UUID requestId, String position, String origin, String note,
                                   Instant receivedAt, List<CreditorDisputeDocument> documents,
                                   int documentsInVerification, int documentsRejected, String commercialOutcome,
                                   BigDecimal outcomeAmount, LocalDate returnDueDate) {
    }

    /**
     * @param product dados estruturados da alegação de produto ou serviço (nota fiscal, recebimento, o que o devedor
     *                pede, valor afetado); nunca o relato livre do devedor. Nulo = outro tipo ou não informados
     */
    record CreditorDisputeDetail(CreditorDisputeSummary summary, List<CreditorDisputedTitle> titles,
                                 List<CreditorDisputeRequest> requests, List<CreditorDisputeResponse> responses,
                                 CreditorProductClaim product, CreditorProductReturn productReturn) {
    }

    /**
     * Etapa da devolução na assessoria (decisão 1863): o credor vê se ela aguarda o produto, até quando e o que foi
     * confirmado. @param status AWAITING, RECEIVED, NOT_RETURNED ou CANCELLED
     * @param awaitedOn início da espera (data mínima do recebimento informado; nas esperas anteriores à fase C1, o dia
     *                  da abertura da contestação)
     */
    record CreditorProductReturn(String status, LocalDate dueDate, boolean overdue, LocalDate receivedOn,
                                 CreditorReturnReport report, LocalDate awaitedOn) {
    }

    /**
     * Declaração de recebimento mais recente do credor (fase C1); nula = nenhuma.
     *
     * @param outcome       RECEIVED ou NOT_RECEIVED
     * @param status        OPEN (a assessoria confirma), CONFIRMED, DECLINED (com o motivo) ou SUPERSEDED
     * @param mine          feita pela própria pessoa (as do time aparecem sem o nome)
     * @param declineReason motivo da assessoria para não confirmar (só em DECLINED)
     */
    record CreditorReturnReport(String outcome, LocalDate reportedOn, Instant reportedAt, boolean mine, String status,
                                Instant decidedAt, String declineReason) {
    }

    /** @param request RETURN, EXCHANGE, REPAIR ou DISCOUNT */
    record CreditorProductClaim(String invoiceNumber, LocalDate receivedOn, String request, BigDecimal affectedAmount) {
    }

    record CreditorDisputesAwaiting(int total, int dueSoon, int overdue, List<CreditorAwaitingDispute> items) {
    }

    /**
     * @param type             natureza da contestação (como em {@link CreditorDisputeSummary#type()})
     * @param requestedDueDate prazo pedido ao credor (o mais próximo dos pedidos que aguardam)
     */
    record CreditorAwaitingDispute(UUID id, String protocol, String type, LocalDate requestedDueDate, boolean overdue,
                                   boolean dueSoon) {
    }

    /**
     * @param position          CONFIRMS_DEBT, ACCEPTS_CLAIM, PARTIAL ou INFORMATION
     * @param commercialOutcome desfecho comercial (só na contestação de produto ou serviço), como em
     *                          {@link CreditorDisputeResponse#commercialOutcome()}; nulo = não informado
     * @param outcomeAmount     valor do abatimento (só com DISCOUNT)
     * @param returnDueDate     prazo para o devedor devolver o produto (opcional, só com RETURN_ACCEPTED)
     */
    record CreditorDisputeResponseCommand(UUID requestId, String position, String note, String commercialOutcome,
                                          BigDecimal outcomeAmount, LocalDate returnDueDate) {

        public CreditorDisputeResponseCommand(UUID requestId, String position, String note) {
            this(requestId, position, note, null, null, null);
        }
    }

    record CreditorDocumentUpload(String fileName, String contentType, long size, InputStream content) {
    }

    record CreditorDocumentContent(String fileName, String contentType, long size, String sha256,
                                   InputStream content) {
    }
}
