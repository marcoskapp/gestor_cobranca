package br.com.gestorcobranca.ingestion;

import br.com.gestorcobranca.ingestion.application.port.in.ImportBatchUseCases.ImportBatchView;
import br.com.gestorcobranca.ingestion.application.port.in.ImportReviewUseCases;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Ids;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SEG-20261202-02 (decisão 1629): a ação do usuário sobre o lote ou a prévia trava o lote antes de ler — e a conferência
 * depois dele, como o consumidor da anonimização e o encerramento. Com o sistema gravando o lote (aqui, uma transação
 * que trava o lote, marca o bloqueio e, na prévia, também grava a conferência), a ação espera e segue sobre o estado já
 * gravado, em vez de esbarrar na versão (409).
 */
class UserActionDuringBlockIT extends IngestionTestSupport {

    @Autowired
    ImportReviewUseCases reviews;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Test
    void cancelOfBatchInProgressWaitsForTheSystemAndKeepsTheBlock() throws Exception {
        ImportBatchView uploaded = uploadCsv("c1.csv", HEADER + "\n" + line(cpf(51), "Sara", "R-51", "30,00", null)
                + "\n", "IMPORT");
        UUID batchId = uploaded.id();
        // em importação (o job fica de lado no teste)
        system(() -> jdbcTemplate.update("update shared.processing_job set status = 'DONE' where tenant_id = ? "
                + "and payload::text like ?", tenant, "%" + batchId + "%"));
        system(() -> jdbcTemplate.update("update ingestion.import_batch set status = 'PROCESSING', total_rows = 1, "
                + "started_at = now() where id = ?", batchId));

        ImportBatchView cancelled = whileTheSystemHoldsTheBatch(batchId, () -> markBlocked(batchId),
                () -> asImporterOf(creditorA, () -> batches.cancel(batchId, "Arquivo errado")));

        assertThat(cancelled.status()).isEqualTo("PROCESSING");
        assertThat(count("select count(*) from ingestion.import_batch where id = ? and cancel_requested_at is not null "
                + "and blocked_reason = 'SUBJECT_ANONYMIZED'", batchId)).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? "
                + "and action = 'import_batch.cancel_requested' and entity_id = ?", tenant, batchId)).isEqualTo(1);
    }

    @Test
    void cancelOfReviewWaitsForTheSystemOnThePreviewAndThenOnTheReview() throws Exception {
        UUID reviewId = validatedReview(52, "Tito");
        UUID preview = currentPreview(reviewId);

        var cancelled = whileTheSystemHoldsTheBatch(preview, () -> {
            markBlocked(preview);
            jdbcTemplate.update("update ingestion.import_review set version = version + 1 where id = ?", reviewId);
        }, () -> asImporterOf(creditorA, () -> reviews.cancel(reviewId, "Arquivo trocado")));

        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(count("select count(*) from ingestion.import_batch where id = ? "
                + "and blocked_reason = 'SUBJECT_ANONYMIZED'", preview)).isEqualTo(1);
    }

    /** O sistema cancelou a conferência enquanto o usuário esperava: a ação lê o estado gravado e recusa pela regra. */
    @Test
    void cancelOfReviewAlreadyClosedBySystemIsRefusedByTheRuleNotByTheVersion() {
        UUID reviewId = validatedReview(53, "Uma");
        UUID preview = currentPreview(reviewId);

        assertThatThrownBy(() -> whileTheSystemHoldsTheBatch(preview, () -> {
            markBlocked(preview);
            jdbcTemplate.update("update ingestion.import_review set status = 'CANCELLED', cancelled_at = now(), "
                    + "cancelled_by = ?, cancel_reason = 'Titular com dados eliminados', version = version + 1 "
                    + "where id = ?", Ids.newId(), reviewId);
        }, () -> asImporterOf(creditorA, () -> reviews.cancel(reviewId, "Arquivo trocado"))))
                .hasRootCauseInstanceOf(ConflictException.class)
                .rootCause().hasFieldOrPropertyWithValue("code", "import_review.not_cancellable");
    }

    /** Outra prévia entrou enquanto o usuário esperava a trava da anterior: 409, sem agir sobre a prévia errada. */
    @Test
    void reviewCommandOnAPreviewReplacedMeanwhileIsRefusedAsOutdated() {
        UUID reviewId = validatedReview(54, "Vera");
        UUID preview = currentPreview(reviewId);
        UUID other = uploadCsv("outra.csv", HEADER + "\n" + line(cpf(55), "Davi", "R-55", "9,00", null) + "\n",
                "VALIDATE_ONLY").id();

        assertThatThrownBy(() -> whileTheSystemHoldsTheBatch(preview, () -> jdbcTemplate.update(
                "update ingestion.import_review set current_batch_id = ?, version = version + 1 where id = ?", other,
                reviewId), () -> asImporterOf(creditorA, () -> reviews.cancel(reviewId, "Arquivo trocado"))))
                .hasRootCauseInstanceOf(ConflictException.class)
                .rootCause().hasFieldOrPropertyWithValue("code", "import_review.preview_outdated");
        assertThat(asImporterOf(creditorA, () -> reviews.get(reviewId)).status()).isEqualTo("OPEN");
    }

    private UUID validatedReview(int seed, String name) {
        String csv = HEADER + "\n" + line(cpf(seed), name, "R-" + seed, "45,00", null) + "\n";
        byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
        var review = asImporterOf(creditorA, () -> reviews.start(new ImportReviewUseCases.StartReviewCommand(portfolioA,
                null, "conferencia-" + seed + ".csv", "text/csv", bytes.length, () -> new ByteArrayInputStream(bytes))));
        runJobs();
        assertThat(batch(currentPreview(review.id())).status()).isEqualTo("VALIDATED");
        return review.id();
    }

    private UUID currentPreview(UUID reviewId) {
        return system(() -> jdbcTemplate.queryForObject("select current_batch_id from ingestion.import_review "
                + "where id = ?", UUID.class, reviewId));
    }

    private void markBlocked(UUID batchId) {
        jdbcTemplate.update("update ingestion.import_batch set blocked_reason = 'SUBJECT_ANONYMIZED', "
                + "blocked_at = now(), version = version + 1 where id = ?", batchId);
    }

    /**
     * Uma transação do sistema trava o lote, faz as gravações dadas (sempre lote antes de conferência) e só confirma
     * depois que a ação do usuário ficou esperando por ela.
     */
    private <T> T whileTheSystemHoldsTheBatch(UUID batchId, Runnable systemWrites, java.util.function.Supplier<T> action)
            throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        AtomicReference<Integer> holderPid = new AtomicReference<>();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> system = pool.submit(() -> system(() -> tx.execute(status -> {
                jdbcTemplate.queryForObject("select id from ingestion.import_batch where id = ? for update", UUID.class,
                        batchId);
                systemWrites.run();
                holderPid.set(jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class));
                locked.countDown();
                await(release);
                return null;
            })));
            assertThat(locked.await(20, TimeUnit.SECONDS)).isTrue();
            Future<T> user = pool.submit(action::get);
            awaitBlockedBy(holderPid.get());
            assertThat(user.isDone()).as("a ação do usuário espera o sistema").isFalse();
            release.countDown();
            system.get(20, TimeUnit.SECONDS);
            return user.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private void awaitBlockedBy(int holderPid) {
        long deadline = System.currentTimeMillis() + 15_000;
        while (jdbcTemplate.queryForObject("select count(*) from pg_stat_activity where ? = any(pg_blocking_pids(pid))",
                Long.class, holderPid) == 0) {
            assertThat(System.currentTimeMillis()).as("espera na trava de %s", holderPid).isLessThan(deadline);
            sleep(20);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
