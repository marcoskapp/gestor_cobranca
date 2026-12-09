package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyQualificationTransition;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationTransitionRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

interface CompanyQualificationTransitionJpaRepository extends Repository<CompanyQualificationTransition, UUID>,
        CompanyQualificationTransitionRepository {

    @Override
    CompanyQualificationTransition save(CompanyQualificationTransition transition);

    @Override
    List<CompanyQualificationTransition> findByDebtorIdOrderByChangedAtAscCreatedAtAsc(UUID debtorId);

    @Override
    @Modifying
    @Query("delete from CompanyQualificationTransition t where t.debtorId = :debtorId")
    long deleteByDebtorId(UUID debtorId);
}
