package br.com.gestorcobranca.collection.application.port.in.creditor;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Cobrança do devedor no credor do ator para a ficha "Devedor" do portal do credor (ADR 0020). Só o ator
 * {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}; cada método na própria transação somente leitura com o
 * tempo limite das fontes do portal. Só casos, contatos e contestações com {@code creditor_id} = credor do ator,
 * filtrados no SQL. Do contato com o devedor sai só "atendido" e o dia (D11): nunca canal, hora, tentativas, operador,
 * resultado ou o texto; das contestações, só a existência, o dia e a situação (nunca o tipo, o relato ou a decisão).
 */
public interface CreditorDebtorCaseQueries {

    /**
     * Dia do último atendimento (contato efetivo) do devedor no credor, pelo mesmo critério da linha do tempo; vazio sem
     * atendimento.
     *
     * @param until último dia considerado (títulos todos devolvidos: o dia da última devolução); nulo = sem corte
     */
    java.util.Optional<LocalDate> lastAttendedOn(UUID debtorId, LocalDate until);

    /**
     * Atendimentos (no máximo um por dia) e contestações do devedor no credor. Ordem e posição de
     * {@link TimelineQuery}.
     */
    List<CaseEvent> timeline(UUID debtorId, TimelineQuery query);

    /**
     * @param kind      ATTENDED, DISPUTE_OPENED ou DISPUTE_CLOSED
     * @param kindRank  ordem do tipo no dia (faixa 200 do collection)
     * @param itemId    id do item (no atendimento, derivado do dia: nunca o da interação)
     * @param disputeId só quando a assessoria pediu a posição do credor (decisão 1423); senão nulo
     * @param titleId   um título da contestação (o primeiro), para o link à ficha do título
     */
    record CaseEvent(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID disputeId, UUID titleId) {
    }

    /** Tipos e ordem no dia (faixa 200: só o collection). */
    enum Kind {
        ATTENDED(210), DISPUTE_OPENED(220), DISPUTE_CLOSED(230);

        private final int rank;

        Kind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }
}
