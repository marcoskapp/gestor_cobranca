package br.com.gestorcobranca.creditorrequest.infrastructure.persistence;

import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorDebtorRequestReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020) no creditorrequest: instruções do credor no título ou no caso do devedor
 * ({@code context_type in ('TITLE', 'CASE')}, que já exclui a mensagem da contestação, a carteira e o credor), sempre com
 * {@code creditor_id} e {@code debtor_id} na mesma instrução. "Situação do devedor" só de quem enviou (decisão 1938).
 * Sem o texto: só protocolo, tema, local, efeito, situação, título e quem abriu.
 */
@Component
class JdbcCreditorDebtorRequestReader implements CreditorDebtorRequestReader {

    private static final String ZONE = "'America/Sao_Paulo'";

    private static final String TIMELINE = """
            with e as (
                select (r.created_at at time zone %1$s)::date as occurred_on, 510 as kind_rank, r.id as item_id,
                       'REQUEST_OPENED' as kind, r.protocol, r.theme, r.context_type, r.effect, r.status, r.stage,
                       r.closed_reason, r.title_id, r.opened_by
                  from creditorrequest.request r
                 where r.creditor_id = :creditorId and r.debtor_id = :debtorId
                   and r.context_type in ('TITLE', 'CASE')
                   and (r.theme <> 'DEBTOR_SITUATION' or r.opened_by = :personId)
                   and (:allTitles or r.title_id in (:titleIds))
            )
            select e.occurred_on, e.kind_rank, e.item_id, e.kind, e.protocol, e.theme, e.context_type, e.effect,
                   e.status, e.stage, e.closed_reason, e.title_id, e.opened_by
              from e
             where %2$s and %3$s
             order by %4$s
             limit :limit
            """.formatted(ZONE, TimelineQuery.WINDOW_SQL, TimelineQuery.AFTER_SQL, TimelineQuery.ORDER_SQL);

    private static final UUID NONE = new UUID(0L, 0L);

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorDebtorRequestReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Row> timeline(UUID creditorId, UUID debtorId, UUID personId, TimelineQuery query) {
        boolean all = query.titleIds() == null;
        MapSqlParameterSource params = new MapSqlParameterSource("creditorId", creditorId).addValue("debtorId", debtorId)
                .addValue("personId", personId).addValues(query.params()).addValue("allTitles", all)
                .addValue("titleIds", all || query.titleIds().isEmpty() ? List.of(NONE) : query.titleIds());
        return jdbc.query(TIMELINE, params, (rs, i) -> new Row(rs.getObject(1, LocalDate.class), rs.getInt(2),
                rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
                rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getObject(12, UUID.class),
                rs.getObject(13, UUID.class)));
    }
}
