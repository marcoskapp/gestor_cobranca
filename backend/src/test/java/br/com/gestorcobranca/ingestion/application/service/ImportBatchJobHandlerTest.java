package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.jobs.JobContext;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.jobs.PermanentJobFailure;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Falha permanente do processamento não deixa o lote em andamento sem job (SEG-20261202-05, decisão 1627). */
class ImportBatchJobHandlerTest {

    private final ImportBatchProcessor processor = mock(ImportBatchProcessor.class);
    private final ImportBatchJobHandler handler = new ImportBatchJobHandler(processor, mock(JobQueue.class));
    private final UUID batchId = UUID.randomUUID();
    private final JobContext context = new JobContext(UUID.randomUUID(), UUID.randomUUID(), ImportBatchJobHandler.TYPE, 1);

    @Test
    void permanentFailureClosesTheBatchAsFailedAndStillFailsTheJob() {
        PermanentJobFailure failure = new PermanentJobFailure("Arquivo do lote descartado pela política de retenção");
        when(processor.runSlice(batchId)).thenThrow(failure);

        assertThatThrownBy(() -> handler.handle(context, new ImportBatchJobHandler.Payload(batchId, 0))).isSameAs(failure);
        verify(processor).fail(eq(batchId), eq("import.processing_unavailable"), anyString());
    }

    @Test
    void failureToCloseIsAttachedToThePermanentFailure() {
        PermanentJobFailure failure = new PermanentJobFailure("Layout do lote não encontrado");
        ResourceNotFoundException missing = ResourceNotFoundException.of("import_batch", batchId);
        when(processor.runSlice(batchId)).thenThrow(failure);
        when(processor.fail(eq(batchId), anyString(), anyString())).thenThrow(missing);

        assertThatThrownBy(() -> handler.handle(context, new ImportBatchJobHandler.Payload(batchId, 0))).isSameAs(failure);
        assertThat(failure.getSuppressed()).containsExactly(missing);
    }

    @Test
    void sliceKeysShareThePrefixUsedByTheSweep() {
        assertThat(ImportBatchJobHandler.deduplicationKey(batchId, 7))
                .startsWith(ImportBatchJobHandler.deduplicationKeyPrefix(batchId)).endsWith(":7");
    }
}
