package br.com.gestorcobranca.negotiation.application.port.in.creditor;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Acordos do devedor no credor do ator para a ficha "Devedor" do portal do credor (ADR 0020). Só o ator
 * {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}; cada método na própria transação somente leitura com o
 * tempo limite das fontes do portal; só acordos com {@code creditor_id} = credor do ator, filtrados no SQL. Nunca
 * política, alçada, canal, quem negociou ou o valor pago da parcela (o pagamento é do {@code payment}).
 */
public interface CreditorDebtorAgreementQueries {

    /**
     * Acordo em vigor (FORMALIZED ou IN_PAYMENT) mais recente do devedor no credor, com o andamento das parcelas. Com
     * corte, o acordo em vigor <b>naquele dia</b>: formalizado até o corte e ainda em vigor ou encerrado (quitado,
     * quebrado, cancelado, renegociado) só depois dele, com as parcelas pagas até o corte — nada posterior aparece.
     *
     * @param until último dia considerado (títulos todos devolvidos: o dia da última devolução); nulo = hoje, sem corte
     */
    Optional<ActiveAgreement> activeOf(UUID debtorId, java.time.LocalDate until);

    /** Formalização, parcela paga, quitação, quebra, cancelamento e renegociação. Ordem de {@link TimelineQuery}. */
    List<AgreementEvent> timeline(UUID debtorId, TimelineQuery query);

    /** @param titleId um título do acordo (o primeiro), para o link à ficha do título */
    record ActiveAgreement(int installmentCount, int paidCount, UUID titleId) {
    }

    /**
     * @param kind              AGREEMENT_FORMALIZED, INSTALLMENT_PAID, AGREEMENT_SETTLED, AGREEMENT_BROKEN,
     *                          AGREEMENT_CANCELLED ou AGREEMENT_RENEGOTIATED
     * @param kindRank          ordem do tipo no dia (faixa 300 do negotiation)
     * @param titleId           um título do acordo (o primeiro), para o link à ficha do título
     * @param total             valor total do acordo (só na formalização)
     * @param installmentNumber número da parcela (só em INSTALLMENT_PAID)
     * @param installmentCount  parcelas do acordo
     */
    record AgreementEvent(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID titleId, BigDecimal total,
                          Integer installmentNumber, int installmentCount) {
    }

    /** Tipos e ordem no dia (faixa 300: só o negotiation). */
    enum Kind {
        AGREEMENT_FORMALIZED(310), INSTALLMENT_PAID(320), AGREEMENT_SETTLED(330), AGREEMENT_BROKEN(340),
        AGREEMENT_CANCELLED(350), AGREEMENT_RENEGOTIATED(360);

        private final int rank;

        Kind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }
}
