package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRepository;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.tenancy.TenantDirectory;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Rearme da reconferência adiada (SEG-20261202-18, decisão 1790): o lote encerrado como falho com a reconferência do
 * titular anonimizado pendente (decisão 1626) e sem job {@code ingestion.subject-recheck} ativo — o job esgotou as
 * tentativas e foi para os mortos — ganha um job novo, com as tentativas de novo. Assim a pendência não depende de
 * operação manual em produção: o lote é reconferido assim que a causa da falha passar, e o arquivo, se houver linha do
 * titular, entra na remoção.
 *
 * <p>Uma vez por dia ({@code app.ingestion.subject-recheck-rearm-cron}), para que a falha persistente gere no máximo um
 * job morto (e um disparo do alarme {@code ingestion-subject-recheck-dead}) por lote e por dia; e também quando a
 * instância sobe, para que a implantação que corrige a causa rearme na hora, sem esperar a rodada do dia (no máximo mais
 * um job morto por subida de instância: implantação, aumento de capacidade ou troca). A da subida roda noutra thread, só
 * com o agendamento ligado ({@code app.scheduling.enabled}), e nunca atrasa nem derruba a subida. Só rearma a pendência
 * com mais de {@link #MIN_AGE}, depois do ciclo de tentativas do primeiro job. Uma instância por vez; a falha de um lote
 * não para os outros.
 *
 * <p>Cada lote é rearmado na própria transação, com o lote travado: a reconferência que terminou entre a seleção e a
 * trava (ela trava o lote e limpa a pendência) não ganha job novo.
 */
@Component
class SubjectRecheckRearmSweep {

    static final String JOB = "ingestion.subject-recheck-rearm";
    /** Pendência mais nova que isto ainda está no ciclo de tentativas do primeiro job (~21 min com o padrão). */
    static final Duration MIN_AGE = Duration.ofHours(1);
    /** Lotes por assessoria em cada execução (os demais ficam para a próxima). */
    static final int MAX_PER_TENANT = 200;
    private static final Logger LOG = LoggerFactory.getLogger(SubjectRecheckRearmSweep.class);

    private final TenantDirectory tenants;
    private final TenantExecution tenantExecution;
    private final ImportBatchRepository batches;
    private final JobQueue jobQueue;
    private final IngestionMetrics metrics;
    private final Clock clock;
    private final boolean schedulingEnabled;
    /** O próprio bean pelo proxy, para a trava do ShedLock valer na varredura da subida. */
    private final SubjectRecheckRearmSweep self;

    SubjectRecheckRearmSweep(TenantDirectory tenants, TenantExecution tenantExecution, ImportBatchRepository batches,
                             JobQueue jobQueue, IngestionMetrics metrics, Clock clock,
                             @Value("${app.scheduling.enabled:true}") boolean schedulingEnabled,
                             @Lazy SubjectRecheckRearmSweep self) {
        this.tenants = tenants;
        this.tenantExecution = tenantExecution;
        this.batches = batches;
        this.jobQueue = jobQueue;
        this.metrics = metrics;
        this.clock = clock;
        this.schedulingEnabled = schedulingEnabled;
        this.self = self;
    }

    @Scheduled(cron = "${app.ingestion.subject-recheck-rearm-cron:0 20 4 * * *}", zone = TimeConfig.BUSINESS_ZONE_ID)
    @SchedulerLock(name = JOB, lockAtMostFor = "PT20M", lockAtLeastFor = "PT1M")
    void sweep() {
        sweepAll();
    }

    /**
     * Na subida da instância, noutra thread: a prontidão (health check do balanceador) não espera a varredura, e a falha
     * dela não derruba a subida — conta como erro (alarme do rearme) e a rodada diária tenta de novo.
     */
    @EventListener(ApplicationReadyEvent.class)
    void startupSweep() {
        if (!schedulingEnabled) {
            return;
        }
        Thread.ofPlatform().name("subject-recheck-rearm").daemon(true).start(() -> {
            try {
                self.sweepOnStartup();
            } catch (RuntimeException e) {
                metrics.subjectRecheckRearmed("error", 1);
                LOG.atError().addKeyValue("job", JOB).addKeyValue("error", e.getClass().getSimpleName())
                        .log("Falha no rearme da reconferência adiada na subida da aplicação");
            }
        });
    }

    /** Com várias instâncias subindo juntas, uma só varre (e a trava do lote evita job a mais). */
    @SchedulerLock(name = JOB, lockAtMostFor = "PT20M", lockAtLeastFor = "PT1M")
    void sweepOnStartup() {
        sweepAll();
    }

    private void sweepAll() {
        List<UUID> tenantIds;
        try {
            tenantIds = tenants.activeTenantIds();
        } catch (RuntimeException e) {
            metrics.subjectRecheckRearmed("error", 1);
            LOG.atError().addKeyValue("job", JOB).addKeyValue("error", e.getClass().getSimpleName())
                    .log("Falha ao listar as assessorias no rearme da reconferência adiada");
            return;
        }
        for (UUID tenantId : tenantIds) {
            try {
                runFor(tenantId);
            } catch (RuntimeException e) {
                // a seleção falhou: conta como erro, para o alarme do rearme (o lote pendente não gera job morto)
                metrics.subjectRecheckRearmed("error", 1);
                LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB)
                        .addKeyValue("error", e.getClass().getSimpleName())
                        .log("Falha no rearme da reconferência adiada");
            }
        }
    }

    /** Uma assessoria (também usado pelos testes). @return lotes rearmados */
    int runFor(UUID tenantId) {
        Instant before = Instant.now(clock).minus(MIN_AGE);
        List<UUID> pending = tenantExecution.callInTenant(tenantId, JOB, () ->
                batches.findIdsSubjectRecheckPendingSince(before, Limit.of(MAX_PER_TENANT)));
        int rearmed = 0;
        int errors = 0;
        for (UUID batchId : pending) {
            try {
                if (Boolean.TRUE.equals(tenantExecution.callInTenant(tenantId, JOB, () -> rearm(batchId)))) {
                    rearmed++;
                    LOG.atWarn().addKeyValue("tenantId", tenantId).addKeyValue("batchId", batchId)
                            .log("Reconferência adiada rearmada: o job anterior esgotou as tentativas");
                }
            } catch (RuntimeException e) {
                errors++;
                LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("batchId", batchId)
                        .addKeyValue("error", e.getClass().getSimpleName())
                        .log("Falha ao rearmar a reconferência adiada; tenta de novo na próxima varredura");
            }
        }
        metrics.subjectRecheckRearmed("rearmed", rearmed);
        metrics.subjectRecheckRearmed("error", errors);
        return rearmed;
    }

    /** Na transação da assessoria, com o lote travado. @return verdadeiro se enfileirou job novo */
    private boolean rearm(UUID batchId) {
        ImportBatch batch = batches.findByIdForUpdate(batchId).orElse(null);
        if (batch == null || !batch.isSubjectRecheckPending()) {
            return false;
        }
        String key = SubjectRecheckJobHandler.deduplicationKey(batchId);
        if (jobQueue.hasActive(SubjectRecheckJobHandler.TYPE, key)) {
            return false;
        }
        jobQueue.enqueue(SubjectRecheckJobHandler.TYPE, new SubjectRecheckJobHandler.Payload(batchId), null, key);
        return true;
    }
}
