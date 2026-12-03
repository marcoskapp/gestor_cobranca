package br.com.gestorcobranca.identity.domain.model.creditor;

import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * Marca própria do credor no portal do credor (1:1 com o credor): endereço {@code /credor/<assessoria>/<slug>}, cores
 * (as duas ou nenhuma) e logotipo. O endereço chega validado por {@code CreditorSiteRules} (formato, reservados e
 * disponibilidade); as cores por {@link BrandingRules}; o banco repete as regras em {@code check}.
 */
@Entity
@Table(name = "creditor_portal_site", schema = "identity")
public class CreditorPortalSite extends TenantScopedEntity {

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "slug", nullable = false, length = 60)
    private String slug;

    @Column(name = "primary_color", length = 7)
    private String primaryColor;

    @Column(name = "accent_color", length = 7)
    private String accentColor;

    @Column(name = "logo_file_key", length = 500)
    private String logoFileKey;

    @Column(name = "logo_content_type", length = 40)
    private String logoContentType;

    @Column(name = "logo_sha256", length = 64)
    private String logoSha256;

    protected CreditorPortalSite() {
    }

    public CreditorPortalSite(UUID creditorId, String slug) {
        Guard.require(creditorId != null, "creditor.required", "Credor obrigatório");
        this.creditorId = creditorId;
        this.slug = BrandingRules.slugFormat(slug);
    }

    public void changeSlug(String slug) {
        this.slug = BrandingRules.slugFormat(slug);
    }

    /** As duas cores (validadas para contraste) ou nenhuma (marca neutra). */
    public void changeColors(String primary, String accent) {
        Guard.require((primary == null) == (accent == null), "creditor_portal.colors_pair",
                "Informe as duas cores ou nenhuma");
        this.primaryColor = primary == null ? null : BrandingRules.primaryColor(primary);
        this.accentColor = accent == null ? null : BrandingRules.accentColor(accent);
    }

    /** @return a chave do logotipo anterior (apagada depois do commit), ou nula */
    public String changeLogo(String fileKey, String contentType, String sha256) {
        Guard.require(fileKey != null && BrandingRules.LOGO_TYPES.contains(contentType) && sha256 != null,
                "portal.logo_type_invalid", "Logotipo em PNG, JPEG ou WebP");
        String previous = this.logoFileKey;
        this.logoFileKey = fileKey;
        this.logoContentType = contentType;
        this.logoSha256 = sha256;
        return previous;
    }

    /** @return a chave do logotipo removido, ou nula */
    public String removeLogo() {
        String previous = this.logoFileKey;
        this.logoFileKey = null;
        this.logoContentType = null;
        this.logoSha256 = null;
        return previous;
    }

    public UUID getCreditorId() {
        return creditorId;
    }

    public String getSlug() {
        return slug;
    }

    public String getPrimaryColor() {
        return primaryColor;
    }

    public String getAccentColor() {
        return accentColor;
    }

    public String getLogoFileKey() {
        return logoFileKey;
    }

    public String getLogoContentType() {
        return logoContentType;
    }

    public String getLogoSha256() {
        return logoSha256;
    }
}
