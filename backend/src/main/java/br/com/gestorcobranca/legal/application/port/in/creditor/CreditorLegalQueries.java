package br.com.gestorcobranca.legal.application.port.in.creditor;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Fases do jurídico do devedor no credor do ator para a ficha "Devedor" do portal do credor (ADR 0020; decisão do
 * responsável de 08/12/2026: só fases). Só o ator {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}, na própria
 * transação somente leitura com o tempo limite das fontes do portal; só casos jurídicos com {@code creditor_id} = credor
 * do ator, filtrados no SQL. Nunca o número do processo, o escritório, o responsável, as custas, o motivo da fase ou o
 * resultado.
 */
public interface CreditorLegalQueries {

    /** Encaminhamento, medida extrajudicial, ação ajuizada e encerramento. Ordem e posição de {@link TimelineQuery}. */
    List<LegalEvent> timeline(UUID debtorId, TimelineQuery query);

    /**
     * @param kind     LEGAL_REFERRED, LEGAL_EXTRAJUDICIAL, LEGAL_FILED ou LEGAL_CLOSED
     * @param kindRank ordem do tipo no dia (faixa 600 do legal)
     * @param titleId  um título do caso jurídico (o primeiro), para o link à ficha do título
     */
    record LegalEvent(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID titleId) {
    }

    /** Tipos e ordem no dia (faixa 600: só o legal). */
    enum Kind {
        LEGAL_REFERRED(610), LEGAL_EXTRAJUDICIAL(620), LEGAL_FILED(630), LEGAL_CLOSED(640);

        private final int rank;

        Kind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }
}
