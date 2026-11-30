package br.com.gestorcobranca.ingestion;

import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases;
import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases.OpenRequestCommand;
import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ReportedTitle;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort.ComponentAmounts;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort.PaymentApplication;
import br.com.gestorcobranca.ingestion.application.port.in.ImportBatchUseCases.ImportBatchView;
import br.com.gestorcobranca.ingestion.application.port.in.ImportBatchUseCases.ImportIssueView;
import br.com.gestorcobranca.ingestion.application.service.IngestionTestHooks;
import br.com.gestorcobranca.ingestion.domain.model.ParsedRow;
import br.com.gestorcobranca.ingestion.domain.model.TitleSituation;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * Titular eliminado no meio do bloco da carga: depois das consultas do bloco (identificadores do titular anonimizado e
 * documentos de titular eliminado a pedido) e antes da gravação das linhas. O {@code RowWriter} e o debt conferem de novo
 * e o processamento trata a recusa que volta deles (SEG-20261127-01):
 * <ul>
 *   <li>titular eliminado com título conservado (linha "pago", defesa do K07; decisões 1470 e 1496): a linha vira
 *   linha do titular e o lote fica bloqueado, ligado ao aviso ao credor, com o arquivo removido no fim;</li>
 *   <li>titular eliminado a pedido (decisões 1471, 1498 e 1601): recusa neutra só da linha, sem bloqueio do lote.</li>
 * </ul>
 * A eliminação roda noutra thread, com commit próprio, logo depois da última consulta do bloco. O espião sobe um
 * contexto Spring próprio: outros ITs de corrida no bloco devem ficar nesta classe, para dividi-lo.
 */
class SubjectErasedMidBlockIT extends IngestionTestSupport {

    @MockitoSpyBean
    AnonymizedSubjectQueries anonymizedSubjects;

    @Autowired
    DebtLedgerPort ledger;

    @Autowired
    DataSubjectRequestUseCases requests;

    @Autowired
    ApplicationContext context;

    @Autowired
    DebtIngestionPort ingestion;

    /** Eliminação a rodar uma vez, depois da consulta de titular eliminado a pedido do próximo bloco. */
    private final AtomicReference<Runnable> afterBlockQueries = new AtomicReference<>();
    /** Eliminação concluída (com commit) no meio do bloco; a falha, se houver, para o diagnóstico. */
    private final AtomicBoolean erasureDone = new AtomicBoolean();
    private final AtomicReference<Throwable> erasureFailure = new AtomicReference<>();

