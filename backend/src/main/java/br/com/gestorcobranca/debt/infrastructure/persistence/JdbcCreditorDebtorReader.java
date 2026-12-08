package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.application.port.out.CreditorDebtorReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020) no debt: toda instrução filtra {@code creditor_id} e
 * {@code debtor_id} juntos; a RLS limita ao tenant corrente. Os fatos do título saem do estado gravado (não há histórico
 * de situação): recebido ({@code created_at}), suspensão em vigor ({@code suspended_at}; a pedida no portal fica de
 * fora, ela aparece pelo pedido), retomada a pedido do credor ({@code creditor_released_at}), quitado (a baixa pela carga
 * ou o último pagamento), cancelado ({@code cancelled_at}) e devolvido ({@code returned_at}), gravados só pela transição
 * (V0333, decisão 2021: {@code updated_at} andaria com qualquer gravação posterior). Até a migration de contract,
 * título devolvido ou cancelado por uma instância da versão anterior fica sem a data: vale o {@code updated_at}
 * ({@code coalesce}). O dia é o de negócio (America/Sao_Paulo).
 */
@Component
class JdbcCreditorDebtorReader implements CreditorDebtorReader {

    private static final String ZONE = "'America/Sao_Paulo'";

    private static final String PAGE = """
            select t.id from debt.debt_title t
             where t.creditor_id = :creditorId and t.debtor_id = :debtorId
               and (cast(:afterDue as date) is null
                    or (t.due_date, t.id) > (cast(:afterDue as date), cast(:afterId as uuid)))
             order by t.due_date, t.id
             limit :limit
            """;

    private static final String TOTALS = """
            select count(*) as total,
                   count(*) filter (where t.status = 'OPEN') as in_collection,
                   coalesce(sum(t.open_balance) filter (where t.status in ('OPEN', 'SUSPENDED')), 0) as open_balance,
                   coalesce(bool_and(t.status = 'RETURNED'), false) as all_returned,
                   (max(coalesce(t.returned_at, t.updated_at)) filter (where t.status = 'RETURNED')
                       at time zone %s)::date as last_return_on
              from debt.debt_title t
             where t.creditor_id = :creditorId and t.debtor_id = :debtorId
            """.formatted(ZONE);

    private static final String TIMELINE = """
            with t as (
                select id, created_at, updated_at, status, suspended_at, suspension_origin, creditor_released_at,
                       settled_by_import_at, last_payment_at, cancelled_at, returned_at
                  from debt.debt_title
                 where creditor_id = :creditorId and debtor_id = :debtorId
                   and (cast(:portfolioId as uuid) is null or portfolio_id = cast(:portfolioId as uuid))
            ), e as (
                select (created_at at time zone %1$s)::date as occurred_on, 110 as kind_rank, id as item_id,
                       'TITLE_RECEIVED' as kind, id as title_id from t
                union all
                select (suspended_at at time zone %1$s)::date, 120, id, 'TITLE_SUSPENDED', id from t
                 where status = 'SUSPENDED' and suspended_at is not null
                   and suspension_origin is distinct from 'CREDITOR_PORTAL'
                union all
                select (creditor_released_at at time zone %1$s)::date, 125, id, 'TITLE_RELEASED', id from t
                 where creditor_released_at is not null
                union all
                select (coalesce(settled_by_import_at, last_payment_at, updated_at) at time zone %1$s)::date, 130, id,
                       'TITLE_SETTLED', id from t where status = 'SETTLED'
                union all
                select (coalesce(cancelled_at, updated_at) at time zone %1$s)::date, 140, id, 'TITLE_CANCELLED', id from t
                 where status = 'CANCELLED'
                union all
                select (coalesce(returned_at, updated_at) at time zone %1$s)::date, 150, id, 'TITLE_RETURNED', id from t
                 where status = 'RETURNED'
            )
            select e.occurred_on, e.kind_rank, e.item_id, e.kind, e.title_id from e
             where %2$s and %3$s
             order by %4$s
             limit :limit
            """.formatted(ZONE, TimelineQuery.WINDOW_SQL, TimelineQuery.AFTER_SQL, TimelineQuery.ORDER_SQL);

    private static final String IN_PORTFOLIO = """
            select t.id from debt.debt_title t
             where t.creditor_id = :creditorId and t.debtor_id = :debtorId and t.portfolio_id = :portfolioId
             order by t.id
             limit :limit
            """;

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorDebtorReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> titlePage(UUID creditorId, UUID debtorId, LocalDate afterDue, UUID afterId, int limit) {
        return jdbc.query(PAGE, key(creditorId, debtorId).addValue("afterDue", afterDue, Types.DATE)
                        .addValue("afterId", afterId, Types.OTHER).addValue("limit", limit),
                (rs, i) -> rs.getObject(1, UUID.class));
    }

    @Override
    public Totals totals(UUID creditorId, UUID debtorId) {
        return jdbc.queryForObject(TOTALS, key(creditorId, debtorId), (rs, i) -> new Totals(rs.getInt("total"),
                rs.getInt("in_collection"), rs.getBigDecimal("open_balance"), rs.getBoolean("all_returned"),
                rs.getObject("last_return_on", LocalDate.class)));
    }

    @Override
    public List<TitleEventRow> timeline(UUID creditorId, UUID debtorId, TimelineQuery query) {
        MapSqlParameterSource params = key(creditorId, debtorId).addValues(query.params())
                .addValue("portfolioId", query.portfolioId(), Types.OTHER);
        return jdbc.query(TIMELINE, params, (rs, i) -> new TitleEventRow(rs.getObject(1, LocalDate.class),
                rs.getInt(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class)));
    }

    @Override
    public Set<UUID> titleIdsIn(UUID creditorId, UUID debtorId, UUID portfolioId, int limit) {
        return new LinkedHashSet<>(jdbc.query(IN_PORTFOLIO, key(creditorId, debtorId)
                .addValue("portfolioId", portfolioId).addValue("limit", limit), (rs, i) -> rs.getObject(1, UUID.class)));
    }

    private static MapSqlParameterSource key(UUID creditorId, UUID debtorId) {
        return new MapSqlParameterSource("creditorId", creditorId).addValue("debtorId", debtorId);
    }
}
