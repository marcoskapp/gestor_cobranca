package br.com.gestorcobranca.identity.infrastructure.persistence.creditor;

import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSiteSlug;
import br.com.gestorcobranca.identity.domain.repository.CreditorPortalSiteRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class JpaCreditorPortalSiteRepository implements CreditorPortalSiteRepository {

    private final CreditorPortalSiteJpaRepository sites;
    private final CreditorPortalSiteSlugJpaRepository slugs;

    JpaCreditorPortalSiteRepository(CreditorPortalSiteJpaRepository sites, CreditorPortalSiteSlugJpaRepository slugs) {
        this.sites = sites;
        this.slugs = slugs;
    }

    @Override
    public Optional<CreditorPortalSite> findByCreditor(UUID creditorId) {
        return sites.findByCreditorId(creditorId);
    }

    @Override
    public Optional<CreditorPortalSite> findBySlug(String slug) {
        return sites.findBySlug(slug);
    }

    @Override
    public CreditorPortalSite saveAndFlush(CreditorPortalSite site) {
        return sites.saveAndFlush(site);
    }

    @Override
    public Optional<CreditorPortalSiteSlug> findSlug(String slug) {
        return slugs.findBySlug(slug);
    }

    @Override
    public CreditorPortalSiteSlug saveAndFlushSlug(CreditorPortalSiteSlug slug) {
        return slugs.saveAndFlush(slug);
    }
}
