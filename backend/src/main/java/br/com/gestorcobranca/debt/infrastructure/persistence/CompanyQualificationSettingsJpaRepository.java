package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

interface CompanyQualificationSettingsJpaRepository extends Repository<CompanyQualificationSettings, UUID>,
        CompanyQualificationSettingsRepository {

    @Override
    CompanyQualificationSettings save(CompanyQualificationSettings settings);

    /** A RLS restringe à assessoria corrente; há no máximo uma linha. */
    @Override
    @Query("select s from CompanyQualificationSettings s")
    Optional<CompanyQualificationSettings> findCurrent();
}
