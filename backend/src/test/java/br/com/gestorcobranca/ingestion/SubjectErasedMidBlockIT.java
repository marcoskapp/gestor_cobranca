package br.com.gestorcobranca.ingestion;

import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases;
import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases.OpenRequestCommand;
import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort.ComponentAmounts;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort.PaymentApplication;
import br.com.gestorcobranca.ingestion.application.port.in.ImportBatchUseCases.ImportBatchView;
import br.com.gestorcobranca.ingestion.application.port.in.ImportBatchUseCases.ImportIssueView;
import br.com.gestorcobranca.ingestion.application.service.IngestionTestHooks;
import br.com.gestorcobranca.shared.domain.Ids;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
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
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private record Imported(UUID batchId, UUID debtorId, UUID titleId) {
    }
}
