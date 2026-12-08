package br.com.gestorcobranca.settlement.infrastructure.persistence;

import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Movimentos × título para a ficha do demonstrativo e o arquivo de baixas do portal do credor (ADR 0013). Lista branca
 * de colunas: nada de {@code title_reference}, {@code detail}, devedor ou texto livre do recebimento (RS-130/RS-131).
 * O arquivo lê por {@code ix_receipt_availability_period (tenant_id, creditor_id, available_on, receipt_id)} em lotes
 * pela chave; a ficha, pelas linhas dos recebimentos do demonstrativo ({@code ix_receipt_statement}).
 */
@Component
class JdbcReconciliationMovements implements ReconciliationMovements {

    private static final String VISIBLE = "('SENT', 'ACKNOWLEDGED', 'CONTESTED')";

    private static final String SELECT = """
            select l.id as line_id, l.receipt_id, l.kind, l.reverses_line_id, a.available_on, r.paid_on, l.occurred_on,
                   l.title_id, l.installment_numbers, l.principal, l.interest, l.fine, l.fees, l.honorarium, l.total,
                   l.components_known, r.method, r.received_by, l.agreement_id, af.agreement_amount,
                   af.installment_count, l.title_status_after, l.agreement_status_after,
                   case when s.status in %1$s then s.id end as statement_id,
                   case when s.status in %1$s then s.sequence_number end as statement_sequence,
                   case when os.status in %1$s then os.id end as reversed_statement_id,
                   case when os.status in %1$s then os.sequence_number end as reversed_statement_sequence,
                   ce.agency_honorarium, ce.creditor_honorarium, ce.commission_amount, ce.fixed_fee, ce.transfer_effect,
                   ce.rate, ce.rule_code
              from settlement.receipt_line l
              join settlement.receipt r on r.id = l.receipt_id
              left join settlement.receipt_availability a on a.receipt_id = r.id
              left join settlement.agreement_fact af on af.agreement_id = l.agreement_id
              left join settlement.statement s on s.id = r.statement_id
              left join settlement.receipt_line ol on ol.id = l.reverses_line_id
              left join settlement.receipt orr on orr.id = ol.receipt_id
              left join settlement.statement os on os.id = orr.statement_id
              left join settlement.commission_entry ce on ce.receipt_id = r.id
            """.formatted(VISIBLE);

    private final NamedParameterJdbcTemplate jdbc;

