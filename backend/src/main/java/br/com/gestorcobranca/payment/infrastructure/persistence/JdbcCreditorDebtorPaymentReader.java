package br.com.gestorcobranca.payment.infrastructure.persistence;

import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries.PaymentEvent;
import br.com.gestorcobranca.payment.application.port.out.CreditorDebtorPaymentReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020) no payment: pagamentos do devedor no credor
 * ({@code ix_payment_debtor}: assessoria e devedor, com {@code creditor_id} filtrado na mesma instrução; o índice parcial
 * {@code ix_payment_external_auto_debtor} só cobre pagamentos externos sem revisão e não serve aqui). Recebido = confirmado,
 * conciliado ou estornado depois de confirmado (dia do pagamento); estorno no dia do estorno; o informe do portal no dia
 * em que foi informado, com a situação para o credor. O filtro de carteira vale pela alocação do pagamento. O título do
 * fato (link da tela) só quando todas as linhas das alocações do pagamento (fora a devolução) apontam para o mesmo título:
 * pagamento de acordo (linhas de parcela), sem alocação ou dividido entre títulos fica sem título.
 */
@Component
class JdbcCreditorDebtorPaymentReader implements CreditorDebtorPaymentReader {

    private static final String ZONE = "'America/Sao_Paulo'";

    private static final String TIMELINE = """
            with p as (
                select p0.id, p0.status, p0.amount, p0.paid_at, p0.confirmed_at, p0.reversed_at, p0.informed_at,
                       p0.informed_channel,
                       case when p0.external_origin in ('CREDITOR_DIRECT', 'CREDITOR_REPORT') then 'CREDITOR'
                            else 'AGENCY' end as received_by,
                       (select case when count(distinct l.title_id) = 1 and bool_and(l.title_id is not null)
                                    then (array_agg(l.title_id))[1] end
                          from payment.payment_allocation a
                          join payment.payment_allocation_line l on l.allocation_id = a.id
                         where a.tenant_id = p0.tenant_id and a.payment_id = p0.id and a.kind <> 'REFUND') as title_id
                  from payment.payment p0
                 where p0.creditor_id = :creditorId and p0.debtor_id = :debtorId
                   and (cast(:portfolioId as uuid) is null or exists (
                        select 1 from payment.payment_allocation a
                         where a.payment_id = p0.id and a.portfolio_id = cast(:portfolioId as uuid)))
            ), e as (
                select (p.paid_at at time zone %1$s)::date as occurred_on, 410 as kind_rank, p.id as item_id,
                       'PAYMENT_RECEIVED' as kind, p.amount, p.received_by, cast(null as varchar) as report_status,
                       p.title_id
                  from p where p.confirmed_at is not null and p.status in ('CONFIRMED', 'RECONCILED', 'REVERSED')
                union all
                select (p.reversed_at at time zone %1$s)::date, 420, p.id, 'PAYMENT_REVERSED', p.amount, p.received_by,
                       cast(null as varchar), p.title_id
                  from p where p.status = 'REVERSED' and p.reversed_at is not null
                union all
                select (p.informed_at at time zone %1$s)::date, 430, p.id, 'PAYMENT_REPORTED', p.amount,
                       'CREDITOR', case p.status when 'INFORMED' then 'IN_REVIEW' when 'REJECTED' then 'REJECTED'
                                                 when 'REVERSED' then 'REVERSED' else 'CONFIRMED' end,
                       p.title_id
                  from p where p.informed_channel = 'CREDITOR_PORTAL' and p.informed_at is not null
            )
            select e.occurred_on, e.kind_rank, e.item_id, e.kind, e.amount, e.received_by, e.report_status, e.title_id
              from e
             where %2$s and %3$s
             order by %4$s
             limit :limit
            """.formatted(ZONE, TimelineQuery.WINDOW_SQL, TimelineQuery.AFTER_SQL, TimelineQuery.ORDER_SQL);

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorDebtorPaymentReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PaymentEvent> timeline(UUID creditorId, UUID debtorId, TimelineQuery query) {
        MapSqlParameterSource params = new MapSqlParameterSource("creditorId", creditorId).addValue("debtorId", debtorId)
                .addValues(query.params()).addValue("portfolioId", query.portfolioId(), Types.OTHER);
        return jdbc.query(TIMELINE, params, (rs, i) -> new PaymentEvent(rs.getObject(1, LocalDate.class), rs.getInt(2),
                rs.getObject(3, UUID.class), rs.getString(4), rs.getBigDecimal(5), rs.getString(6), rs.getString(7),
                rs.getObject(8, UUID.class)));
    }
}
