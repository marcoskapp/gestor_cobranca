package br.com.gestorcobranca.negotiation.infrastructure.persistence;

import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries.ActiveAgreement;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries.AgreementEvent;
import br.com.gestorcobranca.negotiation.application.port.out.CreditorDebtorAgreementReader;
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
 * Ficha "Devedor" do portal do credor (ADR 0020) no negotiation: acordos do devedor no credor ({@code ix_agreement_debtor},
 * sempre com {@code creditor_id} na mesma instrução) e as parcelas pagas. O dia é o de negócio (America/Sao_Paulo).
 */
@Component
class JdbcCreditorDebtorAgreementReader implements CreditorDebtorAgreementReader {

    private static final String ZONE = "'America/Sao_Paulo'";

    /**
     * Sem corte: o acordo em vigor hoje. Com corte ({@code :until}): o que estava em vigor no dia do corte — formalizado
     * até ele e ainda em vigor ou encerrado só depois — com as parcelas pagas até o corte.
     */
    private static final String ACTIVE = """
            select a.installment_count,
                   (select count(*) from negotiation.agreement_installment i
                     where i.agreement_id = a.id and i.status = 'PAID'
                       and (cast(:until as date) is null
                            or (i.paid_at at time zone %1$s)::date <= cast(:until as date))) as paid,
                   (select at.title_id from negotiation.agreement_title at where at.agreement_id = a.id
                     order by at.title_id limit 1) as title_id
              from negotiation.agreement a
             where a.creditor_id = :creditorId and a.debtor_id = :debtorId
               and ((cast(:until as date) is null and a.status in ('FORMALIZED', 'IN_PAYMENT'))
                    or (cast(:until as date) is not null and a.formalized_at is not null
                        and (a.formalized_at at time zone %1$s)::date <= cast(:until as date)
                        and (a.status in ('FORMALIZED', 'IN_PAYMENT')
                             or (a.status = 'SETTLED' and (a.settled_at at time zone %1$s)::date > cast(:until as date))
                             or (a.status in ('BROKEN', 'CANCELLED', 'RENEGOTIATED')
                                 and (a.ended_at at time zone %1$s)::date > cast(:until as date)))))
             order by a.formalized_at desc, a.id desc
             limit 1
            """.formatted(ZONE);

    private static final String TIMELINE = """
            with a as (
                select a0.id, a0.status, a0.formalized_at, a0.settled_at, a0.ended_at, a0.total_amount,
                       a0.installment_count,
                       (select at.title_id from negotiation.agreement_title at where at.agreement_id = a0.id
                         order by at.title_id limit 1) as title_id
                  from negotiation.agreement a0
                 where a0.creditor_id = :creditorId and a0.debtor_id = :debtorId
                   and (cast(:portfolioId as uuid) is null or a0.portfolio_id = cast(:portfolioId as uuid))
            ), e as (
                select (a.formalized_at at time zone %1$s)::date as occurred_on, 310 as kind_rank, a.id as item_id,
                       'AGREEMENT_FORMALIZED' as kind, a.title_id, a.total_amount as total,
                       cast(null as integer) as number, a.installment_count
                  from a
                union all
                select (i.paid_at at time zone %1$s)::date, 320, i.id, 'INSTALLMENT_PAID', a.title_id,
                       cast(null as numeric), i.number, a.installment_count
                  from negotiation.agreement_installment i join a on a.id = i.agreement_id
                 where i.status = 'PAID' and i.paid_at is not null and 'INSTALLMENT_PAID' in (:kinds)
                union all
                select (a.settled_at at time zone %1$s)::date, 330, a.id, 'AGREEMENT_SETTLED', a.title_id,
                       cast(null as numeric), cast(null as integer), a.installment_count
                  from a where a.status = 'SETTLED' and a.settled_at is not null
                union all
                select (a.ended_at at time zone %1$s)::date,
                       case a.status when 'BROKEN' then 340 when 'CANCELLED' then 350 else 360 end, a.id,
                       'AGREEMENT_' || a.status, a.title_id, cast(null as numeric), cast(null as integer),
                       a.installment_count
                  from a where a.status in ('BROKEN', 'CANCELLED', 'RENEGOTIATED') and a.ended_at is not null
            )
            select e.occurred_on, e.kind_rank, e.item_id, e.kind, e.title_id, e.total, e.number, e.installment_count
              from e
             where %2$s and %3$s
             order by %4$s
             limit :limit
            """.formatted(ZONE, TimelineQuery.WINDOW_SQL, TimelineQuery.AFTER_SQL, TimelineQuery.ORDER_SQL);

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorDebtorAgreementReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ActiveAgreement> activeOf(UUID creditorId, UUID debtorId, LocalDate until) {
        return jdbc.query(ACTIVE, key(creditorId, debtorId).addValue("until", until, Types.DATE), (rs, i) -> new ActiveAgreement(rs.getInt(1),
                rs.getInt(2), rs.getObject(3, UUID.class))).stream().findFirst();
    }

    @Override
    public List<AgreementEvent> timeline(UUID creditorId, UUID debtorId, TimelineQuery query) {
        MapSqlParameterSource params = key(creditorId, debtorId).addValues(query.params())
                .addValue("portfolioId", query.portfolioId(), Types.OTHER);
        return jdbc.query(TIMELINE, params, (rs, i) -> new AgreementEvent(rs.getObject(1, LocalDate.class),
                rs.getInt(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class),
                rs.getBigDecimal(6), (Integer) rs.getObject(7), rs.getInt(8)));
    }

    private static MapSqlParameterSource key(UUID creditorId, UUID debtorId) {
        return new MapSqlParameterSource("creditorId", creditorId).addValue("debtorId", debtorId);
    }
}
