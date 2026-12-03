package br.com.gestorcobranca.identity.infrastructure.persistence.creditor;

import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface CreditorPortalSiteJpaRepository extends JpaRepository<CreditorPortalSite, UUID> {

    Optional<CreditorPortalSite> findByCreditorId(UUID creditorId);

    Optional<CreditorPortalSite> findBySlug(String slug);
}
