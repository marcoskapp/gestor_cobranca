package br.com.gestorcobranca.creditorrequest.infrastructure.persistence;

import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRows;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.domain.RetryLaterException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** {@link CreditorRequestQueries} em SQL (RLS no tenant da sessão; índices da {@code V2800}). */
@Component
class JdbcCreditorRequestQueries implements CreditorRequestQueries {

    static final int BUSY_RETRY_SECONDS = 3;
    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private final NamedParameterJdbcTemplate jdbc;
    private final CurrentActor currentActor;

    JdbcCreditorRequestQueries(NamedParameterJdbcTemplate jdbc, CurrentActor currentActor) {
        this.jdbc = jdbc;
        this.currentActor = currentActor;
    }

    @Override
    public void lockCreditor(UUID creditorId) {
        // chave com o namespace do módulo e o tenant: não colide com as travas de outros módulos
        advisory("pg_advisory_xact_lock", "creditorrequest.creditor:" + currentActor.tenantId() + ":" + creditorId);
    }

    @Override
    public void lockDebtorForPost(UUID debtorId) {
        advisory("pg_advisory_xact_lock_shared", debtorKey(debtorId));
    }

    @Override
    public void lockDebtorForAnonymization(UUID debtorId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", debtorKey(debtorId)), rs -> null);
    }

