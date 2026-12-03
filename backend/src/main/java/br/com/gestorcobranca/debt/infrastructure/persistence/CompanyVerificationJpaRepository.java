package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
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
}
