package br.com.gestorcobranca.creditorrequest.application.port.in.creditor;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Instruções do credor sobre o devedor para a ficha "Devedor" do portal do credor (ADR 0020). Só o ator
 * {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}, na própria transação somente leitura com o tempo limite
 * das fontes do portal. Só instruções do credor do ator no título ou no caso do devedor (nunca as da carteira ou do
 * credor inteiro, nem a mensagem da contestação); as de outras pessoas do credor aparecem, menos "Situação do devedor",
 * que só aparece a quem a enviou (decisão 1938). Nunca o texto, os documentos ou quem atendeu na assessoria.
 */
public interface CreditorDebtorRequestQueries {

    /**
     * Instruções abertas no período (uma por pedido, com a situação atual). Ordem e posição de {@link TimelineQuery};
     * {@link TimelineQuery#titleIds()} filtra pelos títulos (o filtro de carteira; o creditorrequest não tem carteira).
     */
    List<RequestEvent> timeline(UUID debtorId, TimelineQuery query);

    /**
     * @param kind      REQUEST_OPENED
     * @param kindRank  ordem do tipo no dia (faixa 500 do creditorrequest)
     * @param theme     SUSPEND, RESUME, INFORMATION, DEBTOR_SITUATION ou OTHER
     * @param location  TITLE ou CASE
     * @param effect    IMMEDIATE, RULE, INFORMATION ou outro efeito codificado do pedido
     * @param situation RECEIVED, IN_ANALYSIS, DONE, DECLINED ou CLOSED
     * @param sentByYou a própria pessoa enviou
     */
    record RequestEvent(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID requestId, String protocol,
                        String theme, String location, String effect, String situation, UUID titleId,
                        boolean sentByYou) {
    }

    /** Tipos e ordem no dia (faixa 500: só o creditorrequest). */
    enum Kind {
        REQUEST_OPENED(510);

        private final int rank;

        Kind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }
}
