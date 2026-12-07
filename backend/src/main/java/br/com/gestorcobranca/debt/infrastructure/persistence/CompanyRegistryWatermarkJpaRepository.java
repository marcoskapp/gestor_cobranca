package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyRegistryWatermark;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryWatermarkRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

interface CompanyRegistryWatermarkJpaRepository extends Repository<CompanyRegistryWatermark, UUID>,
        CompanyRegistryWatermarkRepository {

    @Override
    CompanyRegistryWatermark save(CompanyRegistryWatermark watermark);

    /** A RLS restringe à assessoria corrente; há no máximo uma linha. */
    @Override
    @Query("select w from CompanyRegistryWatermark w")
    Optional<CompanyRegistryWatermark> findCurrent();
}