    JdbcReconciliationMovements(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long countAvailable(UUID creditorId, LocalDate from, LocalDate to, long limit) {
        Long count = jdbc.queryForObject("""
                select count(*) from (
                    select 1
                      from settlement.receipt_availability a
                      join settlement.receipt_line l on l.receipt_id = a.receipt_id
                     where a.creditor_id = :creditorId and a.available_on between :from and :to
                     limit :limit) x
                """, new MapSqlParameterSource("creditorId", creditorId).addValue("from", from).addValue("to", to)
                .addValue("limit", limit), Long.class);
        return count == null ? 0 : count;
    }

    @Override
    public List<MovementRow> availableBatch(UUID creditorId, LocalDate from, LocalDate to, Cursor after, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource("creditorId", creditorId).addValue("from", from)
                .addValue("to", to).addValue("size", size);
        String keyset = "";
        if (after != null) {
            keyset = " and (a.available_on, a.receipt_id, l.id) > (:afterDate, :afterReceipt, :afterLine)";
            params.addValue("afterDate", after.availableOn()).addValue("afterReceipt", after.receiptId())
                    .addValue("afterLine", after.lineId());
        }
        return jdbc.query(SELECT + """
                 where a.creditor_id = :creditorId and a.available_on between :from and :to and r.creditor_id = :creditorId
                """ + keyset + """
                 order by a.available_on, a.receipt_id, l.id
                 limit :size
                """, params, ROW);
    }

    @Override
    public long countInStatement(UUID statementId, String kind) {
        Long count = jdbc.queryForObject("""
                select count(*)
                  from settlement.receipt r
                  join settlement.receipt_line l on l.receipt_id = r.id
                 where r.statement_id = :statementId and (cast(:kind as varchar) is null or l.kind = :kind)
                """, new MapSqlParameterSource("statementId", statementId).addValue("kind", kind), Long.class);
        return count == null ? 0 : count;
    }

    @Override
    public List<MovementRow> inStatement(UUID statementId, String kind, long offset, int limit) {
        return jdbc.query(SELECT + """
                 where r.statement_id = :statementId and (cast(:kind as varchar) is null or l.kind = :kind)
                 order by l.occurred_on, r.paid_on, l.receipt_id, l.id
                 offset :offset limit :limit
                """, new MapSqlParameterSource("statementId", statementId).addValue("kind", kind)
                .addValue("offset", offset).addValue("limit", limit), ROW);
    }

    @Override
    public List<MovementRow> ofTitle(UUID creditorId, UUID titleId, int limit) {
        return jdbc.query(SELECT + """
                 where l.title_id = :titleId and l.creditor_id = :creditorId and r.creditor_id = :creditorId
                   and l.kind in ('PAYMENT', 'REVERSAL', 'DISCOUNT', 'DISCOUNT_REVERSAL')
                 order by l.occurred_on desc, r.paid_on desc, l.receipt_id, l.id
                 limit :limit
                """, new MapSqlParameterSource("titleId", titleId).addValue("creditorId", creditorId)
                .addValue("limit", limit), ROW);
    }

    @Override
    public java.util.Optional<Long> positionInStatement(UUID statementId, String kind, UUID lineId) {
        List<Long> found = jdbc.query("""
                select x.rn from (
                    select l.id, row_number() over (order by l.occurred_on, r.paid_on, l.receipt_id, l.id) - 1 as rn
                      from settlement.receipt r
                      join settlement.receipt_line l on l.receipt_id = r.id
                     where r.statement_id = :statementId and (cast(:kind as varchar) is null or l.kind = :kind)) x
                 where x.id = :lineId
                """, new MapSqlParameterSource("statementId", statementId).addValue("kind", kind)
                .addValue("lineId", lineId), (rs, i) -> rs.getLong("rn"));
        return found.stream().findFirst();
    }

    @Override
    public java.util.Map<String, java.math.BigDecimal> totalsInStatement(UUID statementId) {
        java.util.Map<String, java.math.BigDecimal> totals = new java.util.HashMap<>();
        jdbc.query("""
                select l.kind, sum(l.total) as total
                  from settlement.receipt r
                  join settlement.receipt_line l on l.receipt_id = r.id
                 where r.statement_id = :statementId
                 group by l.kind
                """, new MapSqlParameterSource("statementId", statementId),
                rs -> { totals.put(rs.getString("kind"), rs.getBigDecimal("total")); });
        return totals;
    }

    @Override
    public List<LineWeight> weights(Collection<UUID> receiptIds) {
        if (receiptIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select l.receipt_id, l.id, l.kind, l.total, l.honorarium, l.components_known
                  from settlement.receipt_line l
                 where l.receipt_id in (:ids) and l.kind in ('PAYMENT', 'REVERSAL')
                 order by l.receipt_id, l.id
                """, new MapSqlParameterSource("ids", receiptIds), (rs, i) -> new LineWeight(
                rs.getObject("receipt_id", UUID.class), rs.getObject("id", UUID.class), rs.getString("kind"),
                rs.getBigDecimal("total"), rs.getBigDecimal("honorarium"), rs.getBoolean("components_known")));
    }

    private static final RowMapper<MovementRow> ROW = (rs, i) -> new MovementRow(
            rs.getObject("line_id", UUID.class), rs.getObject("receipt_id", UUID.class), rs.getString("kind"),
            rs.getObject("reverses_line_id", UUID.class), date(rs, "available_on"), date(rs, "paid_on"),
            date(rs, "occurred_on"), rs.getObject("title_id", UUID.class), ints(rs.getArray("installment_numbers")),
            rs.getBigDecimal("principal"), rs.getBigDecimal("interest"), rs.getBigDecimal("fine"),
            rs.getBigDecimal("fees"), rs.getBigDecimal("honorarium"), rs.getBigDecimal("total"),
            rs.getBoolean("components_known"), rs.getString("method"), rs.getString("received_by"),
            rs.getObject("agreement_id", UUID.class), rs.getBigDecimal("agreement_amount"),
            (Integer) rs.getObject("installment_count"), rs.getString("title_status_after"),
            rs.getString("agreement_status_after"), rs.getObject("statement_id", UUID.class),
            (Integer) rs.getObject("statement_sequence"), rs.getObject("reversed_statement_id", UUID.class),
            (Integer) rs.getObject("reversed_statement_sequence"), rs.getBigDecimal("agency_honorarium"),
            rs.getBigDecimal("creditor_honorarium"), rs.getBigDecimal("commission_amount"),
            rs.getBigDecimal("fixed_fee"), rs.getBigDecimal("transfer_effect"), rs.getBigDecimal("rate"),
            rs.getString("rule_code"));

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        Date d = rs.getDate(column);
        return d == null ? null : d.toLocalDate();
    }

    private static List<Integer> ints(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object values = array.getArray();
        if (values instanceof Integer[] boxed) {
            return new ArrayList<>(Arrays.asList(boxed));
        }
        return List.of();
    }
}
