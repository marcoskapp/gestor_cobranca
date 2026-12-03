package br.com.gestorcobranca.identity.infrastructure.persistence.creditor;

import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSiteSlug;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface CreditorPortalSiteSlugJpaRepository extends JpaRepository<CreditorPortalSiteSlug, UUID> {

    Optional<CreditorPortalSiteSlug> findBySlug(String slug);
}
