package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.model.review.ImportReview;
import br.com.gestorcobranca.ingestion.domain.repository.ImportReviewRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.security.Actor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Fechamento pelo sistema da conferência de um lote bloqueado por titular anonimizado (decisões 1469, 1496 e 1628): o
 * consumidor da anonimização, o encerramento do lote e o bloqueio estendido ao lote do mesmo conteúdo passam por aqui.
 * A conferência aberta ({@code OPEN} ou {@code AWAITING_APPROVAL}) segura a remoção pendente e a retenção do arquivo
 * ({@code JdbcImportFileRetentionStore}); a da importação já está efetivada e não muda. Na transação do chamador, com
 * o lote já travado.
 */
@Component
class BlockedReviewCloser {

    private final ImportReviewRepository reviews;
    private final AuditTrail auditTrail;

    BlockedReviewCloser(ImportReviewRepository reviews, AuditTrail auditTrail) {
        this.reviews = reviews;
        this.auditTrail = auditTrail;
    }

    /** @return a conferência cancelada agora, ou nula se o lote não tinha conferência aberta */
    UUID close(ImportBatch batch, Instant now, String reason) {
        if (batch.getReviewId() == null) {
            return null;
        }
        ImportReview review = reviews.findByIdForUpdate(batch.getReviewId()).orElse(null);
        if (review == null || review.getStatus().isTerminal()) {
            return null;
        }
        String previous = review.getStatus().name();
        review.cancel(Actor.SYSTEM_ID, now, ImportBatch.SUBJECT_BLOCK_REASON);
        // o descarte do arquivo confere por SQL direto se há conferência aberta: grava o cancelamento antes
        reviews.saveAndFlush(review);
        auditTrail.record(AuditEntry.of("import_review.closed_by_system", ImportReviewService.RESOURCE, review.getId())
                .creditor(review.getCreditorId())
                .change("status", previous, review.getStatus().name())
                .meta("batchId", batch.getId())
                .reason(reason));
        return review.getId();
    }
}