    @Override
    public boolean isDebtorAnonymized(UUID debtorId) {
        Boolean exists = jdbc.queryForObject("""
                select exists (select 1 from creditorrequest.anonymized_debtor where debtor_id = :debtor)
                """, new MapSqlParameterSource("debtor", debtorId), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public void markDebtorAnonymized(UUID debtorId, Instant at, UUID sourceEventId) {
        jdbc.update("""
                insert into creditorrequest.anonymized_debtor (tenant_id, debtor_id, anonymized_at, source_event_id)
                values (shared.current_tenant_id(), :debtor, :at, :event)
                on conflict (tenant_id, debtor_id) do nothing
                """, new MapSqlParameterSource("debtor", debtorId).addValue("at", Timestamp.from(at))
                .addValue("event", sourceEventId));
    }

    /**
     * Trava do envio com espera curta (SEG-20261205-77): {@code lock_timeout} de 3 s só durante a espera; quem não
     * consegue recebe 429 {@code creditor_request.busy} em vez de prender a conexão.
     */
    private void advisory(String function, String key) {
        String previous = jdbc.queryForObject("select current_setting('lock_timeout')", new MapSqlParameterSource(),
                String.class);
        jdbc.query("select set_config('lock_timeout', '3s', true)", new MapSqlParameterSource(), rs -> null);
        try {
            jdbc.query("select " + function + "(hashtextextended(:key, 0))", new MapSqlParameterSource("key", key),
                    rs -> null);
        } catch (DataAccessException e) {
            // lock_timeout esgotado = SQLSTATE 55P03 (lock_not_available); o tradutor padrão do Spring não o converte em
            // PessimisticLockingFailureException, então a decisão é pelo SQLSTATE da causa (SEG-20261207-60)
            if (e.getMostSpecificCause() instanceof SQLException cause && LOCK_NOT_AVAILABLE.equals(cause.getSQLState())) {
                throw new RetryLaterException("creditor_request.busy",
                        "Muitos envios ao mesmo tempo. Tente de novo em instantes.", BUSY_RETRY_SECONDS);
            }
            throw e;
        }
        // sem finally: na exceção a transação já está abortada e o rollback descarta o set_config local
        jdbc.query("select set_config('lock_timeout', :previous, true)", new MapSqlParameterSource("previous", previous),
                rs -> null);
    }

    private String debtorKey(UUID debtorId) {
        return "creditorrequest.debtor:" + currentActor.tenantId() + ":" + debtorId;
    }

    @Override
    public MessageLimits.Usage usage(UUID creditorId, UUID disputeId, UUID requestId, Instant dayStart) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("creditor", creditorId)
                .addValue("dispute", disputeId).addValue("request", requestId)
                .addValue("since", Timestamp.from(dayStart));
        // ix_request_context + ix_request_message / ix_request_document_request; ix_*_creditor_day
        return jdbc.queryForObject("""
                select
                  (select count(*) from creditorrequest.request_message m
                     join creditorrequest.request r on r.id = m.request_id
                    where r.context_type = 'DISPUTE' and r.context_id = :dispute and m.author_type = 'CREDITOR'
                      and m.created_at >= :since) as dispute_messages,
                  (select count(*) from creditorrequest.request_document d
                     join creditorrequest.request r on r.id = d.request_id
                    where r.context_type = 'DISPUTE' and r.context_id = :dispute and d.created_at >= :since) as dispute_documents,
                  (select count(*) from creditorrequest.request_document d
                    where d.request_id = cast(:request as uuid)) as conversation_documents,
                  (select count(*) from creditorrequest.request_message m
                    where m.creditor_id = :creditor and m.author_type = 'CREDITOR' and m.created_at >= :since) as creditor_messages,
                  (select coalesce(sum(d.size_bytes), 0) from creditorrequest.request_document d
                    where d.creditor_id = :creditor and d.created_at >= :since) as creditor_bytes
                """, p, (rs, i) -> new MessageLimits.Usage(rs.getLong("dispute_messages"),
                rs.getLong("dispute_documents"), rs.getLong("conversation_documents"),
                rs.getLong("creditor_messages"), rs.getLong("creditor_bytes")));
    }

    @Override
    public PendingWorkCount awaitingDisputeMessages(Set<UUID> creditorScope, Set<UUID> disputeIds, LocalDate today) {
        if ((creditorScope != null && creditorScope.isEmpty()) || (disputeIds != null && disputeIds.isEmpty())) {
            return PendingWorkCount.NONE;
        }
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("today", Date.valueOf(today));
        // ix_request_awaiting_agency; o item único abre a contestação
        StringBuilder sql = new StringBuilder("""
                select count(*) as total,
                       count(*) filter (where r.agency_due_on < :today) as overdue,
                       count(*) filter (where r.agency_due_on = :today) as due_today,
                       min(r.awaiting_agency_since) as oldest_at,
                       min(r.agency_due_on) filter (where r.agency_due_on >= :today) as next_due,
                       case when count(*) = 1 then (array_agg(r.context_id))[1] end as single_id
                  from creditorrequest.request r
                 where r.status = 'OPEN' and r.context_type = 'DISPUTE' and r.awaiting_agency_since is not null
                """);
        filters(sql, p, creditorScope, disputeIds);
        return jdbc.queryForObject(sql.toString(), p, PendingWorkRows.COUNT);
    }

    @Override
    public QueuePage queue(Set<UUID> creditorScope, Set<UUID> disputeIds, UUID creditorId, String situation,
                           LocalDate overdueBefore, int offset, int limit) {
        if ((creditorScope != null && creditorScope.isEmpty()) || (disputeIds != null && disputeIds.isEmpty())) {
            return new QueuePage(List.of(), 0);
        }
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("offset", offset).addValue("limit", limit);
        StringBuilder where = new StringBuilder(" where r.context_type = 'DISPUTE'");
        filters(where, p, creditorScope, disputeIds);
        if (creditorId != null) {
            where.append(" and r.creditor_id = :creditorId");
            p.addValue("creditorId", creditorId);
        }
        if ("AWAITING".equals(situation)) {
            where.append(" and r.status = 'OPEN' and r.awaiting_agency_since is not null");
        } else if ("ANSWERED".equals(situation)) {
            where.append(" and r.status = 'OPEN' and r.awaiting_agency_since is null");
        } else if ("CLOSED".equals(situation)) {
            where.append(" and r.status = 'CLOSED'");
        }
        if (overdueBefore != null) {
            where.append(" and r.status = 'OPEN' and r.agency_due_on < :overdueBefore");
            p.addValue("overdueBefore", Date.valueOf(overdueBefore));
        }
        Long total = jdbc.queryForObject("select count(*) from creditorrequest.request r" + where, p, Long.class);
        // as que aguardam primeiro, pelo prazo; depois as mais recentes
        List<QueueRow> rows = jdbc.query("""
                select r.id, r.creditor_id, r.context_id, r.context_reference, r.status, r.awaiting_agency_since,
                       r.agency_due_on, r.last_message_at, r.last_sequence,
                       (select max(m.created_at) from creditorrequest.request_message m
                         where m.request_id = r.id and m.author_type = 'CREDITOR') as last_creditor_message_at
                  from creditorrequest.request r
                """ + where + """
                 order by (r.awaiting_agency_since is null), r.agency_due_on nulls last, r.last_message_at desc, r.id
                 offset :offset limit :limit
                """, p, (rs, i) -> {
            Timestamp since = rs.getTimestamp("awaiting_agency_since");
            Date due = rs.getDate("agency_due_on");
            Timestamp lastCreditor = rs.getTimestamp("last_creditor_message_at");
            return new QueueRow(rs.getObject("id", UUID.class), rs.getObject("creditor_id", UUID.class),
                    rs.getObject("context_id", UUID.class), rs.getString("context_reference"), rs.getString("status"),
                    since == null ? null : since.toInstant(), due == null ? null : due.toLocalDate(),
                    rs.getTimestamp("last_message_at").toInstant(),
                    lastCreditor == null ? null : lastCreditor.toInstant(), rs.getInt("last_sequence"));
        });
        return new QueuePage(rows, total == null ? 0 : total);
    }

    private static void filters(StringBuilder sql, MapSqlParameterSource p, Set<UUID> creditorScope,
                                Set<UUID> disputeIds) {
        // escopo de credores e "minhas" na própria SQL (nunca filtrando depois em memória)
        // como array (um parâmetro só, plano estável), nunca uma lista expandida em "in (...)"
        if (creditorScope != null) {
            sql.append(" and r.creditor_id = any(cast(:scope as uuid[]))");
            p.addValue("scope", uuidArray(creditorScope));
        }
        if (disputeIds != null) {
            sql.append(" and r.context_id = any(cast(:disputes as uuid[]))");
            p.addValue("disputes", uuidArray(disputeIds));
        }
    }

    private static String uuidArray(Set<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(",", "{", "}"));
    }
}
