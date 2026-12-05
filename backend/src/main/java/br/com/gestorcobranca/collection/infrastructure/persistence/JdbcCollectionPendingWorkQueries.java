package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.collection.application.port.out.CollectionPendingWorkQueries;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRows;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Índices: {@code ix_task_agenda (tenant_id, assignee_user_id, due_at)} (PENDING/MISSED) e
 * {@code ix_dispute_open (tenant_id, creditor_id, response_due_date)} (OPEN/UNDER_REVIEW),
 * {@code ix_dispute_assignee}, {@code ix_dispute_unassigned}, {@code ix_dispute_notice_pending} e
 * {@code ix_dispute_adjustment_pending} (V0604).
 */
@Component
class JdbcCollectionPendingWorkQueries implements CollectionPendingWorkQueries {

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCollectionPendingWorkQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PendingWorkCount tasksDue(Set<UUID> creditorScope, UUID userId, Instant now, Instant startOfTomorrow,
                                     Instant missedSince) {
        if (creditorScope != null && creditorScope.isEmpty()) {
            return PendingWorkCount.NONE;
        }
        MapSqlParameterSource params = TaskDueSql.params(now, startOfTomorrow, missedSince).addValue("me", userId);
        StringBuilder sql = new StringBuilder("select count(*) as total, count(*) filter (where " + TaskDueSql.OVERDUE
                + ") as overdue, count(*) filter (where " + TaskDueSql.DUE_TODAY + ") as due_today, "
                + "min(t.due_at) as oldest_at, min(t.due_at) as next_due, "
                + "case when count(*) = 1 then (array_agg(t.case_id))[1] end as single_id"
                + TaskDueSql.fromOpenUntilTomorrow("t.assignee_user_id = :me"));
        if (creditorScope != null) {
            sql.append(" and t.creditor_id in (:scope)");
            params.addValue("scope", creditorScope);
        }
        return jdbc.queryForObject(sql.toString(), params, PendingWorkRows.COUNT);
    }

