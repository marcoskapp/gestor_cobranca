package br.com.gestorcobranca.creditorrequest.infrastructure.persistence;

import br.com.gestorcobranca.creditorrequest.application.port.out.InstructionQueries;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRows;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * {@link InstructionQueries} em SQL (RLS no tenant da sessão; índices da {@code V2801}). Escopo de credores, pares
 * visíveis e casos do responsável entram como arrays (um parâmetro só, plano estável), nunca filtrados em memória.
 */
@Component
class JdbcInstructionQueries implements InstructionQueries {

    private static final String KEY = "(r.routed_theme || ':' || r.context_type)";
    private static final String COLUMNS = """
            r.id, r.protocol, r.creditor_id, r.theme, r.routed_theme, r.context_type, r.context_id, r.effect, r.status,
            r.stage, r.closed_reason, r.assignee_user_id, r.opened_by, r.title_id, r.case_id, r.created_at,
            r.agency_due_on, r.awaiting_creditor_since, r.creditor_due_on, r.acknowledged_at, r.closed_at,
            r.last_message_at
            """;

    private final NamedParameterJdbcTemplate jdbc;

    JdbcInstructionQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ImmediateUsage immediateUsage(UUID creditorId, UUID personId, Instant dayStart) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("creditor", creditorId)
                .addValue("person", personId).addValue("since", Timestamp.from(dayStart));
        // ix_request_immediate_person e ix_request_immediate_creditor
        return jdbc.queryForObject("""
                select
                  (select count(*) from creditorrequest.request r
                    where r.effect = 'IMMEDIATE' and r.opened_by = :person and r.created_at >= :since) as person,
                  (select count(*) from creditorrequest.request r
                    where r.effect = 'IMMEDIATE' and r.creditor_id = :creditor and r.theme = 'SUSPEND'
                      and r.created_at >= :since) as creditor
                """, p, (rs, i) -> new ImmediateUsage(rs.getLong("person"), rs.getLong("creditor")));
    }

    @Override
    public boolean protocolExists(String protocol) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from creditorrequest.request where protocol = :protocol)
                """, new MapSqlParameterSource("protocol", protocol), Boolean.class));
    }

    @Override
    public PendingWorkCount pending(Visible visible, Set<UUID> creditorScope, boolean toAcknowledge, LocalDate today) {
        if (visible.isEmpty() || (creditorScope != null && creditorScope.isEmpty())) {
            return PendingWorkCount.NONE;
        }
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("today", Date.valueOf(today));
        StringBuilder sql = new StringBuilder(toAcknowledge ? """
                select count(*) as total, 0 as overdue, 0 as due_today, min(r.created_at) as oldest_at,
                       cast(null as date) as next_due,
                       case when count(*) = 1 then (array_agg(r.id))[1] end as single_id
                  from creditorrequest.request r
                 where r.effect = 'IMMEDIATE' and r.acknowledged_at is null
                """ : """
                select count(*) as total,
                       count(*) filter (where r.agency_due_on < :today) as overdue,
                       count(*) filter (where r.agency_due_on = :today) as due_today,
                       min(r.created_at) as oldest_at,
                       min(r.agency_due_on) filter (where r.agency_due_on >= :today) as next_due,
                       case when count(*) = 1 then (array_agg(r.id))[1] end as single_id
                  from creditorrequest.request r
                 where r.status = 'OPEN' and r.routed_theme is not null and r.awaiting_creditor_since is null
                """);
        visibility(sql, p, visible);
        scope(sql, p, creditorScope);
        return jdbc.queryForObject(sql.toString(), p, PendingWorkRows.COUNT);
    }

    @Override
    public Page search(Visible visible, Set<UUID> creditorScope, Filter filter, LocalDate today, int offset,
                       int limit) {
        if (visible.isEmpty() || (creditorScope != null && creditorScope.isEmpty())) {
            return new Page(List.of(), 0);
        }
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("offset", offset).addValue("limit", limit)
                .addValue("today", Date.valueOf(today));
        StringBuilder where = new StringBuilder(" where r.routed_theme is not null");
        visibility(where, p, visible);
        scope(where, p, creditorScope);
        if (filter.theme() != null) {
            where.append(" and r.routed_theme = :theme");
            p.addValue("theme", filter.theme());
        }
        if (filter.location() != null) {
            where.append(" and r.context_type = :location");
            p.addValue("location", filter.location());
        }
        if (filter.creditorId() != null) {
            where.append(" and r.creditor_id = :creditorId");
            p.addValue("creditorId", filter.creditorId());
        }
        if (filter.assignee() != null) {
            where.append(" and r.assignee_user_id = :assignee");
            p.addValue("assignee", filter.assignee());
        }
        if (filter.overdue()) {
            where.append(" and r.status = 'OPEN' and r.agency_due_on < :today");
        }
        if (filter.situation() != null) {
            where.append(switch (filter.situation()) {
                case "OPEN" -> " and r.status = 'OPEN'";
                case "RECEIVED" -> " and r.status = 'OPEN' and r.stage = 'RECEIVED'";
                case "IN_ANALYSIS" -> " and r.status = 'OPEN' and r.stage = 'IN_ANALYSIS'";
                case "AWAITING_CREDITOR" -> " and r.status = 'OPEN' and r.awaiting_creditor_since is not null";
                case "TO_ACKNOWLEDGE" -> " and r.effect = 'IMMEDIATE' and r.acknowledged_at is null";
                case "DONE" -> " and r.status = 'CLOSED' and r.closed_reason in ('COMPLETED', 'ACKNOWLEDGED', 'IMMEDIATE_APPLIED')";
                case "DECLINED" -> " and r.status = 'CLOSED' and r.closed_reason = 'DECLINED'";
                case "CLOSED" -> " and r.status = 'CLOSED' and r.closed_reason in ('CONTEXT_CLOSED', 'ANONYMIZED')";
                default -> throw new IllegalArgumentException("situação: " + filter.situation());
            });
        }
        Long total = jdbc.queryForObject("select count(*) from creditorrequest.request r" + where, p, Long.class);
        // abertos e pendentes de "Ciente" primeiro, pelo prazo; depois os mais recentes
        List<Row> rows = jdbc.query("select " + COLUMNS + " from creditorrequest.request r" + where + """
                 order by (r.status = 'OPEN' or (r.effect = 'IMMEDIATE' and r.acknowledged_at is null)) desc,
                          r.agency_due_on nulls last, r.created_at desc, r.id
                 offset :offset limit :limit
                """, p, ROW);
        return new Page(rows, total == null ? 0 : total);
    }

    @Override
    public Page ofCreditor(UUID creditorId, UUID personId, String tab, boolean mine, int offset, int limit) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("creditor", creditorId)
                .addValue("person", personId).addValue("offset", offset).addValue("limit", limit);
        // a situação do devedor (dado sensível, LGPD art. 11) só para quem a enviou
        StringBuilder where = new StringBuilder("""
                 where r.creditor_id = :creditor and r.context_type <> 'DISPUTE'
                   and (r.theme <> 'DEBTOR_SITUATION' or r.opened_by = :person)
                """);
        if (mine) {
            where.append(" and r.opened_by = :person");
        }
        where.append(tab(tab));
        Long total = jdbc.queryForObject("select count(*) from creditorrequest.request r" + where, p, Long.class);
        List<Row> rows = jdbc.query("select " + COLUMNS + " from creditorrequest.request r" + where + """
                 order by r.last_message_at desc, r.id offset :offset limit :limit
                """, p, ROW);
        return new Page(rows, total == null ? 0 : total);
    }

    @Override
    public long awaitingCreditor(UUID creditorId, UUID personId) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("creditor", creditorId)
                .addValue("person", personId);
        Long total = jdbc.queryForObject("""
                select count(*) from creditorrequest.request r
                 where r.creditor_id = :creditor and r.context_type <> 'DISPUTE'
                   and (r.theme <> 'DEBTOR_SITUATION' or r.opened_by = :person)
                """ + tab("AWAITING_YOU"), p, Long.class);
        return total == null ? 0 : total;
    }

    private static String tab(String tab) {
        return switch (tab) {
            case "AWAITING_YOU" -> " and r.status = 'OPEN' and r.awaiting_creditor_since is not null";
            case "IN_PROGRESS" -> " and r.status = 'OPEN'";
            case "DONE" -> " and r.status = 'CLOSED'";
            default -> throw new IllegalArgumentException("aba: " + tab);
        };
    }

    @Override
    public List<Row> openSimilar(UUID creditorId, String theme, String contextType, UUID contextId, UUID personId) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("creditor", creditorId).addValue("theme", theme)
                .addValue("type", contextType).addValue("context", contextId).addValue("person", personId);
        return jdbc.query("select " + COLUMNS + """
                  from creditorrequest.request r
                 where r.creditor_id = :creditor and r.status = 'OPEN' and r.theme = :theme and r.context_type = :type
                   and r.context_id is not distinct from cast(:context as uuid)
                   and (r.theme <> 'DEBTOR_SITUATION' or r.opened_by = :person)
                 order by r.created_at desc limit 1
                """, p, ROW);
    }

    private static void visibility(StringBuilder sql, MapSqlParameterSource p, Visible visible) {
        p.addValue("readable", textArray(visible.readable()))
                .addValue("assigneeKeys", textArray(visible.assigneeKeys()))
                .addValue("assigneeCases", uuidArray(visible.assigneeCases()));
        sql.append(" and (").append(KEY).append(" = any(cast(:readable as text[])) or (").append(KEY)
                .append(" = any(cast(:assigneeKeys as text[])) and r.case_id = any(cast(:assigneeCases as uuid[]))))");
    }

    private static void scope(StringBuilder sql, MapSqlParameterSource p, Set<UUID> creditorScope) {
        if (creditorScope != null) {
            sql.append(" and r.creditor_id = any(cast(:scope as uuid[]))");
            p.addValue("scope", uuidArray(creditorScope));
        }
    }

    private static String textArray(Collection<String> values) {
        // pares TEMA:LOCAL só com letras, sublinhado e dois-pontos (vêm do RequestRouting, nunca do usuário)
        return values.stream().collect(Collectors.joining(",", "{", "}"));
    }

    private static String uuidArray(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }

    private static final RowMapper<Row> ROW = JdbcInstructionQueries::row;

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getString("protocol"), rs.getObject("creditor_id", UUID.class),
                rs.getString("theme"), rs.getString("routed_theme"), rs.getString("context_type"),
                rs.getObject("context_id", UUID.class), rs.getString("effect"), rs.getString("status"),
                rs.getString("stage"), rs.getString("closed_reason"), rs.getObject("assignee_user_id", UUID.class),
                rs.getObject("opened_by", UUID.class), rs.getObject("title_id", UUID.class),
                rs.getObject("case_id", UUID.class), instant(rs.getTimestamp("created_at")),
                date(rs.getDate("agency_due_on")), instant(rs.getTimestamp("awaiting_creditor_since")),
                date(rs.getDate("creditor_due_on")), instant(rs.getTimestamp("acknowledged_at")),
                instant(rs.getTimestamp("closed_at")), instant(rs.getTimestamp("last_message_at")));
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static LocalDate date(Date d) {
        return d == null ? null : d.toLocalDate();
    }
}
