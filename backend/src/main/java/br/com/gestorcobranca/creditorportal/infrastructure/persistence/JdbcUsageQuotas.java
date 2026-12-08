package br.com.gestorcobranca.creditorportal.infrastructure.persistence;

import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.shared.persistence.ShortLockWait;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cota diária em {@code creditorportal.usage_quota} (V2600): {@code insert … on conflict do update … where used < teto
 * returning used}. Na disputa pela mesma linha o Postgres serializa as duas atualizações e reavalia o {@code where} da
 * segunda com a linha já atualizada pela primeira: no limite, só uma passa. Sem linha devolvida → teto alcançado.
 * <p>
 * Espera curta pela linha (SEG-20261207-61): {@link ShortLockWait} ({@code lock_timeout} de 3 s só durante a instrução,
 * na transação curta da cota); esgotado (SQLSTATE 55P03) → 429 {@value UsageQuotas#BUSY_CODE}.
 */
@Component
class JdbcUsageQuotas implements UsageQuotas {

    private static final String BUSY_MESSAGE = "Outras consultas de nome estão em andamento agora. Tente de novo em "
            + "alguns segundos; esta tentativa não contou no limite diário.";
    private static final String BUSY_ANALYSIS_MESSAGE = "Outras aberturas da ficha do devedor estão em andamento agora. "
            + "Tente de novo em alguns segundos; esta tentativa não contou no limite diário.";

    private final NamedParameterJdbcTemplate jdbc;
    private final ShortLockWait shortLockWait;

    JdbcUsageQuotas(NamedParameterJdbcTemplate jdbc, ShortLockWait shortLockWait) {
        this.jdbc = jdbc;
        this.shortLockWait = shortLockWait;
    }

    @Override
    public Optional<Integer> consume(UUID tenantId, UUID creditorUserId, String quota, LocalDate businessDay,
                                     int limit) {
        List<Integer> used = shortLockWait.run(BUSY_CODE, busyMessage(quota), () -> jdbc.query("""
                insert into creditorportal.usage_quota as q (tenant_id, creditor_user_id, quota, business_day, used)
                values (:tenantId, :userId, :quota, :day, 1)
                on conflict (tenant_id, creditor_user_id, quota, business_day)
                do update set used = q.used + 1 where q.used < :limit
                returning q.used
                """, key(tenantId, creditorUserId, quota, businessDay).addValue("limit", limit),
                (rs, i) -> rs.getInt(1)));
        return used.stream().findFirst();
    }

    @Override
    public boolean refund(UUID tenantId, UUID creditorUserId, String quota, LocalDate businessDay) {
        return shortLockWait.run(BUSY_CODE, busyMessage(quota), () -> jdbc.update("""
                update creditorportal.usage_quota set used = used - 1
                 where tenant_id = :tenantId and creditor_user_id = :userId and quota = :quota
                   and business_day = :day and used > 0
                """, key(tenantId, creditorUserId, quota, businessDay))) > 0;
    }

    @Override
    public Optional<Integer> consumeForCreditor(UUID tenantId, UUID creditorId, String quota, LocalDate businessDay,
                                                int limit) {
        List<Integer> used = shortLockWait.run(BUSY_CODE, busyMessage(quota), () -> jdbc.query("""
                insert into creditorportal.creditor_usage_quota as q (tenant_id, creditor_id, quota, business_day, used)
                values (:tenantId, :creditorId, :quota, :day, 1)
                on conflict (tenant_id, creditor_id, quota, business_day)
                do update set used = q.used + 1 where q.used < :limit
                returning q.used
                """, creditorKey(tenantId, creditorId, quota, businessDay).addValue("limit", limit),
                (rs, i) -> rs.getInt(1)));
        return used.stream().findFirst();
    }

    @Override
    public boolean refundForCreditor(UUID tenantId, UUID creditorId, String quota, LocalDate businessDay) {
        return shortLockWait.run(BUSY_CODE, busyMessage(quota), () -> jdbc.update("""
                update creditorportal.creditor_usage_quota set used = used - 1
                 where tenant_id = :tenantId and creditor_id = :creditorId and quota = :quota
                   and business_day = :day and used > 0
                """, creditorKey(tenantId, creditorId, quota, businessDay))) > 0;
    }

    @Override
    public int purgeBefore(LocalDate before) {
        MapSqlParameterSource params = new MapSqlParameterSource("before", before);
        return jdbc.update("delete from creditorportal.usage_quota where business_day < :before", params)
                + jdbc.update("delete from creditorportal.creditor_usage_quota where business_day < :before", params);
    }

    private static String busyMessage(String quota) {
        return "DEBTOR_ANALYSIS".equals(quota) ? BUSY_ANALYSIS_MESSAGE : BUSY_MESSAGE;
    }

    private static MapSqlParameterSource creditorKey(UUID tenantId, UUID creditorId, String quota,
                                                     LocalDate businessDay) {
        return new MapSqlParameterSource("tenantId", tenantId).addValue("creditorId", creditorId)
                .addValue("quota", quota).addValue("day", businessDay);
    }

    private static MapSqlParameterSource key(UUID tenantId, UUID creditorUserId, String quota, LocalDate businessDay) {
        return new MapSqlParameterSource("tenantId", tenantId).addValue("userId", creditorUserId)
                .addValue("quota", quota).addValue("day", businessDay);
    }
}