    @Test
    void anonymizedMidBlockThePaidRowBlocksTheBatchThroughTheWriterRefusal() {
        Imported lia = importAndPay(cpf(31), "Lia", "R-31");
        UUID firstBatch = lia.batchId();
        armBlockQueries(() -> {
            eraseOnRequest(lia.debtorId(), "Lia");
            // o consumidor do ingestion (assíncrono) termina antes: só o processamento pode bloquear o lote novo
            awaitCount("select count(*) from ingestion.import_subject_block where batch_id = ?", firstBatch);
        });

        ImportBatchView batch = uploadCsv("k31-2.csv", HEADER + "\n" + line(cpf(31), "Lia", "R-31", "90,00", "PAGO")
                + "\n" + line(cpf(32), "Rui", "R-32", "50,00", null) + "\n", "IMPORT");
        runJobs();

        assertErasedMidBlock();
        assertThat(batch(batch.id()).status()).isEqualTo("COMPLETED_WITH_ERRORS");
        assertThat(issues(batch.id())).filteredOn(i -> "ERROR".equals(i.severity()))
                .extracting(ImportIssueView::rowNumber, ImportIssueView::code)
                .containsExactly(tuple(2L, DebtIngestionPort.SUBJECT_ANONYMIZED));
        // a outra pessoa entra; a linha do titular não liga o título conservado ao lote
        assertThat(count("select count(*) from ingestion.import_batch_row where batch_id = ? and title_id is not null",
                batch.id())).isEqualTo(1);
        assertThat(count("select count(*) from ingestion.import_batch_row where title_id = ?", lia.titleId()))
                .isEqualTo(1);
        // lote bloqueado pela linha que voltou recusada da gravação (decisão 1496)
        assertThat(count("select count(*) from ingestion.import_batch where id = ? "
                + "and blocked_reason = 'SUBJECT_ANONYMIZED'", batch.id())).isEqualTo(1);
        assertThat(system(() -> jdbcTemplate.queryForList("select b.effect, b.lines, "
                + "l.row_number, l.matched_by from ingestion.import_subject_block b "
                + "join ingestion.import_subject_block_line l on l.block_id = b.id where b.batch_id = ?", batch.id())))
                .singleElement().satisfies(r -> {
                    assertThat(r.get("effect")).isEqualTo("FOUND_IN_LOAD");
                    assertThat(r.get("lines")).isEqualTo(1);
                    assertThat(r.get("row_number")).isEqualTo(2L);
                    assertThat(r.get("matched_by")).isEqualTo("TITLE_REFERENCE");
                });
        // o bloqueio aponta para o aviso ao credor aberto pela eliminação (evidência do pedido de novo arquivo, decisão 1623)
        UUID notice = system(() -> jdbcTemplate.queryForObject("select id from compliance.creditor_erasure_notice "
                + "where debtor_id = ? and creditor_id = ?", UUID.class, lia.debtorId(), creditorA));
        assertThat(count("select count(*) from ingestion.import_subject_block where batch_id = ? and notice_id = ?",
                batch.id(), notice)).isEqualTo(1);
        // o arquivo sai no fim: o encerramento do lote enfileira a remoção
        assertThat(count("select count(*) from shared.processing_job where tenant_id = ? "
                + "and type = 'ingestion.pending-erasure'", tenant)).isGreaterThanOrEqualTo(1);
        IngestionTestHooks.runPendingErasureJob(context, tenant, batch.id());
        assertThat(count("select count(*) from ingestion.import_batch where id = ? and file_key is null", batch.id()))
                .isEqualTo(1);
        assertThat(system(() -> jdbcTemplate.queryForObject("select status from debt.debt_title where id = ?",
                String.class, lia.titleId()))).isEqualTo("SETTLED");
    }

    @Test
    void erasedOnRequestMidBlockTheRowIsRefusedNeutrallyWithoutBlockingTheBatch() {
        Imported mia = importAndPay(cpf(33), "Mia", "R-33");
        armBlockQueries(() -> eraseOnRequest(mia.debtorId(), "Mia"));
        long debtorsBefore = count("select count(*) from debt.debtor");

        // título novo da titular (não é recusado pelos identificadores) e outra pessoa
        ImportBatchView batch = uploadCsv("k33-2.csv", HEADER + "\n" + line(cpf(33), "Mia", "N-33", "40,00", null)
                + "\n" + line(cpf(34), "Sol", "R-34", "60,00", null) + "\n", "IMPORT");
        runJobs();

        assertErasedMidBlock();
        assertThat(batch(batch.id()).status()).isEqualTo("COMPLETED_WITH_ERRORS");
        // a criação do devedor confere de novo (decisão 1601): recusa neutra, que não cita eliminação (decisão 1498)
        assertThat(issues(batch.id())).filteredOn(i -> "ERROR".equals(i.severity())).singleElement()
                .satisfies(i -> {
                    assertThat(i.rowNumber()).isEqualTo(2L);
                    assertThat(i.code()).isEqualTo(DebtIngestionPort.SUBJECT_NOT_ACCEPTED);
                    assertThat(i.message()).isEqualTo(DebtIngestionPort.subjectNotAcceptedMessage())
                            .doesNotContainIgnoringCase("elimina");
                });
        assertThat(count("select count(*) from debt.debtor")).isEqualTo(debtorsBefore + 1);
        // sem bloqueio, sem bloqueio do titular e com o arquivo mantido: ao credor não se diz que a pessoa pediu eliminação
        assertThat(count("select count(*) from ingestion.import_batch where id = ? and blocked_reason is null "
                + "and file_key is not null", batch.id())).isEqualTo(1);
        assertThat(count("select count(*) from ingestion.import_subject_block where batch_id = ?", batch.id())).isZero();
    }

