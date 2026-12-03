package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.shared.paging.ChangeQuery;
import br.com.gestorcobranca.shared.paging.ChangeSpecifications;

import br.com.gestorcobranca.debt.domain.model.DebtTitle;
import br.com.gestorcobranca.debt.domain.model.TitleStatus;
import br.com.gestorcobranca.debt.domain.repository.AnonymizedTitleKeySource;
import br.com.gestorcobranca.debt.domain.repository.DebtTitleRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorCreditor;
import br.com.gestorcobranca.debt.domain.repository.TitleSearchCriteria;
import br.com.gestorcobranca.shared.domain.Money;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface DebtTitleJpaRepository extends JpaRepository<DebtTitle, UUID>, JpaSpecificationExecutor<DebtTitle>,
        DebtTitleRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DebtTitle t where t.id = :id")
    Optional<DebtTitle> findByIdForUpdate(UUID id);

    @Override
    @Query("select t.creditorId from DebtTitle t where t.id = :id")
    Optional<UUID> findCreditorIdById(UUID id);

    @Override
    @Query("select t.debtorId from DebtTitle t where t.id = :id")
    Optional<UUID> findDebtorIdById(UUID id);

    @Override
    @Query("select t.status from DebtTitle t where t.id = :id")
    Optional<TitleStatus> findStatusById(UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DebtTitle t where t.id in :ids order by t.id")
    List<DebtTitle> findAllByIdInForUpdate(Collection<UUID> ids);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DebtTitle t where t.creditorId = :creditorId and t.externalId in :storedExternalIds order by t.id")
    List<DebtTitle> findByCreditorIdAndExternalIdInForUpdate(UUID creditorId, Collection<String> storedExternalIds);

    @Override
    @Query("select t.id from DebtTitle t where t.debtorId = :debtorId order by t.id")
    List<UUID> findIdsByDebtorId(UUID debtorId);

    @Override
    default List<DebtTitle> findByDebtor(UUID debtorId, Collection<UUID> allowedCreditorIds) {
        if (allowedCreditorIds == null) {
            return findByDebtorIdOrderByCreditorIdAscDueDateAsc(debtorId);
        }
        if (allowedCreditorIds.isEmpty()) {
            return List.of();
        }
        return findByDebtorIdAndCreditorIdInOrderByCreditorIdAscDueDateAsc(debtorId, allowedCreditorIds);
    }

    List<DebtTitle> findByDebtorIdOrderByCreditorIdAscDueDateAsc(UUID debtorId);

    @Override
    @Query("""
            select t.externalId from DebtTitle t, Debtor d
            where d.id = t.debtorId and t.creditorId = :creditorId and t.externalId in :externalIds
              and d.status = br.com.gestorcobranca.debt.domain.model.DebtorStatus.ANONYMIZED
            """)
    List<String> findExternalIdsOfAnonymizedDebtors(UUID creditorId, Collection<String> externalIds);

    @Override
    @Query("""
            select distinct d.id from DebtTitle t, Debtor d
            where d.id = t.debtorId and t.creditorId = :creditorId and t.externalId in :externalIds
              and d.status = br.com.gestorcobranca.debt.domain.model.DebtorStatus.ANONYMIZED
            """)
    List<UUID> findAnonymizedDebtorIds(UUID creditorId, Collection<String> externalIds);

    @Override
    @Query("""
            select new br.com.gestorcobranca.debt.domain.repository.AnonymizedTitleKeySource(
                       t.debtorId, t.creditorId, t.externalId)
            from DebtTitle t, Debtor d
            where d.id = t.debtorId and t.creditorId = :creditorId
              and d.status = br.com.gestorcobranca.debt.domain.model.DebtorStatus.ANONYMIZED and d.anonymizedAt >= :since
            order by t.id
            """)
    List<AnonymizedTitleKeySource> findOfDebtorsAnonymizedSince(UUID creditorId, java.time.Instant since);

    List<DebtTitle> findByDebtorIdAndCreditorIdInOrderByCreditorIdAscDueDateAsc(UUID debtorId, Collection<UUID> creditorIds);

    @Override
    boolean existsByDebtorIdAndCreditorId(UUID debtorId, UUID creditorId);

    @Override
    boolean existsByDebtorIdAndCreditorIdNot(UUID debtorId, UUID creditorId);

    @Override
    @Query("""
            select case when count(t) > 0 then true else false end from DebtTitle t where t.debtorId = :debtorId
            and t.status in (br.com.gestorcobranca.debt.domain.model.TitleStatus.OPEN,
                             br.com.gestorcobranca.debt.domain.model.TitleStatus.SUSPENDED)
            """)
    boolean existsOpenByDebtorId(UUID debtorId);

    @Override
    @Query("select distinct t.creditorId from DebtTitle t where t.debtorId = :debtorId")
    List<UUID> findCreditorIdsByDebtorId(UUID debtorId);

    @Override
    @Query("select distinct t.portfolioId from DebtTitle t where t.debtorId = :debtorId")
    List<UUID> findPortfolioIdsByDebtorId(UUID debtorId);

    @Override
    @Query("select distinct t.debtorId from DebtTitle t where t.debtorId in :debtorIds and t.creditorId in :creditorIds")
    List<UUID> findDebtorIdsWithTitlesInCreditors(Collection<UUID> debtorIds, Collection<UUID> creditorIds);

    @Override
    default List<UUID> findDebtorIdsByImportBatch(UUID creditorId, UUID importBatchId, UUID afterDebtorId, int limit) {
        return debtorIdsByImportBatch(creditorId, importBatchId, afterDebtorId == null ? new UUID(0L, 0L) : afterDebtorId,
                Limit.of(limit));
    }

    @Query("""
            select distinct t.debtorId from DebtTitle t
             where t.creditorId = :creditorId and t.importBatchId = :importBatchId and t.debtorId > :afterDebtorId
             order by t.debtorId
            """)
    List<UUID> debtorIdsByImportBatch(UUID creditorId, UUID importBatchId, UUID afterDebtorId, Limit limit);

    @Override
    default Page<DebtTitle> search(TitleSearchCriteria c, Pageable pageable) {
        Specification<DebtTitle> spec = Specification.unrestricted();
        if (c.allowedCreditorIds() != null) {
            spec = spec.and((root, query, cb) -> c.allowedCreditorIds().isEmpty()
                    ? cb.disjunction() : root.get("creditorId").in(c.allowedCreditorIds()));
        }
        if (c.creditorId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("creditorId"), c.creditorId()));
        }
        if (c.portfolioId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("portfolioId"), c.portfolioId()));
        }
        if (c.debtorId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("debtorId"), c.debtorId()));
        }
        if (c.statuses() != null) {
            spec = spec.and((root, query, cb) -> c.statuses().isEmpty()
                    ? cb.disjunction() : root.get("status").in(c.statuses()));
        }
        if (c.dueOnOrAfter() != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("dueDate"), c.dueOnOrAfter()));
        }
        if (c.dueOnOrBefore() != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("dueDate"), c.dueOnOrBefore()));
        }
        if (c.importBatchId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("importBatchId"), c.importBatchId()));
        }
        if (c.paidToCreditor()) {
            // mesmo predicado do índice parcial ix_debt_title_creditor_paid
            spec = spec.and((root, query, cb) -> cb.greaterThan(root.<Money>get("creditorPaidTotal"), Money.ZERO));
        }
        return findAll(spec, pageable);
    }

    @Override
    default List<UUID> findDebtorIdsByExternalId(String externalId, Collection<UUID> allowedCreditorIds, int limit) {
        if (allowedCreditorIds == null) {
            return debtorIdsByExternalId(externalId, Limit.of(limit));
        }
        return allowedCreditorIds.isEmpty() ? List.of()
                : debtorIdsByExternalIdInCreditors(externalId, allowedCreditorIds, Limit.of(limit));
    }

    /** Usa {@code ix_debt_title_external_id (tenant_id, external_id)} (V0306). */
    @Query("select distinct t.debtorId from DebtTitle t where t.externalId = :externalId order by t.debtorId")
    List<UUID> debtorIdsByExternalId(String externalId, Limit limit);

    @Query("""
            select distinct t.debtorId from DebtTitle t
             where t.externalId = :externalId and t.creditorId in :creditorIds
             order by t.debtorId
            """)
    List<UUID> debtorIdsByExternalIdInCreditors(String externalId, Collection<UUID> creditorIds, Limit limit);

    @Override
    @Query("""
            select distinct new br.com.gestorcobranca.debt.domain.repository.DebtorCreditor(t.debtorId, t.creditorId)
              from DebtTitle t where t.debtorId in :debtorIds
            """)
    List<DebtorCreditor> findDebtorCreditors(Collection<UUID> debtorIds);

    @Override
    List<DebtTitle> findAllByIdIn(Collection<UUID> ids);

    /** Mesma regra de {@code DebtTitle#displayExternalId()}: a forma mascarada guardada, senão o gravado. */
    @Override
    @Query("""
            select new br.com.gestorcobranca.debt.domain.repository.TitleDisplayRow(t.id, t.creditorId,
                   coalesce(t.externalIdDisplay, t.externalId),
                   case when t.externalIdDisplay is not null then true else false end,
                   t.installmentNumber, t.status, t.originContractId)
              from DebtTitle t where t.creditorId = :creditorId and t.id in :ids
            """)
    List<br.com.gestorcobranca.debt.domain.repository.TitleDisplayRow> findDisplayRows(UUID creditorId,
                                                                                    Collection<UUID> ids);

    @Override
    List<DebtTitle> findByOriginContractIdOrderByDueDateAsc(UUID originContractId);

    @Override
    List<DebtTitle> findByOriginContractIdInOrderByDueDateAsc(Collection<UUID> originContractIds);

    @Override
    List<DebtTitle> findByCreditorIdAndExternalIdIn(UUID creditorId, Collection<String> externalIds);

    @Override
    default List<DebtTitle> findChanges(UUID creditorId, UUID portfolioId, ChangeQuery query) {
        Specification<DebtTitle> spec = ChangeSpecifications.<DebtTitle>window(query, List.of(creditorId));
        if (portfolioId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("portfolioId"), portfolioId));
        }
        return findAll(spec, ChangeSpecifications.page(query)).getContent();
    }
}
