package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CompanyVerificationJpaRepository extends Repository<CompanyVerification, UUID>,
        CompanyVerificationRepository {

    @Override
    CompanyVerification save(CompanyVerification verification);

    @Override
    List<CompanyVerification> findTop50ByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId);

    @Override
    Optional<CompanyVerification> findFirstByDebtorIdAndKindOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId,
                                                                                            VerificationKind kind);

    @Override
    long countByDebtorIdAndCreatedAtAfter(UUID debtorId, Instant since);

    @Override
    @Modifying
    @Query("delete from CompanyVerification v where v.debtorId = :debtorId")
    long deleteByDebtorId(@Param("debtorId") UUID debtorId);

    @Override
    default Optional<CompanyVerification> findEffective(UUID debtorId, VerificationKind kind, LocalDate activeSnapshot) {
        return findEffective(debtorId, kind, activeSnapshot, Limit.of(1)).stream().findFirst();
    }

    // origin desc: MANUAL antes de AUTOMATIC no empate de data (decisão 1772)
    @Query("""
            select v from CompanyVerification v
             where v.debtorId = :debtorId and v.kind = :kind
               and (v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.MANUAL
                    or v.sourceSnapshot <= :activeSnapshot)
             order by v.verifiedOn desc, v.origin desc, v.createdAt desc
            """)
    List<CompanyVerification> findEffective(UUID debtorId, VerificationKind kind, LocalDate activeSnapshot, Limit limit);

    @Override
    default Optional<CompanyVerification> findLatestAutomatic(UUID debtorId, LocalDate activeSnapshot) {
        return findLatestAutomatic(debtorId, activeSnapshot, Limit.of(1)).stream().findFirst();
    }

    @Query("""
            select v from CompanyVerification v
             where v.debtorId = :debtorId
               and v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.AUTOMATIC
               and v.sourceSnapshot <= :activeSnapshot
             order by v.sourceSnapshot desc
            """)
    List<CompanyVerification> findLatestAutomatic(UUID debtorId, LocalDate activeSnapshot, Limit limit);

    @Override
    @Query("""
            select v from CompanyVerification v
             where v.debtorId = :debtorId
               and v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.AUTOMATIC
               and v.sourceSnapshot = :snapshot
            """)
    Optional<CompanyVerification> findAutomatic(UUID debtorId, LocalDate snapshot);

    @Override
    @Query("""
            select v.debtorId from CompanyVerification v
             where v.debtorId in :debtorIds
               and v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.AUTOMATIC
               and v.sourceSnapshot = :snapshot
            """)
    Set<UUID> findDebtorIdsWithAutomatic(Collection<UUID> debtorIds, LocalDate snapshot);

    @Override
    @Modifying
    @Query("""
            delete from CompanyVerification v
             where v.debtorId = :debtorId
               and v.origin = br.com.gestorcobranca.debt.domain.model.VerificationOrigin.MANUAL
               and v.kind <> br.com.gestorcobranca.debt.domain.model.VerificationKind.REGISTRATION_STATUS
            """)
    long deleteManualNonRegistration(UUID debtorId);

    @Override
    List<CompanyVerification> findAllByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId);

    // RLS restringe à assessoria corrente; lag sobre todas as automáticas do devedor, antes de apagar
    @Override
    @Modifying
    @Query(nativeQuery = true, value = """
            delete from debt.company_verification v
             using (select id from (
                        select id, source_snapshot, result, special_status, legal_nature, natural_person,
                               lag(result) over w as prev_result, lag(special_status) over w as prev_special,
                               lag(legal_nature) over w as prev_nature, lag(natural_person) over w as prev_natural
                          from debt.company_verification
                         where origin = 'AUTOMATIC'
                        window w as (partition by debtor_id order by source_snapshot)) x
                     where x.source_snapshot < :keepFrom
                       and x.prev_result is not null
                       and x.result = x.prev_result
                       and x.special_status is not distinct from x.prev_special
                       and x.legal_nature is not distinct from x.prev_nature
                       and x.natural_person = x.prev_natural) r
             where v.id = r.id
            """)
    int deleteRepeatedAutomaticBefore(LocalDate keepFrom);
}
