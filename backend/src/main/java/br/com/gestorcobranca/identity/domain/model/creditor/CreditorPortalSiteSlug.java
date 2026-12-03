package br.com.gestorcobranca.identity.domain.model.creditor;

import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Endereço já usado por um credor no portal do credor: o atual ({@code retiredAt} nulo) ou aposentado. Único por
 * assessoria: um endereço nunca passa a outro credor (RS-151); o próprio credor pode voltar a ele.
 */
@Entity
@Table(name = "creditor_portal_site_slug", schema = "identity")
public class CreditorPortalSiteSlug extends TenantScopedEntity {

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "slug", nullable = false, updatable = false, length = 60)
    private String slug;

    @Column(name = "retired_at")
    private Instant retiredAt;

    protected CreditorPortalSiteSlug() {
    }

    public CreditorPortalSiteSlug(UUID creditorId, String slug) {
        this.creditorId = creditorId;
        this.slug = slug;
    }

    public boolean belongsTo(UUID creditorId) {
        return this.creditorId.equals(creditorId);
    }

    public void retire(Instant now) {
        this.retiredAt = now;
    }

    public void reclaim() {
        this.retiredAt = null;
    }

    public UUID getCreditorId() {
        return creditorId;
    }

    public String getSlug() {
        return slug;
    }

    public Instant getRetiredAt() {
        return retiredAt;
    }
}
