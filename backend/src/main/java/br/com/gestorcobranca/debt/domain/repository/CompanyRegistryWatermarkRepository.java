package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyRegistryWatermark;

import java.util.Optional;

/** Uma linha por assessoria (RLS). */
public interface CompanyRegistryWatermarkRepository {

    CompanyRegistryWatermark save(CompanyRegistryWatermark watermark);

    Optional<CompanyRegistryWatermark> findCurrent();
}
