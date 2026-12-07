package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.out.RegistryCheckUsage;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.tenancy.TenantDirectory;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * Agendamento diário da verificação automática pela base do CNPJ (qualificação F2.2; decisão 1830): enfileira, por
 * assessoria com base legal registrada, o job que verifica os devedores da carteira ativa ainda sem a automática do mês
 * ativo — cobre a troca de mês, a volta ao mês anterior, a assessoria nova, o cadastro manual e o que a carga não
 * cobriu. Fora da janela noturna (00:10–06:10) e depois da troca de mês da base (até 00:05). Também aplica a retenção
 * das automáticas repetidas (decisão 1846) e apaga as contagens da consulta sob demanda com mais de 7 dias.
 */
@Component
class CompanyRegistryJobs {

    static final String JOB_DAILY = "debt.company_registry_daily";
    static final int USAGE_RETENTION_DAYS = 7;
    private static final Logger LOG = LoggerFactory.getLogger(CompanyRegistryJobs.class);

    private final TenantDirectory tenantDirectory;
    private final TenantExecution tenantExecution;
    private final CompanyRegistryCheckJob checkJob;
    private final RegistryCheckUsage usage;
    private final DebtMetrics metrics;
    private final Clock clock;

    CompanyRegistryJobs(TenantDirectory tenantDirectory, TenantExecution tenantExecution,
                        CompanyRegistryCheckJob checkJob, RegistryCheckUsage usage, DebtMetrics metrics, Clock clock) {
        this.tenantDirectory = tenantDirectory;
        this.tenantExecution = tenantExecution;
        this.checkJob = checkJob;
        this.usage = usage;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.debt.company-registry.daily-cron:0 30 7 * * *}", zone = TimeConfig.BUSINESS_ZONE_ID)
    @SchedulerLock(name = "debt.company-registry-daily", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    void daily() {
        for (UUID tenantId : tenantDirectory.activeTenantIds()) {
            daily(tenantId);
        }
    }

    void daily(UUID tenantId) {
        try {
            tenantExecution.inTenant(tenantId, JOB_DAILY, () -> {
                checkJob.request("daily");
                checkJob.purgeRepeated();
                usage.purgeBefore(DebtViews.today(clock).minusDays(USAGE_RETENTION_DAYS));
            });
        } catch (RuntimeException e) {
            metrics.jobFailure(JOB_DAILY);
            LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB_DAILY).setCause(e)
                    .log("Falha ao agendar a verificação automática pela base do CNPJ");
        }
    }
}
