package br.com.gestorcobranca.legal.infrastructure.persistence;

import br.com.gestorcobranca.legal.application.port.in.creditor.CreditorLegalQueries.LegalEvent;
import br.com.gestorcobranca.legal.application.port.out.CreditorLegalReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020) no legal: casos jurídicos do devedor no credor
 * ({@code ix_legal_matter_debtor}, sempre com {@code creditor_id} na mesma instrução) e as fases pela linha do tempo das
 * fases ({@code matter_stage_history}): a primeira entrada em medida extrajudicial, a primeira em ação ajuizada e a
 * primeira em fase final (encerrado, inviável ou devolvido ao credor), mais o encaminhamento ({@code referred_at}).
 */
@Component
class JdbcCreditorLegalReader implements CreditorLegalReader {

    private static final String ZONE = "'America/Sao_Paulo'";

    private static final String TIMELINE = """
            with m as (
                select m0.id, m0.referred_at,
                       (select mt.title_id from legal.legal_matter_title mt where mt.matter_id = m0.id
                         order by mt.title_id limit 1) as title_id
                  from legal.legal_matter m0
                 where m0.creditor_id = :creditorId and m0.debtor_id = :debtorId
                   and (cast(:portfolioId as uuid) is null or m0.portfolio_id = cast(:portfolioId as uuid))
            ), h as (
                select h0.matter_id,
                       min(h0.occurred_at) filter (where h0.to_stage = 'EXTRAJUDICIAL') as extrajudicial_at,
                       min(h0.occurred_at) filter (where h0.to_stage = 'FILED') as filed_at,
                       min(h0.occurred_at) filter (where h0.to_stage in ('CLOSED', 'NOT_VIABLE', 'RETURNED_TO_CREDITOR'))
                           as closed_at
                  from legal.matter_stage_history h0 join m on m.id = h0.matter_id
                 group by h0.matter_id
            ), e as (
                select (m.referred_at at time zone %1$s)::date as occurred_on, 610 as kind_rank, m.id as item_id,
                       'LEGAL_REFERRED' as kind, m.title_id from m
                union all
                select (h.extrajudicial_at at time zone %1$s)::date, 620, m.id, 'LEGAL_EXTRAJUDICIAL', m.title_id
                  from m join h on h.matter_id = m.id where h.extrajudicial_at is not null
                union all
                select (h.filed_at at time zone %1$s)::date, 630, m.id, 'LEGAL_FILED', m.title_id
                  from m join h on h.matter_id = m.id where h.filed_at is not null
                union all
                select (h.closed_at at time zone %1$s)::date, 640, m.id, 'LEGAL_CLOSED', m.title_id
                  from m join h on h.matter_id = m.id where h.closed_at is not null
            )
            select e.occurred_on, e.kind_rank, e.item_id, e.kind, e.title_id from e
             where %2$s and %3$s
             order by %4$s
             limit :limit
            """.formatted(ZONE, TimelineQuery.WINDOW_SQL, TimelineQuery.AFTER_SQL, TimelineQuery.ORDER_SQL);

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorLegalReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<LegalEvent> timeline(UUID creditorId, UUID debtorId, TimelineQuery query) {
        MapSqlParameterSource params = new MapSqlParameterSource("creditorId", creditorId).addValue("debtorId", debtorId)
                .addValues(query.params()).addValue("portfolioId", query.portfolioId(), Types.OTHER);
        return jdbc.query(TIMELINE, params, (rs, i) -> new LegalEvent(rs.getObject(1, LocalDate.class), rs.getInt(2),
                rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class)));
    }
}
