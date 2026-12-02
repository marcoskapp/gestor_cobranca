package br.com.gestorcobranca.ingestion.domain.repository;

import br.com.gestorcobranca.ingestion.domain.model.review.ImportReview;
import br.com.gestorcobranca.ingestion.domain.model.review.ReviewStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface ImportReviewRepository {

    ImportReview save(ImportReview review);

    /** Grava já (o descarte do arquivo confere por SQL direto se há conferência aberta). */
    ImportReview saveAndFlush(ImportReview review);

    Optional<ImportReview> findById(UUID id);

    Optional<ImportReview> findByIdForUpdate(UUID id);

    /**
     * Prévia corrente e credor sem carregar a conferência: quem altera a prévia confere o escopo e trava o lote antes
     * da conferência (a ordem do consumidor da anonimização e do encerramento; SEG-20261202-02, decisão 1629).
     */
    Optional<CurrentPreview> findCurrentPreview(UUID id);

    /** Projeção de {@link #findCurrentPreview}; o credor da conferência não muda. */
    interface CurrentPreview {
        UUID getBatchId();

        UUID getCreditorId();
    }

    /**
     * @param allowedCreditorIds credores visíveis ao ator; {@code null} = sem restrição
     */
    Page<ImportReview> search(Collection<UUID> allowedCreditorIds, Criteria criteria, Pageable pageable);

    /** Filtros opcionais. */
    record Criteria(UUID creditorId, UUID portfolioId, Collection<ReviewStatus> statuses) {
    }
}
