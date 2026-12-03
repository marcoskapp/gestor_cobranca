package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;

import java.util.Optional;

/** Uma linha por assessoria (RLS). */
public interface CompanyQualificationSettingsRepository {

    CompanyQualificationSettings save(CompanyQualificationSettings settings);

    Optional<CompanyQualificationSettings> findCurrent();
}
