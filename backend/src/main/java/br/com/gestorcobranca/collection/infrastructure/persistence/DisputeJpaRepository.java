package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.shared.paging.ChangeQuery;
import br.com.gestorcobranca.shared.paging.ChangeSpecifications;

import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.model.DebtorNoticeStatus;
import br.com.gestorcobranca.collection.domain.model.DisputeAdjustmentStatus;
import br.com.gestorcobranca.collection.domain.model.DisputeStatus;
import br.com.gestorcobranca.collection.domain.model.ProductReturnStatus;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeSearchCriteria;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

interface DisputeJpaRepository extends JpaRepository<Dispute, UUID>, JpaSpecificationExecutor<Dispute>,
        DisputeRepository, DisputeVersionLocking {

    @Override
    default Optional<Dispute> findLatestRejectedProductClaim(UUID creditorId, java.util.Collection<UUID> debtorIds,
                                                             java.time.Instant resolvedSince) {
        if (debtorIds == null || debtorIds.isEmpty()) {
            return Optional.empty();
        }
        return findFirstByCreditorIdAndDebtorIdInAndTypeAndOutcomeAndResolvedAtGreaterThanEqualOrderByResolvedAtDesc(
                creditorId, debtorIds, br.com.gestorcobranca.collection.domain.model.DisputeType.PRODUCT_OR_SERVICE,
                br.com.gestorcobranca.collection.domain.model.DisputeOutcome.REJECTED, resolvedSince);
    }

    Optional<Dispute> findFirstByCreditorIdAndDebtorIdInAndTypeAndOutcomeAndResolvedAtGreaterThanEqualOrderByResolvedAtDesc(
            UUID creditorId, java.util.Collection<UUID> debtorIds,
            br.com.gestorcobranca.collection.domain.model.DisputeType type,
            br.com.gestorcobranca.collection.domain.model.DisputeOutcome outcome, java.time.Instant resolvedSince);


    @Override
    @Query("select d from Dispute d where :titleId member of d.titleIds order by d.openedAt desc, d.id")
    List<Dispute> findByTitleId(UUID titleId);

    @Override
    @Query("""
            select case when count(d) > 0 then true else false end from Dispute d
             where d.caseId = :caseId and d.blocksCollection
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
            """)
    boolean existsBlockingByCaseId(UUID caseId);

    @Override
    default List<Dispute> findOverdueCandidates(LocalDate today, int limit) {
        return overdueCandidates(today, Limit.of(limit));
    }

    @Query("""
            select d from Dispute d
             where d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
               and d.overdue = false and d.responseDueDate < :today
             order by d.responseDueDate, d.id
            """)
    List<Dispute> overdueCandidates(LocalDate today, Limit limit);

    @Override
    default List<Dispute> findReturnOverdueCandidates(LocalDate today, int limit) {
        return returnOverdueCandidates(today, Limit.of(limit));
    }

    @Query("""
            select d from Dispute d
             where d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
               and d.productReturn.status = br.com.gestorcobranca.collection.domain.model.ProductReturnStatus.AWAITING
               and d.productReturn.overdue = false and d.productReturn.dueDate < :today
             order by d.productReturn.dueDate, d.id
            """)
    List<Dispute> returnOverdueCandidates(LocalDate today, Limit limit);

    @Override
    default List<Dispute> findChanges(UUID creditorId, ChangeQuery query) {
        return findAll(ChangeSpecifications.<Dispute>window(query, List.of(creditorId)), ChangeSpecifications.page(query))
                .getContent();
    }

    @Override
    default Page<Dispute> search(DisputeSearchCriteria c, Pageable pageable) {
        Specification<Dispute> spec = Specification.unrestricted();
        if (c.allowedCreditorIds() != null) {
            spec = spec.and((root, query, cb) -> c.allowedCreditorIds().isEmpty() ? cb.disjunction()
                    : root.get("creditorId").in(c.allowedCreditorIds()));
        }
        if (c.creditorId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("creditorId"), c.creditorId()));
        }
        if (c.debtorId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("debtorId"), c.debtorId()));
        }
        if (c.statuses() != null && !c.statuses().isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("status").in(c.statuses()));
        }
        if (c.types() != null && !c.types().isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("type").in(c.types()));
        }
        if (c.origins() != null && !c.origins().isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("origin").in(c.origins()));
        }
        if (c.assigneeId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("assigneeId"), c.assigneeId()));
        }
        if (c.unassigned()) {
            spec = spec.and((root, query, cb) -> cb.isNull(root.get("assigneeId")));
        }
        if (c.overdue() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("overdue"), c.overdue()));
        }
        if (c.dueUntil() != null) {
            spec = spec.and((root, query, cb) -> cb.or(cb.lessThanOrEqualTo(root.get("internalDueDate"), c.dueUntil()),
                    cb.lessThanOrEqualTo(root.get("responseDueDate"), c.dueUntil())));
        }
        if (c.awaitingCreditor() != null) {
            spec = spec.and((root, query, cb) -> c.awaitingCreditor() ? cb.isNotNull(root.get("awaitingCreditorSince"))
                    : cb.isNull(root.get("awaitingCreditorSince")));
        }
        if (c.noticePending()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("debtorNoticeStatus"), DebtorNoticeStatus.PENDING));
        }
        if (c.adjustmentPending()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("adjustmentStatus"), DisputeAdjustmentStatus.PENDING));
        }
        if (c.mailReplyPending()) {
            spec = spec.and((root, query, cb) -> {
                var sub = query.subquery(Integer.class);
                var reply = sub.from(br.com.gestorcobranca.collection.domain.model.DisputeMailReply.class);
                sub.select(cb.literal(1)).where(cb.equal(reply.get("disputeId"), root.get("id")),
                        cb.equal(reply.get("status"), br.com.gestorcobranca.collection.domain.model.MailReplyStatus.PENDING_CONFIRMATION));
                return cb.exists(sub);
            });
        }
        if (c.returnReportPending()) {
            // o mesmo filtro da pendência (JdbcCollectionPendingWorkQueries#returnReportsPending): declaração aberta
            // da espera atual, contestação aberta e ainda aguardando a devolução
            spec = spec.and((root, query, cb) -> {
                var sub = query.subquery(Integer.class);
                var report = sub.from(br.com.gestorcobranca.collection.domain.model.DisputeReturnReport.class);
                sub.select(cb.literal(1)).where(cb.equal(report.get("disputeId"), root.get("id")),
                        cb.equal(report.get("status"), br.com.gestorcobranca.collection.domain.model.ReturnReportStatus.OPEN),
                        cb.equal(report.get("returnDueDate"), root.get("productReturn").get("dueDate")));
                return cb.and(cb.exists(sub), root.get("status").in(DisputeStatus.OPEN, DisputeStatus.UNDER_REVIEW),
                        cb.equal(root.get("productReturn").get("status"), ProductReturnStatus.AWAITING));
            });
        }
        if (c.supervisionAsOf() != null) {
            // supervisão: sem responsável, prazo vencido, alegação de produto reincidente (decisão 1854) ou devolução
            // aguardada com prazo vencido (decisão 1862)
            spec = spec.and((root, query, cb) -> cb.or(cb.isNull(root.get("assigneeId")),
                    cb.lessThan(root.get("internalDueDate"), c.supervisionAsOf()),
                    cb.lessThan(root.get("responseDueDate"), c.supervisionAsOf()),
                    // reincidente só enquanto aberta (casa com o índice parcial ix_dispute_repeat_open)
                    cb.and(cb.isNotNull(root.get("repeatOfDisputeId")),
                            root.get("status").in(DisputeStatus.OPEN, DisputeStatus.UNDER_REVIEW)),
                    cb.and(cb.equal(root.get("productReturn").get("status"), ProductReturnStatus.AWAITING),
                            root.get("status").in(DisputeStatus.OPEN, DisputeStatus.UNDER_REVIEW),
                            cb.lessThan(root.get("productReturn").get("dueDate"), c.supervisionAsOf()))));
        }
        return findAll(spec, pageable);
    }

    @Override
    default Map<UUID, Long> countOpenByAssignees(Collection<UUID> assigneeIds) {
        if (assigneeIds == null || assigneeIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> counts = new HashMap<>();
        for (Object[] row : openCountRows(assigneeIds)) {
            counts.put((UUID) row[0], (Long) row[1]);
        }
        return counts;
    }

    @Override
    default java.util.Set<UUID> findOpenAssigneeIds(java.util.Set<UUID> creditorIds) {
        if (creditorIds != null && creditorIds.isEmpty()) {
            return java.util.Set.of();
        }
        return java.util.Set.copyOf(creditorIds == null ? openAssigneeIds() : openAssigneeIdsIn(creditorIds));
    }

    @Query("""
            select distinct d.assigneeId from Dispute d
             where d.assigneeId is not null
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
            """)
    List<UUID> openAssigneeIds();

    @Query("""
            select distinct d.assigneeId from Dispute d
             where d.assigneeId is not null and d.creditorId in :creditorIds
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
            """)
    List<UUID> openAssigneeIdsIn(Collection<UUID> creditorIds);

    @Override
    default java.util.Set<UUID> findOpenIdsByAssignee(UUID assigneeId) {
        return assigneeId == null ? java.util.Set.of() : java.util.Set.copyOf(openIdsByAssignee(assigneeId));
    }

    @Query("""
            select d.id from Dispute d
             where d.assigneeId = :assigneeId
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
            """)
    List<UUID> openIdsByAssignee(UUID assigneeId);

    @Override
    default java.util.Set<UUID> findOpenCreditorIdsByAssignee(UUID assigneeId, java.util.Set<UUID> creditorIds) {
        if (assigneeId == null || (creditorIds != null && creditorIds.isEmpty())) {
            return java.util.Set.of();
        }
        return java.util.Set.copyOf(creditorIds == null ? openCreditorIds(assigneeId)
                : openCreditorIdsIn(assigneeId, creditorIds));
    }

    @Query("""
            select distinct d.creditorId from Dispute d
             where d.assigneeId = :assigneeId
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
            """)
    List<UUID> openCreditorIds(UUID assigneeId);

    @Query("""
            select distinct d.creditorId from Dispute d
             where d.assigneeId = :assigneeId and d.creditorId in :creditorIds
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
            """)
    List<UUID> openCreditorIdsIn(UUID assigneeId, Collection<UUID> creditorIds);

    @Query("""
            select d.assigneeId, count(d) from Dispute d
             where d.assigneeId in :assigneeIds
               and d.status in (br.com.gestorcobranca.collection.domain.model.DisputeStatus.OPEN,
                                br.com.gestorcobranca.collection.domain.model.DisputeStatus.UNDER_REVIEW)
             group by d.assigneeId
            """)
    List<Object[]> openCountRows(Collection<UUID> assigneeIds);

    @Override
    @Query("""
            select d from Dispute d
             where d.debtorId = :debtorId
               and d.adjustmentStatus = br.com.gestorcobranca.collection.domain.model.DisputeAdjustmentStatus.PENDING
            """)
    List<Dispute> findPendingAdjustmentsByDebtorId(UUID debtorId);

    @Override
    default List<Dispute> findPendingAdjustments(int limit) {
        return pendingAdjustments(Limit.of(limit));
    }

    @Query("""
            select d from Dispute d
             where d.adjustmentStatus = br.com.gestorcobranca.collection.domain.model.DisputeAdjustmentStatus.PENDING
             order by d.resolvedAt, d.id
            """)
    List<Dispute> pendingAdjustments(Limit limit);
}
