package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryAlertRepository;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CompanyRegistryAlertJpaRepository extends Repository<CompanyRegistryAlert, UUID>,
        CompanyRegistryAlertRepository {

    @Override
    CompanyRegistryAlert save(CompanyRegistryAlert alert);

    @Override
    Optional<CompanyRegistryAlert> findById(UUID id);

    @Override
    @Query("""
            select a from CompanyRegistryAlert a
             where a.debtorId = :debtorId
               and a.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN
             order by a.kind
            """)
    List<CompanyRegistryAlert> findOpenByDebtorId(UUID debtorId);

    @Override
    @Query("""
            select a from CompanyRegistryAlert a, Debtor d
             where d.id = a.debtorId and a.debtorId = :debtorId
               and a.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN
               and exists (select 1 from DebtTitle t where t.debtorId = a.debtorId
                              and t.status in (br.com.gestorcobranca.debt.domain.model.TitleStatus.OPEN,
                                               br.com.gestorcobranca.debt.domain.model.TitleStatus.SUSPENDED))
               and not (a.kind = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Kind.INSOLVENCY
                        and exists (select 1 from InsolvencyProceeding p, Debtor u
                                     where u.id = p.debtorId
                                       and p.status = br.com.gestorcobranca.debt.domain.model.InsolvencyStatus.ACTIVE
                                       and (u.id = d.id or (d.documentRootHash is not null
                                                            and u.documentRootHash = d.documentRootHash))))
             order by a.kind
            """)
    List<CompanyRegistryAlert> findReviewableByDebtorId(UUID debtorId);

    @Override
    @Query("""
            select distinct a.debtorId from CompanyRegistryAlert a
             where a.closedReason = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.CloseReason.SITUATION_CHANGED
               and exists (select 1 from CompanyVerification v
                            where v.debtorId = a.debtorId
                              and v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.AUTOMATIC
                              and v.sourceSnapshot > :activeSnapshot
                              and v.createdAt <= a.closedAt)
               and not exists (select 1 from CompanyRegistryAlert o
                                where o.debtorId = a.debtorId and o.kind = a.kind
                                  and o.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN)
            """)
    List<UUID> findDebtorsClosedByDiscardedMonth(LocalDate activeSnapshot);

    @Override
    default Optional<CompanyRegistryAlert> findLastDismissed(UUID debtorId, CompanyRegistryAlert.Kind kind) {
        return findLastDismissed(debtorId, kind, Limit.of(1)).stream().findFirst();
    }

    @Query("""
            select a from CompanyRegistryAlert a
             where a.debtorId = :debtorId and a.kind = :kind
               and a.closedReason = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.CloseReason.DISMISSED
             order by a.closedAt desc
            """)
    List<CompanyRegistryAlert> findLastDismissed(UUID debtorId, CompanyRegistryAlert.Kind kind, Limit limit);

    @Override
    @Query("""
            select a from CompanyRegistryAlert a
             where a.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN
               and a.sourceSnapshot > :activeSnapshot
            """)
    List<CompanyRegistryAlert> findOpenAfter(LocalDate activeSnapshot);

    @Override
    @Query("""
            select a from CompanyRegistryAlert a
             where a.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN
               and a.sourceLoadId in :loadIds
            """)
    List<CompanyRegistryAlert> findOpenFromLoads(java.util.Collection<UUID> loadIds);

    @Override
    @Query("""
            select distinct a.debtorId from CompanyRegistryAlert a
             where a.closedReason = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.CloseReason.SITUATION_CHANGED
               and exists (select 1 from CompanyVerification v
                            where v.debtorId = a.debtorId
                              and v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.AUTOMATIC
                              and v.sourceLoadId in :loadIds
                              and v.createdAt <= a.closedAt)
               and not exists (select 1 from CompanyRegistryAlert o
                                where o.debtorId = a.debtorId and o.kind = a.kind
                                  and o.createdAt > a.closedAt)
               and exists (select 1 from DebtTitle t where t.debtorId = a.debtorId
                              and t.status in (br.com.gestorcobranca.debt.domain.model.TitleStatus.OPEN,
                                               br.com.gestorcobranca.debt.domain.model.TitleStatus.SUSPENDED))
            """)
    List<UUID> findDebtorsClosedByLoads(java.util.Collection<UUID> loadIds);

    @Override
    @Query("""
            select a from CompanyRegistryAlert a
             where a.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN
               and not exists (select 1 from DebtTitle t where t.debtorId = a.debtorId
                                  and t.status in (br.com.gestorcobranca.debt.domain.model.TitleStatus.OPEN,
                                                   br.com.gestorcobranca.debt.domain.model.TitleStatus.SUSPENDED))
            """)
    List<CompanyRegistryAlert> findOpenWithoutActiveTitles();

    // o marcador vale para a empresa inteira: processo em curso no próprio devedor ou em outra unidade da mesma raiz
    @Override
    @Query("""
            select a from CompanyRegistryAlert a, Debtor d
             where d.id = a.debtorId
               and a.status = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Status.OPEN
               and a.kind = br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Kind.INSOLVENCY
               and exists (select 1 from InsolvencyProceeding p, Debtor u
                            where u.id = p.debtorId
                              and p.status = br.com.gestorcobranca.debt.domain.model.InsolvencyStatus.ACTIVE
                              and (u.id = d.id or (d.documentRootHash is not null
                                                   and u.documentRootHash = d.documentRootHash)))
            """)
    List<CompanyRegistryAlert> findOpenInsolvencyUnderMarker();

    @Query("""
            select a.id from CompanyRegistryAlert a
             where a.dismissNote is not null and a.closedAt < :cutoff
             order by a.closedAt, a.id
            """)
    List<UUID> findIdsWithDismissNoteClosedBefore(Instant cutoff, Limit limit);

    @Override
    default List<UUID> findIdsWithDismissNoteClosedBefore(Instant cutoff, int limit) {
        return findIdsWithDismissNoteClosedBefore(cutoff, Limit.of(limit));
    }

    @Override
    @Modifying
    @Query("""
            update CompanyRegistryAlert a set a.dismissNote = null, a.dismissNotePurgedAt = :now, a.updatedAt = :now,
                   a.version = a.version + 1
             where a.id in :ids and a.dismissNote is not null
            """)
    int purgeDismissNotes(List<UUID> ids, Instant now);

    @Override
    @Modifying
    @Query("delete from CompanyRegistryAlert a where a.debtorId = :debtorId")
    long deleteByDebtorId(UUID debtorId);
}
