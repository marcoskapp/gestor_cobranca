package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.ingestion.application.IngestionProperties;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRepository;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.tenancy.TenantDirectory;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Varredura de lotes parados (SEG-20261202-05, decisão 1627): lote recebido ou em processamento sem atualização há
 * {@code app.ingestion.stalled-batch-after} e sem job de processamento ativo (pendente, aguardando nova tentativa ou em
 * execução) — o job morreu sem encerrar o lote (falha da última rede que não é a reconferência, queda no meio) — é
 * encerrado como falho pelo mesmo {@code ImportBatchProcessor#fail}: com o lote travado, a reconferência do titular
 * anonimizado (decisão 1625) ou, se ela falhar, a reconferência adiada (decisão 1626). Assim a remoção pendente do
 * arquivo deixa de ficar travada pelo lote aberto. Uma instância por vez; a falha de um lote não para os outros.
 *
 * <p>A seleção e o encerramento rodam em transações separadas; o {@code fail} confere de novo, com o lote travado, que ele
 * continua sem atualização desde o limite. Invariante: lote aberto só avança com job ativo (a próxima fatia nasce na
 * transação da anterior; a prévia aguardando formato fica fora da varredura).
 */
@Component
class StalledBatchSweep {

    static final String JOB = "ingestion.stalled-batch-sweep";
    static final String FAILURE_CODE = "import.stalled";
    /** Lotes por assessoria em cada execução (os demais ficam para a próxima). */
    static final int MAX_PER_TENANT = 200;
    /** Candidatos lidos por assessoria: os que ainda têm job ativo não tomam a vez dos parados. */
    static final int MAX_CANDIDATES_PER_TENANT = 1000;
    private static final Logger LOG = LoggerFactory.getLogger(StalledBatchSweep.class);

    private final TenantDirectory tenants;
    private final TenantExecution tenantExecution;
    private final ImportBatchRepository batches;
    private final JobQueue jobQueue;
    private final ImportBatchProcessor processor;
    private final IngestionProperties properties;
    private final IngestionMetrics metrics;
    private final Clock clock;

    StalledBatchSweep(TenantDirectory tenants, TenantExecution tenantExecution, ImportBatchRepository batches,
                      JobQueue jobQueue, ImportBatchProcessor processor, IngestionProperties properties,
                      IngestionMetrics metrics, Clock clock) {
        this.tenants = tenants;
        this.tenantExecution = tenantExecution;
        this.batches = batches;
        this.jobQueue = jobQueue;
        this.processor = processor;
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.ingestion.stalled-batch-cron:0 */30 * * * *}", zone = TimeConfig.BUSINESS_ZONE_ID)
    @SchedulerLock(name = JOB, lockAtMostFor = "PT20M", lockAtLeastFor = "PT1M")
    void sweep() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            try {
                runFor(tenantId);
            } catch (RuntimeException e) {
                LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("job", JOB)
                        .addKeyValue("error", e.getClass().getSimpleName()).log("Falha na varredura de lotes parados");
            }
        }
    }

    /** Uma assessoria (também usado pelos testes). @return lotes encerrados */
    int runFor(UUID tenantId) {
        Instant before = Instant.now(clock).minus(properties.stalledBatchAfter());
        // na transação da assessoria (RLS): candidatos sem nenhum job de processamento ativo
        List<UUID> stalled = tenantExecution.callInTenant(tenantId, JOB, () ->
                batches.findIdsOpenNotUpdatedSince(before, Limit.of(MAX_CANDIDATES_PER_TENANT)).stream()
                        .filter(id -> !jobQueue.hasActive(ImportBatchJobHandler.TYPE,
                                ImportBatchJobHandler.deduplicationKeyPrefix(id)))
                        .limit(MAX_PER_TENANT)
                        .toList());
        int failed = 0;
        int errors = 0;
        for (UUID batchId : stalled) {
            try {
                // o fail trava o lote e relê: o que já encerrou ou andou desde a seleção não é tocado (o WARN do
                // encerramento sai do próprio fail, com o código import.stalled)
                boolean[] closed = new boolean[1];
                tenantExecution.withTenantContext(tenantId, JOB, () -> closed[0] = processor.fail(batchId,
                        FAILURE_CODE, "O processamento parou sem continuar; reprocesse o lote", before));
                if (closed[0]) {
                    failed++;
                }
            } catch (RuntimeException e) {
                errors++;
                LOG.atError().addKeyValue("tenantId", tenantId).addKeyValue("batchId", batchId)
                        .addKeyValue("error", e.getClass().getSimpleName())
                        .log("Falha ao encerrar lote parado; tenta de novo na próxima varredura");
            }
        }
        metrics.stalledBatches("failed", failed);
        metrics.stalledBatches("error", errors);
        return failed;
    }
}
