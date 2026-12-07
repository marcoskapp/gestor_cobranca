package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.application.port.out.RegistryCheckUsage;
import br.com.gestorcobranca.shared.security.CurrentActor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** {@code debt.company_registry_check_usage} sob RLS; uma linha por pessoa e dia, com a janela do minuto. */
@Component
class JdbcRegistryCheckUsage implements RegistryCheckUsage {

    private final NamedParameterJdbcTemplate jdbc;
    private final CurrentActor currentActor;

    JdbcRegistryCheckUsage(NamedParameterJdbcTemplate jdbc, CurrentActor currentActor) {
        this.jdbc = jdbc;
        this.currentActor = currentActor;
    }

    @Override
    public Usage increment(UUID actorId, Instant minute, LocalDate day) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tenantId", currentActor.tenantId())
                .addValue("actorId", actorId)
                .addValue("day", Date.valueOf(day))
                .addValue("minute", Timestamp.from(minute));
        // trava da assessoria até o fim da transação: consultas simultâneas (de qualquer pessoa) contam em fila, e a soma
        // do dia nunca é lida antes do commit da anterior
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended('debt.company_registry_check:' || :tenantId, 0))",
                params, Object.class);
        int[] actor = jdbc.queryForObject("""
                insert into debt.company_registry_check_usage
                       (tenant_id, actor_id, day, day_count, minute_start, minute_count)
                values (:tenantId, :actorId, :day, 1, :minute, 1)
                on conflict (tenant_id, actor_id, day) do update
                   set day_count = debt.company_registry_check_usage.day_count + 1,
                       minute_count = case when debt.company_registry_check_usage.minute_start = excluded.minute_start
                                           then debt.company_registry_check_usage.minute_count + 1 else 1 end,
                       minute_start = excluded.minute_start
                returning minute_count, day_count
                """, params, (rs, i) -> new int[] {rs.getInt(1), rs.getInt(2)});
        Integer tenantDay = jdbc.queryForObject("""
                select coalesce(sum(day_count), 0) from debt.company_registry_check_usage where day = :day
                """, params, Integer.class);
        return new Usage(actor[0], actor[1], tenantDay == null ? 0 : tenantDay);
    }

    @Override
    public int purgeBefore(LocalDate day) {
        return jdbc.update("delete from debt.company_registry_check_usage where day < :day",
                new MapSqlParameterSource("day", Date.valueOf(day)));
    }
}