    /**
     * SEG-20261127-02 (decisão 1624), eliminação primeiro: a linha "pago" do título conservado espera a eliminação em
     * andamento (trava compartilhada do devedor) e, depois do commit dela, é recusada — sem ficar como "skipped" ligada
     * ao título num lote que o ingestion já não procuraria.
     */
    @Test
    void paidRowWaitsForTheErasureInProgressAndIsRefusedAfterIt() throws Exception {
        Imported ana = importAndPay(cpf(35), "Ana", "R-35");
        ImportBatchView batch = uploadCsv("k35-2.csv", HEADER + "\n" + line(cpf(36), "Bia", "R-36", "10,00", null)
                + "\n", "IMPORT");
        ParsedRow paid = new ParsedRow(2, Document.parse(cpf(35)), "Ana", null, List.of(), null, "R-35", 1,
                LocalDate.of(2026, 3, 10), new BigDecimal("90.00"), null, null, TitleSituation.PAID, null, null, null);
        AtomicReference<Integer> holderPid = new AtomicReference<>();
        CountDownLatch erased = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // a eliminação fica aberta (sem commit), com o devedor travado, até o sinal
            Future<?> erasure = pool.submit(() -> system(() -> {
                var opened = requests.open(new OpenRequestCommand("ANONYMIZATION", "PHONE", "Ana", null, null,
                        "Pedido do titular", null));
                requests.verifyIdentity(opened.id(), ana.debtorId());
                requests.start(opened.id(), null);
                requests.execute(opened.id());
                holderPid.set(backendPid());
                erased.countDown();
                await(release);
                return null;
            }));
            assertThat(erased.await(20, TimeUnit.SECONDS)).isTrue();
            Future<List<String>> write = pool.submit(() -> asImporterOf(creditorA,
                    () -> IngestionTestHooks.writeRow(context, batch.id(), creditorA, portfolioA, paid)));
            awaitBlockedBy(holderPid.get());
            assertThat(write.isDone()).as("a linha espera a eliminação").isFalse();
            release.countDown();
            erasure.get(20, TimeUnit.SECONDS);
            assertThat(write.get(20, TimeUnit.SECONDS)).containsExactly(DebtIngestionPort.SUBJECT_ANONYMIZED);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from ingestion.import_batch_row where batch_id = ?", batch.id())).isZero();
        assertThat(count("select count(*) from ingestion.import_batch_row where title_id = ?", ana.titleId()))
                .isEqualTo(1);
        assertThat(system(() -> jdbcTemplate.queryForObject("select status from debt.debt_title where id = ?",
                String.class, ana.titleId()))).isEqualTo("SETTLED");
    }