    @Override
    public PendingWorkCount disputesOfAssignee(Set<UUID> creditorScope, UUID userId, LocalDate today, LocalDate until) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("me", userId)
                .addValue("today", Date.valueOf(today)).addValue("until", Date.valueOf(until));
        return disputes(creditorScope, params, """
                select count(*) as total,
                       count(*) filter (where least(internal_due_date, response_due_date) < :today) as overdue,
                       count(*) filter (where least(internal_due_date, response_due_date) = :today) as due_today,
                       min(opened_at) as oldest_at, min(least(internal_due_date, response_due_date)) as next_due,
                       case when count(*) = 1 then (array_agg(id))[1] end as single_id
                  from collection.dispute
                 where status in ('OPEN', 'UNDER_REVIEW') and assignee_id = :me
                   and least(internal_due_date, response_due_date) <= :until
                """);
    }

    @Override
    public PendingWorkCount disputesForSupervision(Set<UUID> creditorScope, LocalDate today) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("today", Date.valueOf(today));
        return disputes(creditorScope, params, """
                select count(*) as total,
                       count(*) filter (where least(internal_due_date, response_due_date) < :today) as overdue,
                       count(*) filter (where least(internal_due_date, response_due_date) = :today) as due_today,
                       min(opened_at) as oldest_at, min(least(internal_due_date, response_due_date)) as next_due,
                       case when count(*) = 1 then (array_agg(id))[1] end as single_id
                  from collection.dispute
                 where status in ('OPEN', 'UNDER_REVIEW')
                   and (assignee_id is null or least(internal_due_date, response_due_date) < :today)
                """);
    }

    @Override
    public PendingWorkCount debtorNoticesPending(Set<UUID> creditorScope, UUID userId) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("me", userId);
        return disputes(creditorScope, params, """
                select count(*) as total, 0 as overdue, 0 as due_today, min(resolved_at) as oldest_at,
                       null::date as next_due, case when count(*) = 1 then (array_agg(id))[1] end as single_id
                  from collection.dispute
                 where debtor_notice_status = 'PENDING'
                """ + (userId == null ? "" : " and assignee_id = :me"));
    }

    @Override
    public PendingWorkCount adjustmentsPending(Set<UUID> creditorScope, UUID userId) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("me", userId);
        return disputes(creditorScope, params, """
                select count(*) as total, 0 as overdue, 0 as due_today, min(resolved_at) as oldest_at,
                       null::date as next_due, case when count(*) = 1 then (array_agg(id))[1] end as single_id
                  from collection.dispute
                 where adjustment_status = 'PENDING'
                """ + (userId == null ? "" : " and assignee_id = :me"));
    }

    @Override
    public PendingWorkCount mailRepliesPending(Set<UUID> creditorScope, UUID userId) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("me", userId);
        return mailReplies(creditorScope, params, "r.status = 'PENDING_CONFIRMATION'"
                + (userId == null ? "" : " and d.assignee_id = :me"));
    }

    @Override
    public PendingWorkCount mailRepliesQuarantined(Set<UUID> creditorScope) {
        return mailReplies(creditorScope, new MapSqlParameterSource(), "r.status = 'QUARANTINED'");
    }

    @Override
    public PendingWorkCount returnReportsPending(Set<UUID> creditorScope, UUID userId) {
        if (creditorScope != null && creditorScope.isEmpty()) {
            return PendingWorkCount.NONE;
        }
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("me", userId);
        // o mesmo filtro da lista (DisputeJpaRepository, returnReportPending); índice ix_dispute_return_report_pending
        StringBuilder sql = new StringBuilder("""
                select count(*) as total, 0 as overdue, 0 as due_today, min(r.reported_at) as oldest_at,
                       null::date as next_due,
                       case when count(*) = 1 then (array_agg(r.dispute_id))[1] end as single_id
                  from collection.dispute_return_report r
                  join collection.dispute d on d.id = r.dispute_id
                 where r.status = 'OPEN' and d.status in ('OPEN', 'UNDER_REVIEW') and d.return_status = 'AWAITING'
                   and r.return_due_date = d.return_due_date
                """);
        if (userId != null) {
            sql.append(" and d.assignee_id = :me");
        }
        if (creditorScope != null) {
            sql.append(" and d.creditor_id in (:scope)");
            params.addValue("scope", creditorScope);
        }
        return jdbc.queryForObject(sql.toString(), params, PendingWorkRows.COUNT);
    }

    private PendingWorkCount mailReplies(Set<UUID> creditorScope, MapSqlParameterSource params, String filter) {
        if (creditorScope != null && creditorScope.isEmpty()) {
            return PendingWorkCount.NONE;
        }
        StringBuilder sql = new StringBuilder("""
                select count(*) as total, 0 as overdue, 0 as due_today, min(r.received_at) as oldest_at,
                       null::date as next_due,
                       case when count(distinct r.dispute_id) = 1 then (array_agg(r.dispute_id))[1] end as single_id
                  from collection.dispute_mail_reply r
                  join collection.dispute d on d.id = r.dispute_id
                 where\s""").append(filter);
        if (creditorScope != null) {
            sql.append(" and r.creditor_id in (:scope)");
            params.addValue("scope", creditorScope);
        }
        return jdbc.queryForObject(sql.toString(), params, PendingWorkRows.COUNT);
    }

    private PendingWorkCount disputes(Set<UUID> creditorScope, MapSqlParameterSource params, String base) {
        if (creditorScope != null && creditorScope.isEmpty()) {
            return PendingWorkCount.NONE;
        }
        StringBuilder sql = new StringBuilder(base);
        if (creditorScope != null) {
            sql.append(" and creditor_id in (:scope)");
            params.addValue("scope", creditorScope);
        }
        return jdbc.queryForObject(sql.toString(), params, PendingWorkRows.COUNT);
    }
}
