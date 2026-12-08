package br.com.gestorcobranca.shared.paging;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Fatia de uma linha do tempo montada na leitura a partir de várias fontes (ficha "Devedor" do portal do credor, ADR
 * 0020). Cada fonte responde na mesma ordem — dia desc, {@code kindRank} asc, id do item desc (o id comparado como no
 * PostgreSQL: bytes sem sinal, igual à ordem do texto hexadecimal) — só com os itens estritamente depois de
 * {@link #after}, até {@link #limit} itens (o chamador pede um a mais para saber se há continuação). A junção e o cursor
 * opaco ficam no chamador.
 *
 * @param from        primeiro dia (inclusivo); nulo = sem limite inferior
 * @param until       último dia (inclusivo)
 * @param after       posição do último item já entregue; nulo na primeira página
 * @param kinds       tipos de item da fonte a incluir (códigos do dono; nunca vazio)
 * @param portfolioId só itens desta carteira (nulo = todas)
 * @param titleIds    só itens destes títulos, para fontes sem carteira própria (nulo = todos)
 * @param limit       itens a devolver (1 a {@value #MAX_LIMIT})
 */
public record TimelineQuery(LocalDate from, LocalDate until, Position after, Set<String> kinds, UUID portfolioId,
                            Set<UUID> titleIds, int limit) {

    public static final int MAX_LIMIT = 100;

    /**
     * Condição SQL "depois da posição" sobre um conjunto de itens com as colunas {@code occurred_on} (date),
     * {@code kind_rank} (int) e {@code item_id} (uuid) do alias {@code e}, com os parâmetros de {@link #params()}.
     */
    public static final String AFTER_SQL = """
            (e.occurred_on < cast(:afterOn as date)
              or (e.occurred_on = cast(:afterOn as date) and (e.kind_rank > :afterRank
                  or (e.kind_rank = :afterRank and e.item_id < cast(:afterId as uuid)))))""";

    /** Condição SQL do período e dos tipos sobre o mesmo alias {@code e} (colunas {@code occurred_on} e {@code kind}). */
    public static final String WINDOW_SQL = """
            e.occurred_on <= cast(:until as date) and e.occurred_on >= cast(:from as date)
              and e.kind in (:kinds)""";

    /** Ordem da linha do tempo (a mesma em todas as fontes e na junção). */
    public static final String ORDER_SQL = "e.occurred_on desc, e.kind_rank asc, e.item_id desc";

    public TimelineQuery {
        if (until == null) {
            throw new IllegalArgumentException("until obrigatório");
        }
        if (kinds == null || kinds.isEmpty()) {
            throw new IllegalArgumentException("kinds obrigatório");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit fora da faixa");
        }
        kinds = Set.copyOf(kinds);
        titleIds = titleIds == null ? null : Set.copyOf(titleIds);
    }

    /**
     * Parâmetros de {@link #AFTER_SQL} e {@link #WINDOW_SQL} (mais {@code limit}), nunca nulos: sem início, o dia mínimo
     * {@link #NO_FROM}; sem posição, uma posição depois do último dia (todos os itens do período passam).
     */
    public Map<String, Object> params() {
        Map<String, Object> p = new HashMap<>();
        p.put("from", from == null ? NO_FROM : from);
        p.put("until", until);
        p.put("kinds", kinds);
        p.put("afterOn", after == null ? until.plusDays(1) : after.occurredOn());
        p.put("afterRank", after == null ? 0 : after.kindRank());
        p.put("afterId", after == null ? MAX_ID : after.itemId());
        p.put("limit", limit);
        return p;
    }

    /** Dia usado como início quando o período não tem limite inferior. */
    public static final LocalDate NO_FROM = LocalDate.of(1900, 1, 1);
    private static final UUID MAX_ID = new UUID(-1L, -1L);

    /** Posição de um item na linha do tempo. */
    public record Position(LocalDate occurredOn, int kindRank, UUID itemId) {

        public Position {
            if (occurredOn == null || itemId == null) {
                throw new IllegalArgumentException("posição incompleta");
            }
        }
    }
}
