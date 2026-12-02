package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.model.review.ImportReview;
import br.com.gestorcobranca.ingestion.domain.model.review.ReviewStatus;
import br.com.gestorcobranca.ingestion.domain.repository.ImportReviewRepository;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.security.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Fechamento pelo sistema da conferência de lote bloqueado (SEG-20261202-06, decisão 1628). */
class BlockedReviewCloserTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");

    private final ImportReviewRepository reviews = mock(ImportReviewRepository.class);
    private final AuditTrail audit = mock(AuditTrail.class);
    private final BlockedReviewCloser closer = new BlockedReviewCloser(reviews, audit);

    @Test
    void batchWithoutReviewIsIgnored() {
        assertThat(closer.close(batch(null), NOW, "motivo")).isNull();
        verifyNoInteractions(reviews, audit);
    }

    @Test
    void missingReviewIsIgnored() {
        UUID reviewId = UUID.randomUUID();
        when(reviews.findByIdForUpdate(reviewId)).thenReturn(Optional.empty());
        assertThat(closer.close(batch(reviewId), NOW, "motivo")).isNull();
        verifyNoInteractions(audit);
    }

    /** Inclui a conferência efetivada do lote de importação, que o encerramento agora também passa aqui. */
    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"COMMITTED", "REJECTED", "CANCELLED"})
    void terminalReviewIsNotTouched(ReviewStatus status) {
        UUID reviewId = UUID.randomUUID();
        ImportReview review = mock(ImportReview.class);
        when(review.getStatus()).thenReturn(status);
        when(reviews.findByIdForUpdate(reviewId)).thenReturn(Optional.of(review));

        assertThat(closer.close(batch(reviewId), NOW, "motivo")).isNull();
        verify(review, never()).cancel(any(), any(), any());
        verify(reviews, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @ParameterizedTest
    @EnumSource(value = ReviewStatus.class, names = {"OPEN", "AWAITING_APPROVAL"})
    void openReviewIsCancelledBySystemFlushedAndAudited(ReviewStatus status) {
        UUID reviewId = UUID.randomUUID();
        ImportReview review = mock(ImportReview.class);
        when(review.getId()).thenReturn(reviewId);
        when(review.getStatus()).thenReturn(status, ReviewStatus.CANCELLED);
        when(reviews.findByIdForUpdate(reviewId)).thenReturn(Optional.of(review));

        assertThat(closer.close(batch(reviewId), NOW, "motivo")).isEqualTo(reviewId);
        verify(review).cancel(Actor.SYSTEM_ID, NOW, ImportBatch.SUBJECT_BLOCK_REASON);
        verify(reviews).saveAndFlush(review);
        verify(audit).record(any());
    }

    private static ImportBatch batch(UUID reviewId) {
        ImportBatch b = mock(ImportBatch.class);
        when(b.getReviewId()).thenReturn(reviewId);
        when(b.getId()).thenReturn(UUID.randomUUID());
        return b;
    }
}
