package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.shared.jobs.JobContext;
import br.com.gestorcobranca.shared.jobs.JobHandler;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Job de uso único (SEG-20261202-03, decisão 1626): o lote foi encerrado como falho sem a reconferência do titular
 * anonimizado, porque ela falhou junto com a última tentativa do processamento; reconfere o lote já encerrado, com ele
 * travado, e, se achar linha do titular, bloqueia e deixa a remoção do arquivo pendente. Idempotente: as linhas já no
 * registro de bloqueio não entram de novo. A falha sobe e a fila tenta de novo; esgotada, o job vai para os mortos
 * (alarme dos jobs).
 */
@Component
class SubjectRecheckJobHandler implements JobHandler<SubjectRecheckJobHandler.Payload> {

    static final String TYPE = "ingestion.subject-recheck";

    private final ImportBatchProcessor processor;

    SubjectRecheckJobHandler(ImportBatchProcessor processor) {
        this.processor = processor;
    }

    record Payload(UUID batchId) {
    }

    static String deduplicationKey(UUID batchId) {
        return "subject-recheck:" + batchId;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<Payload> payloadType() {
        return Payload.class;
    }

    /** O processador abre as próprias transações, curtas, com o lote travado. */
    @Override
    public boolean transactional() {
        return false;
    }

    @Override
    public void handle(JobContext context, Payload payload) {
        processor.recheckClosed(payload.batchId());
    }
}
