package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.model.pdf.PdfImport;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRepository;
import br.com.gestorcobranca.shared.domain.Guard;
import org.springframework.stereotype.Component;

/**
 * Arquivo retido (SEG-20261202-04, decisão 1791): enquanto algum lote espera a reconferência do titular anonimizado
 * (decisão 1626, marca {@code subject_recheck_pending_since} da decisão 1790), o conteúdo dele pode trazer a linha do
 * titular, que sai com o arquivo se a reconferência a achar. Até lá, nada entrega esse conteúdo: o download do lote, o
 * da prévia da mesma conferência e o dos lotes do credor com o mesmo conteúdo, e o PDF de origem da conferência
 * (arquivo, imagem das páginas e títulos lidos).
 *
 * <p>A retenção é do conteúdo, não do lote: o lote encerrado na emergência nasce da prévia da conferência com o mesmo
 * arquivo, e o reenvio grava outra chave com o mesmo conteúdo (decisão 1496). Reprocessar e conferir a partir do lote
 * continuam liberados: recusam a linha no bloco e estendem o bloqueio. {@code PdfImportService#saveTemplate} lê o PDF
 * retido, mas devolve só o mapa (sem valor lido).
 */
@Component
class ImportFileHold {

    static final String BATCH_FILE_ON_HOLD = "import_batch.file_on_hold";
    static final String PDF_FILE_ON_HOLD = "pdf_import.file_on_hold";

    private final ImportBatchRepository batches;

    ImportFileHold(ImportBatchRepository batches) {
        this.batches = batches;
    }

    /** O lote marcado, a prévia ou o lote da mesma conferência, ou lote do credor com o mesmo conteúdo. */
    boolean isOnHold(ImportBatch batch) {
        return batch.isSubjectRecheckPending() || batches.existsSubjectRecheckPendingForContent(batch.getCreditorId(),
                batch.getReviewId(), batch.getFileSha256());
    }

    /** PDF de origem: lote da conferência dele (ou do mesmo conteúdo de um deles) marcado. Só o aprovado tem conferência. */
    boolean isOnHold(PdfImport pdf) {
        return pdf.getReviewId() != null
                && batches.existsSubjectRecheckPendingForContent(pdf.getCreditorId(), pdf.getReviewId(), null);
    }

    void requireNotOnHold(ImportBatch batch) {
        Guard.requireState(!isOnHold(batch), BATCH_FILE_ON_HOLD,
                "O arquivo deste lote fica retido enquanto o sistema confere se ele traz um titular com dados "
                        + "eliminados (LGPD); tente de novo mais tarde");
    }

    void requireNotOnHold(PdfImport pdf) {
        Guard.requireState(!isOnHold(pdf), PDF_FILE_ON_HOLD,
                "O PDF desta importação fica retido enquanto o sistema confere se o lote traz um titular com dados "
                        + "eliminados (LGPD); tente de novo mais tarde");
    }
}
