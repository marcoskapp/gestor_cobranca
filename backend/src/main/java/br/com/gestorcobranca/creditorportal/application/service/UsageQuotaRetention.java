package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.tenancy.TenantDirectory;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Retenção das cotas diárias do portal do credor ({@code creditorportal.usage_quota}, ADR 0017): linhas com mais de
 * {@value #RETENTION_DAYS} dias são apagadas uma vez por dia, por assessoria, numa instância por vez (ShedLock; decisão
 * 1911). O contador só serve ao dia corrente; o registro de quem viu o quê é o log de acesso.
 */
@Component
class UsageQuotaRetention {

    private static final Logger LOG = LoggerFactory.getLogger(UsageQuotaRetention.class);
    static final int RETENTION_DAYS = 35;
    static final String JOB = "creditorportal.usage-quota-retention";

    private final TenantDirectory tenants;
    private final TenantExecution tenantExecution;
    private final UsageQuotas quotas;
    private final Clock clock;
    private final CreditorPortalMetrics metrics;

    UsageQuotaRetention(TenantDirectory tenants, TenantExecution tenantExecution, UsageQuotas quotas, Clock clock,
                        CreditorPortalMetrics metrics) {
        this.metrics = metrics;
        this.tenants = tenants;
        this.tenantExecution = tenantExecution;
        this.quotas = quotas;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.creditor-portal.usage-quota-retention-cron:0 40 3 * * *}", zone = TimeConfig.BUSINESS_ZONE_ID)
    @SchedulerLock(name = JOB, lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    void retention() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            runFor(tenantId);
        }
    }

    /** Uma assessoria (também usado pelos testes). */
    int runFor(UUID tenantId) {
        LocalDate before = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE)).minusDays(RETENTION_DAYS);
        try {
            int deleted = tenantExecution.callInTenant(tenantId, JOB,
                    () -> quotas.purgeBefore(before));
            if (deleted > 0) {
                LOG.atInfo().addKeyValue("tenantId", tenantId).addKeyValue("deleted", deleted)
                        .log("Retenção das cotas diárias do portal do credor executada");
            }
            return deleted;
        } catch (RuntimeException e) {
            LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB).setCause(e)
                    .log("Falha na retenção das cotas diárias do portal do credor");
            metrics.jobFailure(JOB);
            return 0;
        }
    }
}
