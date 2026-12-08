package br.com.gestorcobranca.debt.application.port.out;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Leituras da ficha "Devedor" do portal do credor (ADR 0020) no schema do debt, <b>sempre</b> com o credor e o devedor
 * na mesma instrução (só os títulos do credor do ator; nunca fato só do devedor). Lê ids, datas, situação e valores —
 * nunca o número gravado do título (a referência de exibição sai da entidade), o nome, o documento ou o texto do motivo.
 */
public interface CreditorDebtorReader {

    /** Ids da página de títulos do devedor no credor, por (vencimento, id) depois da posição. */
    List<UUID> titlePage(UUID creditorId, UUID debtorId, LocalDate afterDue, UUID afterId, int limit);

    Totals totals(UUID creditorId, UUID debtorId);

    /** Fatos dos títulos (ordem e posição de {@link TimelineQuery}). */
    List<TitleEventRow> timeline(UUID creditorId, UUID debtorId, TimelineQuery query);

    Set<UUID> titleIdsIn(UUID creditorId, UUID debtorId, UUID portfolioId, int limit);

    /**
     * @param allReturned  todos os títulos do devedor no credor estão devolvidos (e há ao menos um)
     * @param lastReturnOn dia da última devolução (com {@code allReturned})
     */
    record Totals(int total, int inCollection, BigDecimal openBalance, boolean allReturned, LocalDate lastReturnOn) {
    }

    record TitleEventRow(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID titleId) {
    }
}
