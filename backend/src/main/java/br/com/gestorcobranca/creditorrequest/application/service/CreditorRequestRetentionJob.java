package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases;
import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases.AppliedRetention;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.tenancy.TenantDirectory;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Retenção {@code CREDITOR_REQUESTS} (uma instância por vez, por assessoria ativa): pedidos encerrados há mais que o
 * prazo da assessoria (ou o padrão do sistema) perdem o texto, os documentos e os nomes de arquivo. Cada pedido na
 * própria transação, sob a trava dele ({@link CreditorRequestReactions#retentionExpired}); lotes de {@value #BATCH}, até
 * {@value #MAX_ROUNDS} por assessoria e execução. Log técnico só com contagens, prazo e origem.
 */
@Component
class CreditorRequestRetentionJob {

    private static final Logger LOG = LoggerFactory.getLogger(CreditorRequestRetentionJob.class);
    static final String JOB = "creditorrequest.retention";
    static final int BATCH = 200;
    static final int MAX_ROUNDS = 25;

    private final TenantDirectory tenants;
    private final TenantExecution tenantExecution;
    private final RetentionUseCases retention;
    private final CreditorRequestQueries queries;
    private final CreditorRequestReactions reactions;
    private final CreditorRequestMetrics metrics;
    private final Clock clock;

    CreditorRequestRetentionJob(TenantDirectory tenants, TenantExecution tenantExecution, RetentionUseCases retention,
                                CreditorRequestQueries queries, CreditorRequestReactions reactions,
                                CreditorRequestMetrics metrics, Clock clock) {
        this.tenants = tenants;
        this.tenantExecution = tenantExecution;
        this.retention = retention;
        this.queries = queries;
        this.reactions = reactions;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.creditor-requests.retention-cron:0 40 3 * * *}", zone = TimeConfig.BUSINESS_ZONE_ID)
    @SchedulerLock(name = JOB, lockAtMostFor = "PT1H", lockAtLeastFor = "PT1M")
    void run() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            run(tenantId);
        }
    }

    /** @return pedidos apagados na assessoria */
    int run(UUID tenantId) {
        return run(tenantId, Instant.now(clock));
    }

    /**
     * Um pedido por transação, pelo cursor (closed_at, id): a falha de um pedido é contada e registrada (só ids) e ele
     * fica para a execução seguinte, sem prender os demais.
     *
     * @param now instante de referência do corte (o do relógio; nos testes, um instante futuro)
     */
    int run(UUID tenantId, Instant now) {
        int erased = 0;
        AppliedRetention applied;
        try {
            applied = tenantExecution.callInTenant(tenantId, JOB,
                    () -> retention.retentionFor(CreditorRequestRetentionDefaults.CATEGORY).orElse(null));
        } catch (RuntimeException e) {
            failure(tenantId, null, e);
            return 0;
        }
        if (applied == null) {
            return 0;
        }
        Instant cutoff = applied.cutoff(now);
        int failed = 0;
        CreditorRequestQueries.ExpiredRequest after = null;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            CreditorRequestQueries.ExpiredRequest from = after;
            List<CreditorRequestQueries.ExpiredRequest> batch;
            try {
                batch = tenantExecution.callInTenant(tenantId, JOB, () -> queries.expiredRequests(cutoff, from, BATCH));
            } catch (RuntimeException e) {
                failure(tenantId, null, e);
                break;
            }
            for (CreditorRequestQueries.ExpiredRequest r : batch) {
                try {
                    if (Boolean.TRUE.equals(tenantExecution.callInTenant(tenantId, JOB,
                            () -> reactions.retentionExpired(r.id(), cutoff)))) {
                        erased++;
                    }
                } catch (RuntimeException e) {
                    // só este pedido fica para a próxima execução; os seguintes continuam
                    failed++;
                    failure(tenantId, r.id(), e);
                }
            }
            if (batch.size() < BATCH) {
                break;
            }
            after = batch.getLast();
        }
        if (erased > 0) {
            metrics.retentionErased(erased);
            LOG.atInfo().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB).addKeyValue("erased", erased)
                    .addKeyValue("failed", failed)
                    .addKeyValue("retentionDays", applied.amount()).addKeyValue("retentionSource", applied.source())
                    .log("Retenção das conversas e instruções do credor executada");
        }
        return erased;
    }

    private void failure(UUID tenantId, UUID requestId, RuntimeException e) {
        metrics.jobFailure(JOB);
        LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB).addKeyValue("requestId", requestId)
                .setCause(e).log("Falha na retenção das conversas e instruções do credor");
    }
}
