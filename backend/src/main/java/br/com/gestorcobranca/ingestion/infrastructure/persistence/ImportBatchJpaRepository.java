package br.com.gestorcobranca.ingestion.infrastructure.persistence;

import java.util.List;

import br.com.gestorcobranca.shared.paging.ChangeQuery;
import br.com.gestorcobranca.shared.paging.ChangeSpecifications;

import br.com.gestorcobranca.ingestion.domain.model.FileRequest;
import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRepository;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRepository.BlockedFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

interface ImportBatchJpaRepository extends JpaRepository<ImportBatch, UUID>, JpaSpecificationExecutor<ImportBatch>,
        ImportBatchRepository {

    @Override
    @Query("""
            select b.id from ImportBatch b
            where b.status in (br.com.gestorcobranca.ingestion.domain.model.ImportBatchStatus.RECEIVED,
                               br.com.gestorcobranca.ingestion.domain.model.ImportBatchStatus.VALIDATING,
                               br.com.gestorcobranca.ingestion.domain.model.ImportBatchStatus.PROCESSING)
              and b.updatedAt < :before
            order by b.updatedAt
            """)
    List<UUID> findIdsOpenNotUpdatedSince(java.time.Instant before, org.springframework.data.domain.Limit limit);

    @Override
    @Query("""
            select b.id from ImportBatch b
            where b.subjectRecheckPendingSince < :before
            order by b.subjectRecheckPendingSince
            """)
    List<UUID> findIdsSubjectRecheckPendingSince(java.time.Instant before, org.springframework.data.domain.Limit limit);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ImportBatch b where b.id = :id")
    Optional<ImportBatch> findByIdForUpdate(@Param("id") UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ImportBatch b where b.id in :ids order by b.id")
    List<ImportBatch> findAllByIdInForUpdate(@Param("ids") Collection<UUID> ids);

    @Override
    @Query("""
            select count(b) > 0 from ImportBatch b
            where b.subjectRecheckPendingSince is not null and b.creditorId = :creditorId
              and (b.reviewId = :reviewId or b.fileSha256 = :fileSha256
                   or b.fileSha256 in (select r.fileSha256 from ImportBatch r where r.reviewId = :reviewId))
            """)
    boolean existsSubjectRecheckPendingForContent(@Param("creditorId") UUID creditorId, @Param("reviewId") UUID reviewId,
                                                  @Param("fileSha256") String fileSha256);

    @Override
    boolean existsByCreditorIdAndFileSha256AndBlockedReasonIsNotNull(UUID creditorId, String fileSha256);

    @Override
    default List<ImportBatch> findChanges(UUID creditorId, ChangeQuery query) {
        return findAll(ChangeSpecifications.<ImportBatch>window(query, List.of(creditorId)), ChangeSpecifications.page(query))
                .getContent();
    }

    @Override
    default Page<ImportBatch> search(Collection<UUID> allowedCreditorIds, Criteria criteria, Pageable pageable) {
        Specification<ImportBatch> spec = Specification.unrestricted();
        if (allowedCreditorIds != null) {
            spec = spec.and((root, query, cb) -> allowedCreditorIds.isEmpty()
                    ? cb.disjunction() : root.get("creditorId").in(allowedCreditorIds));
        }
        if (criteria.creditorId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("creditorId"), criteria.creditorId()));
        }
        if (criteria.portfolioId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("portfolioId"), criteria.portfolioId()));
        }
        if (criteria.status() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), criteria.status()));
        }
        if (criteria.source() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("source"), criteria.source()));
        }
        if (criteria.createdFrom() != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), criteria.createdFrom()));
        }
        if (criteria.blocked() != null) {
            spec = spec.and((root, query, cb) -> cb.isNotNull(root.get("blockedReason")));
            if (criteria.blocked() != BlockedFilter.ALL) {
                spec = spec.and((root, query, cb) -> {
                    var sub = query.subquery(Integer.class);
                    var request = sub.from(FileRequest.class);
                    sub.select(cb.literal(1)).where(cb.equal(request.get("batchId"), root.get("id")));
                    return criteria.blocked() == BlockedFilter.REQUESTED ? cb.exists(sub) : cb.not(cb.exists(sub));
                });
            }
        }
        if (criteria.createdTo() != null) {
            spec = spec.and((root, query, cb) -> cb.lessThan(root.get("createdAt"), criteria.createdTo()));
        }
        return findAll(spec, pageable);
    }
}