    /**
     * SEG-20261127-02 (decisão 1624), linha primeiro: enquanto a transação da linha segura a trava do devedor, a
     * eliminação espera e só confirma depois da linha (o consumidor do ingestion roda depois do commit da eliminação e
     * acha a linha já gravada — aqui só a espera é conferida). Título inexistente, de outro credor ou de credor fora do
     * escopo é recusado antes da trava.
     */
    @Test
    void erasureWaitsForTheRowHoldingTheHolderLock() throws Exception {
        Imported caio = importAndPay(cpf(37), "Caio", "R-37");
        assertThatThrownBy(() -> asImporterOf(creditorA, () -> ingestion.lockReportedTitle(creditorA, Ids.newId())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> asImporterOf(creditorA, () -> ingestion.lockReportedTitle(creditorB, caio.titleId())))
                .isInstanceOf(ScopeAccessDeniedException.class);
        // importador de B com o próprio credor e o título de A: não encontrado, sem ler o status nem travar o devedor
        assertThatThrownBy(() -> asImporterOf(creditorB, () -> ingestion.lockReportedTitle(creditorB, caio.titleId())))
                .isInstanceOf(ResourceNotFoundException.class);
        AtomicReference<Integer> holderPid = new AtomicReference<>();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // a transação da linha (como a do RowWriter) trava o devedor e fica aberta até o sinal
            Future<ReportedTitle> row = pool.submit(() -> asImporterOf(creditorA, () -> {
                ReportedTitle reported = ingestion.lockReportedTitle(creditorA, caio.titleId());
                holderPid.set(backendPid());
                locked.countDown();
                await(release);
                return reported;
            }));
            assertThat(locked.await(20, TimeUnit.SECONDS)).isTrue();
            Future<?> erasure = pool.submit(() -> eraseOnRequest(caio.debtorId(), "Caio"));
            awaitBlockedBy(holderPid.get());
            assertThat(erasure.isDone()).as("a eliminação espera a linha").isFalse();
            release.countDown();
            assertThat(row.get(20, TimeUnit.SECONDS).status()).isEqualTo("SETTLED");
            erasure.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(system(() -> jdbcTemplate.queryForObject("select status from debt.debtor where id = ?",
                String.class, caio.debtorId()))).isEqualTo("ANONYMIZED");
    }

    /** Sessão PostgreSQL da transação corrente (a que segura a trava). */
    private int backendPid() {
        return jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
    }

    /** Espera alguma sessão ficar bloqueada pela sessão {@code holderPid}, sem contar esperas de outras transações. */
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

    /** Arma a eliminação para depois da última consulta do próximo bloco; roda noutra thread, com commit próprio. */
    private void armBlockQueries(Runnable erasure) {
        afterBlockQueries.set(erasure);
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            Runnable pending = afterBlockQueries.getAndSet(null);
            if (pending != null) {
                try {
                    CompletableFuture.runAsync(pending).get(30, TimeUnit.SECONDS);
                    erasureDone.set(true);
                } catch (Exception e) {
                    erasureFailure.set(e);
                    throw e;
                }
            }
            return result;
        }).when(anonymizedSubjects).erasedSubjectsAmong(any(), any(), any());
    }

    private void assertErasedMidBlock() {
        assertThat(erasureFailure.get()).as("falha da eliminação no meio do bloco").isNull();
        assertThat(erasureDone).as("eliminação concluída no meio do bloco").isTrue();
    }

    private Imported importAndPay(String document, String name, String externalId) {
        ImportBatchView first = uploadCsv(externalId + ".csv", HEADER + "\n" + line(document, name, externalId, "90,00",
                null) + "\n", "IMPORT");
        runJobs();
        UUID debtor = system(() -> jdbcTemplate.queryForObject("select debtor_id from ingestion.import_batch_row "
                + "where batch_id = ? and debtor_id is not null", UUID.class, first.id()));
        UUID title = system(() -> jdbcTemplate.queryForObject("select title_id from ingestion.import_batch_row "
                + "where batch_id = ?", UUID.class, first.id()));
        system(() -> ledger.applyPayment(new PaymentApplication(title, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("90.00")), Instant.now())));
        return new Imported(first.id(), debtor, title);
    }

    /** Pelo caminho real: pedido do titular → portão do compliance → anonimização. */
    private void eraseOnRequest(UUID debtorId, String name) {
        var executed = system(() -> {
            var opened = requests.open(new OpenRequestCommand("ANONYMIZATION", "PHONE", name, null, null,
                    "Pedido do titular", null));
            requests.verifyIdentity(opened.id(), debtorId);
            requests.start(opened.id(), null);
            return requests.execute(opened.id());
        });
        assertThat(executed.executedAt()).isNotNull();
    }

    private void awaitCount(String sql, Object... args) {
        long deadline = System.currentTimeMillis() + 15_000;
        while (count(sql, args) == 0) {
            assertThat(System.currentTimeMillis()).as(sql).isLessThan(deadline);
            sleep(50);
        }
    }

    private record Imported(UUID batchId, UUID debtorId, UUID titleId) {
    }
}
