package br.com.gestorcobranca.ingestion;

import br.com.gestorcobranca.ingestion.application.port.in.ImportBatchUseCases.ImportBatchView;
import br.com.gestorcobranca.ingestion.application.service.IngestionTestHooks;
import br.com.gestorcobranca.shared.jobs.PermanentJobFailure;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Varredura de lotes parados (SEG-20261202-05, decisão 1627): lote recebido ou em processamento sem atualização há mais
 * que o limite e sem job de processamento ativo é encerrado como falho pelo {@code fail} do processador; o que ainda tem
 * job (pendente ou aguardando nova tentativa) ou foi atualizado há pouco fica como está.
 */
class StalledBatchSweepIT extends IngestionTestSupport {

    @Autowired
    ApplicationContext context;

    @Autowired
    Clock clock;

    @Test
    void stalledBatchWithoutJobIsFailedAndOthersAreKept() {
        ImportBatchView withJob = uploadCsv("s1.csv", HEADER + "\n" + line(cpf(61), "Ana", "S-61", "10,00", null) + "\n",
                "IMPORT");
        ImportBatchView deadOld = uploadCsv("s2.csv", HEADER + "\n" + line(cpf(62), "Bia", "S-62", "10,00", null) + "\n",
                "IMPORT");
        ImportBatchView deadRecent = uploadCsv("s3.csv", HEADER + "\n" + line(cpf(63), "Caio", "S-63", "10,00", null)
                + "\n", "IMPORT");
        // o job do lote morreu (falha da última rede, PermanentJobFailure de antes): nada mais o encerra
        killJob(deadOld.id());
        killJob(deadRecent.id());
        idleFor(withJob.id(), Duration.ofHours(3));
        idleFor(deadOld.id(), Duration.ofHours(3));
        idleFor(deadRecent.id(), Duration.ofMinutes(10));

        assertThat(IngestionTestHooks.runStalledBatchSweep(context, tenant)).isEqualTo(1);

        assertThat(batch(deadOld.id()).status()).isEqualTo("FAILED");
        assertThat(issues(deadOld.id())).extracting(i -> i.code()).contains("import.stalled");
        assertThat(count("select count(*) from shared.audit_event where entity_id = ? and action = 'import_batch.failed' "
                + "and metadata ->> 'failureCode' = 'import.stalled'", deadOld.id())).isEqualTo(1);
        // job pendente: o processamento ainda vai rodar; atualizado há pouco: dentro do limite
        assertThat(batch(withJob.id()).status()).isEqualTo("RECEIVED");
        assertThat(batch(deadRecent.id()).status()).isEqualTo("RECEIVED");
        // de novo: o encerrado não conta outra vez
        assertThat(IngestionTestHooks.runStalledBatchSweep(context, tenant)).isZero();
    }

    /**
     * Job aguardando nova tentativa, em execução ou de fatia posterior mantém o lote (a prévia aguardando formato fica
     * fora pela lista de status da consulta: exige conferência e análise reais para existir).
     */
    @Test
    void retryingRunningOrLaterSliceJobsKeepTheBatchOpen() {
        ImportBatchView retrying = uploadCsv("r1.csv", HEADER + "\n" + line(cpf(71), "Ana", "R-71", "10,00", null) + "\n",
                "IMPORT");
        ImportBatchView running = uploadCsv("r2.csv", HEADER + "\n" + line(cpf(72), "Bia", "R-72", "10,00", null) + "\n",
                "IMPORT");
        ImportBatchView laterSlice = uploadCsv("r3.csv", HEADER + "\n" + line(cpf(73), "Caio", "R-73", "10,00", null)
                + "\n", "IMPORT");
        // aguardando nova tentativa (backoff): pendente com execução no futuro
        jobState(retrying.id(), "PENDING", "run_at = now() + interval '20 minutes', attempts = 3");
        jobState(running.id(), "RUNNING", "attempts = 1, started_at = now()");
        jobState(laterSlice.id(), "PENDING", "dedup_key = 'batch:' || (payload ->> 'batchId') || ':3'");
        for (ImportBatchView b : List.of(retrying, running, laterSlice)) {
            idleFor(b.id(), Duration.ofHours(3));
        }

        assertThat(IngestionTestHooks.runStalledBatchSweep(context, tenant)).isZero();
        assertThat(batch(retrying.id()).status()).isEqualTo("RECEIVED");
        assertThat(batch(running.id()).status()).isEqualTo("RECEIVED");
        assertThat(batch(laterSlice.id()).status()).isEqualTo("RECEIVED");
    }

    /**
     * Falha permanente do job (arquivo descartado): o lote é encerrado como falho numa transação própria, mesmo com a
     * transação do job desfeita pela falha que sobe.
     */
    @Test
    void permanentJobFailureClosesTheBatch() {
        ImportBatchView b = uploadCsv("p1.csv", HEADER + "\n" + line(cpf(81), "Davi", "P-81", "10,00", null) + "\n",
                "IMPORT");
        assertThat(system(() -> jdbcTemplate.update("update ingestion.import_batch set file_key = null, file_deleted_at = now() where id = ?",
                b.id()))).isEqualTo(1);

        assertThatThrownBy(this::runJobs).isInstanceOf(PermanentJobFailure.class);

        assertThat(batch(b.id()).status()).isEqualTo("FAILED");
        assertThat(issues(b.id())).extracting(i -> i.code()).contains("import.processing_unavailable");
        assertThat(count("select count(*) from shared.audit_event where entity_id = ? and action = 'import_batch.failed' "
                + "and metadata ->> 'failureCode' = 'import.processing_unavailable'", b.id())).isEqualTo(1);
    }

    private void jobState(UUID batchId, String status, String extra) {
        assertThat(system(() -> jdbcTemplate.update("update shared.processing_job set status = '" + status + "', " + extra
                + " where tenant_id = ? and type = ? and payload ->> 'batchId' = ?", tenant, JOB_TYPE, batchId.toString())))
                .isEqualTo(1);
    }

    private void killJob(UUID batchId) {
        assertThat(system(() -> jdbcTemplate.update("update shared.processing_job set status = 'DEAD', finished_at = now() "
                + "where tenant_id = ? and type = ? and payload ->> 'batchId' = ?", tenant, JOB_TYPE, batchId.toString())))
                .isEqualTo(1);
    }

    private void idleFor(UUID batchId, Duration idle) {
        Timestamp at = Timestamp.from(Instant.now(clock).minus(idle));
        assertThat(system(() -> jdbcTemplate.update("update ingestion.import_batch set updated_at = ? where id = ?", at,
                batchId))).isEqualTo(1);
    }
}
