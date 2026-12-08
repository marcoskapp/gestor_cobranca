package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.collection.application.port.out.CreditorDebtorCaseReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020) no collection: contatos efetivos ({@code ix_interaction_debtor}) e
 * contestações ({@code ix_dispute_debtor}) do devedor, sempre com {@code creditor_id} = credor do ator na mesma
 * instrução; a RLS limita ao tenant corrente. O atendimento vira um item por dia de negócio, com id derivado do dia
 * ({@code md5}) — nunca o da interação. Da contestação sai só o dia, a situação e se a assessoria pediu a posição do
 * credor.
 */
@Component
class JdbcCreditorDebtorCaseReader implements CreditorDebtorCaseReader {

    private static final String ZONE = "'America/Sao_Paulo'";

    /** O mesmo critério do "atendido" da linha do tempo (contato efetivo do credor), com o corte da devolução. */
    private static final String LAST_ATTENDED = """
            select max((i.started_at at time zone %1$s)::date)
              from collection.interaction i
             where i.creditor_id = :creditorId and i.debtor_id = :debtorId and i.effective_contact
               and (cast(:until as date) is null or (i.started_at at time zone %1$s)::date <= cast(:until as date))
            """.formatted(ZONE);

    private static final String TIMELINE = """
            with attended as (
                select distinct (i.started_at at time zone %1$s)::date as day
                  from collection.interaction i
                 where i.creditor_id = :creditorId and i.debtor_id = :debtorId and i.effective_contact
                   and (cast(:portfolioId as uuid) is null or i.portfolio_id = cast(:portfolioId as uuid))
                   and 'ATTENDED' in (:kinds)
            ), disputes as (
                select d.id, d.opened_at, d.resolved_at,
                       exists (select 1 from collection.dispute_creditor_request r where r.dispute_id = d.id)
                           as with_request,
                       (select dt.title_id from collection.dispute_title dt where dt.dispute_id = d.id
                         order by dt.title_id limit 1) as title_id
                  from collection.dispute d
                 where d.creditor_id = :creditorId and d.debtor_id = :debtorId
                   and (cast(:portfolioId as uuid) is null or d.portfolio_id = cast(:portfolioId as uuid))
            ), e as (
                select a.day as occurred_on, 210 as kind_rank, md5('attended:' || a.day::text)::uuid as item_id,
                       'ATTENDED' as kind, cast(null as uuid) as dispute_id, cast(null as uuid) as title_id,
                       false as with_request
                  from attended a
                union all
                select (d.opened_at at time zone %1$s)::date, 220, d.id, 'DISPUTE_OPENED', d.id, d.title_id,
                       d.with_request
                  from disputes d
                union all
                select (d.resolved_at at time zone %1$s)::date, 230, d.id, 'DISPUTE_CLOSED', d.id, d.title_id,
                       d.with_request
                  from disputes d where d.resolved_at is not null
            )
            select e.occurred_on, e.kind_rank, e.item_id, e.kind, e.dispute_id, e.title_id, e.with_request from e
             where %2$s and %3$s
             order by %4$s
             limit :limit
            """.formatted(ZONE, TimelineQuery.WINDOW_SQL, TimelineQuery.AFTER_SQL, TimelineQuery.ORDER_SQL);

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorDebtorCaseReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LocalDate> lastAttendedOn(UUID creditorId, UUID debtorId, LocalDate until) {
        return Optional.ofNullable(jdbc.queryForObject(LAST_ATTENDED, key(creditorId, debtorId)
                        .addValue("until", until, Types.DATE),
                (rs, i) -> rs.getObject(1, LocalDate.class)));
    }

    @Override
    public List<EventRow> timeline(UUID creditorId, UUID debtorId, TimelineQuery query) {
        MapSqlParameterSource params = key(creditorId, debtorId).addValues(query.params())
                .addValue("portfolioId", query.portfolioId(), Types.OTHER);
        return jdbc.query(TIMELINE, params, (rs, i) -> new EventRow(rs.getObject(1, LocalDate.class), rs.getInt(2),
                rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class),
                rs.getObject(6, UUID.class), rs.getBoolean(7)));
    }

    private static MapSqlParameterSource key(UUID creditorId, UUID debtorId) {
        return new MapSqlParameterSource("creditorId", creditorId).addValue("debtorId", debtorId);
    }
}
