package br.com.gestorcobranca.organization.domain.repository;

import br.com.gestorcobranca.organization.domain.model.Tenant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantRepository {

    Tenant save(Tenant tenant);

    /** Grava e descarrega já: a violação de identificador ou CNPJ único aparece aqui, não no commit. */
    Tenant saveAndFlush(Tenant tenant);

    Optional<Tenant> findById(UUID id);

    Optional<Tenant> findBySlug(String slug);

    boolean existsBySlug(String slug);

    /** Linha travada para a edição (a assessoria e a plataforma editam o mesmo cadastro). */
    Optional<Tenant> findByIdForUpdate(UUID id);

    boolean existsByCnpj(String cnpj);

    Optional<Tenant> findPlatform();

    List<Tenant> findAll();

    List<UUID> findActiveIds();

    /** Ids de todos os tenants, inclusive suspensos. */
    List<UUID> findAllIds();
}
