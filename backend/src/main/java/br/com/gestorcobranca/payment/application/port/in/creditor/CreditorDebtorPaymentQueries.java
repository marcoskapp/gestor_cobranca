package br.com.gestorcobranca.payment.application.port.in.creditor;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Pagamentos do devedor no credor do ator para a ficha "Devedor" do portal do credor (ADR 0020). Só o ator
 * {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}, na própria transação somente leitura com o tempo limite
 * das fontes do portal; só pagamentos com {@code creditor_id} = credor do ator, filtrados no SQL. Nunca o meio, a
 * referência do provedor, o comprovante, a nota da revisão, o motivo do estorno ou quem revisou.
 */
public interface CreditorDebtorPaymentQueries {

    /** Pagamento recebido, estorno e pagamento informado no portal. Ordem e posição de {@link TimelineQuery}. */
    List<PaymentEvent> timeline(UUID debtorId, TimelineQuery query);

    /**
     * @param kind         PAYMENT_RECEIVED, PAYMENT_REVERSED ou PAYMENT_REPORTED
     * @param kindRank     ordem do tipo no dia (faixa 400 do payment)
     * @param receivedBy   AGENCY ou CREDITOR ("pago a você": recebido direto pelo credor)
     * @param reportStatus só em PAYMENT_REPORTED: IN_REVIEW, CONFIRMED, REJECTED ou REVERSED
     * @param titleId      o título quando o pagamento foi alocado a um título só (link do fato); nulo no pagamento de
     *                     acordo, sem alocação ou dividido entre títulos
     */
    record PaymentEvent(LocalDate occurredOn, int kindRank, UUID itemId, String kind, BigDecimal amount,
                        String receivedBy, String reportStatus, UUID titleId) {
    }

    /** Tipos e ordem no dia (faixa 400: só o payment). */
    enum Kind {
        PAYMENT_RECEIVED(410), PAYMENT_REVERSED(420), PAYMENT_REPORTED(430);

        private final int rank;

        Kind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }
}
