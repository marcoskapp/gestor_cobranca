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
 * cobriu. Fora da janela noturna (00:10–06:10) e depois da troca de mês da base (até 00:05). Também varre os alertas
 * da Receita (F2.2b), aplica a retenção das automáticas repetidas (decisão 1846) e a do motivo da dispensa dos alertas
 * (decisão 1902) e apaga as contagens da consulta sob demanda com mais de 7 dias.
 */
@Component
class CompanyRegistryJobs {

    static final String JOB_DAILY = "debt.company_registry_daily";
    static final String JOB_ALERT_SWEEP = "debt.company_registry_alert_sweep";
    static final String JOB_NOTE_RETENTION = "debt.company_registry_alert_note_retention";
    static final String JOB_STATE_RECONCILE = "debt.company_qualification_reconcile";
    static final int USAGE_RETENTION_DAYS = 7;
    private static final Logger LOG = LoggerFactory.getLogger(CompanyRegistryJobs.class);

    private final TenantDirectory tenantDirectory;
    private final TenantExecution tenantExecution;
    private final CompanyRegistryCheckJob checkJob;
    private final CompanyRegistryAlerts alerts;
    private final RegistryCheckUsage usage;
    private final DebtMetrics metrics;
    private final Clock clock;
    private final CompanyQualificationStates states;
    private final RegistryScopes scopes;

    CompanyRegistryJobs(TenantDirectory tenantDirectory, TenantExecution tenantExecution,
                        CompanyRegistryCheckJob checkJob, CompanyRegistryAlerts alerts, RegistryCheckUsage usage,
                        DebtMetrics metrics, Clock clock, CompanyQualificationStates states, RegistryScopes scopes) {
        this.states = states;
        this.scopes = scopes;
        this.tenantDirectory = tenantDirectory;
        this.tenantExecution = tenantExecution;
        this.checkJob = checkJob;
        this.alerts = alerts;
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
        sweepAlerts(tenantId);
        purgeDismissNotes(tenantId);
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
        // depois da retenção das automáticas repetidas: a que valia pode ter sido apagada (validade e carga mudam)
        reconcileStates(tenantId);
    }

    /**
     * Varredura dos alertas da Receita em transação própria (uma falha não desfaz o pedido do job do dia; AQ-01) e
     * reavaliação dos devedores do mês descartado em lotes, cada um na sua transação (AQ-02).
     */
    void sweepAlerts(UUID tenantId) {
        try {
            java.util.List<UUID> discarded = java.util.List.copyOf(
                    tenantExecution.callInTenant(tenantId, JOB_ALERT_SWEEP, checkJob::sweepAlerts));
            for (int i = 0; i < discarded.size(); i += CompanyRegistryCheckJob.BATCH) {
                java.util.List<UUID> chunk = discarded.subList(i, Math.min(discarded.size(), i + CompanyRegistryCheckJob.BATCH));
                tenantExecution.inTenant(tenantId, JOB_ALERT_SWEEP, () -> checkJob.reevaluateDiscarded(chunk));
            }
        } catch (RuntimeException e) {
            metrics.jobFailure(JOB_ALERT_SWEEP);
            LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB_ALERT_SWEEP).setCause(e)
                    .log("Falha na varredura dos alertas da Receita");
        }
    }

    /**
     * Conferência do estado guardado da qualificação (F2.3c-1, ADR 0021): recalcula, um lote por transação, os devedores
     * calculados com outro mês ativo, com automática de carga descartada ou com outra versão da regra, e preenche os
     * que ainda não têm estado. Uma falha não desfaz os lotes já gravados nem o resto do agendamento.
     */
    void reconcileStates(UUID tenantId) {
        java.time.Instant started = java.time.Instant.now(clock);
        try {
            UUID after = null;
            java.util.List<UUID> batch;
            do {
                UUID cursor = after;
                batch = tenantExecution.callInTenant(tenantId, JOB_STATE_RECONCILE,
                        () -> states.reconcile(scopes.current(), cursor));
                if (!batch.isEmpty()) {
                    after = batch.getLast();
                }
            } while (batch.size() == CompanyQualificationStates.BATCH);
            // conferência completa: com a base legal registrada, o resumo passa a valer como critério (decisão 2059)
            tenantExecution.inTenant(tenantId, JOB_STATE_RECONCILE, () -> states.markReconciled(started));
        } catch (RuntimeException e) {
            metrics.jobFailure(JOB_STATE_RECONCILE);
            LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB_STATE_RECONCILE).setCause(e)
                    .log("Falha na conferência do estado guardado da qualificação");
        }
    }

    /**
     * Retenção do motivo da dispensa (decisão 1902) fora do pedido do dia, um lote por transação: uma falha não desfaz
     * o pedido nem os lotes já apagados (parecer AQ-01).
     */
    void purgeDismissNotes(UUID tenantId) {
        try {
            int batch;
            do {
                batch = tenantExecution.callInTenant(tenantId, JOB_NOTE_RETENTION, alerts::purgeDismissNoteBatch);
            } while (batch == CompanyRegistryAlerts.NOTE_RETENTION_BATCH);
        } catch (RuntimeException e) {
            metrics.jobFailure(JOB_NOTE_RETENTION);
            LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB_NOTE_RETENTION).setCause(e)
                    .log("Falha na retenção do motivo da dispensa dos alertas da Receita");
        }
    }
}
