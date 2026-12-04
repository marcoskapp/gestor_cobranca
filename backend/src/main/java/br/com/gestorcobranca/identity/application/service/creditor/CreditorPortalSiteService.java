package br.com.gestorcobranca.identity.application.service.creditor;

import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration;
import br.com.gestorcobranca.identity.application.port.spi.DebtorPortalBrands;
import br.com.gestorcobranca.identity.application.port.spi.DebtorPortalBrands.DebtorBrand;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalAccess;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSiteSlug;
import br.com.gestorcobranca.identity.domain.repository.CreditorAccountRepository;
import br.com.gestorcobranca.identity.domain.repository.CreditorPortalSiteRepository;
import br.com.gestorcobranca.identity.domain.service.CreditorSiteRules;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantView;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.shared.branding.LogoImage;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Marca própria do credor no portal do credor pela assessoria (ficha do credor → "Configurações do portal"). Exige
 * {@code CREDITOR_PORTAL_MANAGE} na anotação da rota <b>e</b> aqui, o credor no escopo (fora dele, 404 e log de acesso
 * negado) e, para escrever, o credor ativo. O {@code creditorId} vem só do caminho. Toda alteração grava
 * {@code AuditEntry} com o valor anterior e o novo (RS-156); logotipo trocado tem o arquivo anterior apagado só depois
 * do commit.
 */
@Service
@Transactional
class CreditorPortalSiteService implements CreditorPortalSiteAdministration {

    private static final String RESOURCE = "creditor_portal_site";
    private static final String SLUG_CONSTRAINT = "uk_creditor_portal_site_slug";
    private static final String SLUG_HISTORY_CONSTRAINT = "uk_creditor_portal_site_slug_history";

    private final CreditorPortalSiteRepository sites;
    private final CreditorAccountRepository accounts;
    private final DebtorPortalBrands debtorBrands;
    private final CreditorUseCases creditors;
    private final TenantAdministration tenants;
    private final FileStorage fileStorage;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AuditTrail auditTrail;
    private final String baseUrl;
    private final Clock clock;

    CreditorPortalSiteService(CreditorPortalSiteRepository sites, CreditorAccountRepository accounts,
                              DebtorPortalBrands debtorBrands, CreditorUseCases creditors,
                              TenantAdministration tenants, FileStorage fileStorage, AccessScope accessScope,
                              CurrentActor currentActor, AuditTrail auditTrail,
                              @Value("${app.base-url}") String baseUrl, Clock clock) {
        this.sites = sites;
        this.accounts = accounts;
        this.debtorBrands = debtorBrands;
        this.creditors = creditors;
        this.tenants = tenants;
        this.fileStorage = fileStorage;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.auditTrail = auditTrail;
        this.baseUrl = baseUrl;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorPortalSiteView site(UUID creditorId) {
        CreditorUseCases.CreditorView creditor = requireManage(creditorId);
        return view(creditor, sites.findByCreditor(creditorId).orElse(null));
    }

    @Override
    public CreditorPortalSiteView save(UUID creditorId, SiteCommand command) {
        requireManage(creditorId);
        CreditorUseCases.CreditorView creditor = creditors.requireActive(creditorId);
        Guard.require(command != null, "creditor_portal.site_required", "Informe o endereço do portal");
        String slug = CreditorSiteRules.slug(command.slug());
        String primary = blankToNull(command.primaryColor());
        String accent = blankToNull(command.accentColor());
        Optional<CreditorPortalSite> existing = sites.findByCreditor(creditorId);
        Map<String, Object> before = snapshot(existing.orElse(null));
        CreditorPortalSite site = existing.orElseGet(() -> new CreditorPortalSite(creditorId, slug));
        site.changeColors(primary, accent);
        claim(creditorId, slug, existing.map(CreditorPortalSite::getSlug).orElse(null));
        site.changeSlug(slug);
        site = persist(site);
        AuditEntry audit = AuditEntry.of("creditor_portal.site_changed", RESOURCE, site.getId()).creditor(creditorId);
        if (changes(audit, before, snapshot(site))) {
            auditTrail.record(audit);
        }
        return view(creditor, site);
    }

    @Override
    public CreditorPortalSiteView uploadLogo(UUID creditorId, InputStream content) {
        requireManage(creditorId);
        CreditorUseCases.CreditorView creditor = creditors.requireActive(creditorId);
        Guard.require(content != null, "portal.logo_required", "Envie o arquivo do logotipo");
        CreditorPortalSite site = requireSite(creditorId);
        LogoImage logo = LogoImage.sanitize(readLimited(content));
        Map<String, Object> before = snapshot(site);
        store(site, logo);
        site = persist(site);
        AuditEntry audit = AuditEntry.of("creditor_portal.site_changed", RESOURCE, site.getId()).creditor(creditorId)
                .meta("contentType", logo.contentType()).meta("size", logo.size());
        changes(audit, before, snapshot(site));
        auditTrail.record(audit);
        return view(creditor, site);
    }

    @Override
    public CreditorPortalSiteView removeLogo(UUID creditorId) {
        requireManage(creditorId);
        CreditorUseCases.CreditorView creditor = creditors.requireActive(creditorId);
        CreditorPortalSite site = requireSite(creditorId);
        String previousSha = site.getLogoSha256();
        String previousKey = site.removeLogo();
        if (previousKey != null) {
            site = persist(site);
            cleanupAfterCompletion(null, previousKey);
            auditTrail.record(AuditEntry.of("creditor_portal.logo_removed", RESOURCE, site.getId()).creditor(creditorId)
                    .change("logoSha256", previousSha, null));
        }
        return view(creditor, site);
    }

    @Override
    @Transactional(readOnly = true)
    public SiteLogo logo(UUID creditorId) {
        requireManage(creditorId);
        CreditorPortalSite site = sites.findByCreditor(creditorId).filter(s -> s.getLogoFileKey() != null)
                .orElseThrow(() -> new ResourceNotFoundException("creditor_portal_logo", creditorId));
        return new SiteLogo(site.getLogoContentType(), site.getLogoSha256(), fileStorage.open(site.getLogoFileKey()));
    }

    @Override
    public CreditorPortalSiteView copyDebtorBrand(UUID creditorId) {
        requireManage(creditorId);
        CreditorUseCases.CreditorView creditor = creditors.requireActive(creditorId);
        CreditorPortalSite site = requireSite(creditorId);
        // o mesmo credor do caminho; sem a marca do devedor ou sem poder vê-la (nem PORTAL_MANAGE nem publicada): a mesma
        // recusa (RS-155)
        DebtorBrand brand = debtorBrands.brandOf(creditorId).filter(this::canCopy).orElse(null);
        if (brand == null) {
            throw debtorBrandUnavailable();
        }
        Map<String, Object> before = snapshot(site);
        // cores revalidadas pelas mesmas regras (contraste) e logotipo relido, revalidado e gravado numa chave nova
        site.changeColors(brand.primaryColor(), brand.accentColor());
        if (brand.hasLogo()) {
            byte[] bytes = debtorBrands.logoOf(creditorId).orElseThrow(CreditorPortalSiteService::debtorBrandUnavailable);
            store(site, LogoImage.sanitize(bytes));
        }
        site = persist(site);
        AuditEntry audit = AuditEntry.of("creditor_portal.site_copied_from_debtor", RESOURCE, site.getId())
                .creditor(creditorId).meta("copiedFrom", "debtor_portal");
        changes(audit, before, snapshot(site));
        auditTrail.record(audit);
        return view(creditor, site);
    }

    // ------------------------------------------------------------------ apoio

    /** Pessoa da assessoria com a permissão e o credor no escopo (fora dele, 404 — RS-143). */
    private CreditorUseCases.CreditorView requireManage(UUID creditorId) {
        Actor actor = currentActor.get();
        if (!actor.isUser()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_PORTAL_MANAGE);
        Guard.require(creditorId != null, "creditor.required", "Credor obrigatório");
        accessScope.requireVisible("creditor", creditorId, creditorId);
        return creditors.get(creditorId);
    }

    private boolean canCopy(DebtorBrand brand) {
        return brand.published() || currentActor.get().has(Permission.PORTAL_MANAGE);
    }

    private CreditorPortalSite requireSite(UUID creditorId) {
        return sites.findByCreditor(creditorId).orElseThrow(() -> new ConflictException("creditor_portal.site_required",
                "Salve o endereço do portal antes."));
    }

    /**
     * Reserva o endereço para o credor no histórico (único por assessoria, inclusive os aposentados) e aposenta o
     * anterior. Outro credor com o endereço — atual ou aposentado — e a corrida entre dois pedidos dão o mesmo 409.
     */
    private void claim(UUID creditorId, String slug, String previous) {
        if (slug.equals(previous)) {
            return;
        }
        Optional<CreditorPortalSiteSlug> claimed = sites.findSlug(slug);
        if (claimed.isPresent() && !claimed.get().belongsTo(creditorId)) {
            throw CreditorSiteRules.unavailable();
        }
        try {
            if (claimed.isPresent()) {
                claimed.get().reclaim();
                sites.saveAndFlushSlug(claimed.get());
            } else {
                sites.saveAndFlushSlug(new CreditorPortalSiteSlug(creditorId, slug));
            }
        } catch (DataIntegrityViolationException e) {
            throw slugConflictOr(e);
        }
        if (previous != null) {
            sites.findSlug(previous).filter(s -> s.belongsTo(creditorId)).ifPresent(old -> {
                old.retire(Instant.now(clock));
                sites.saveAndFlushSlug(old);
            });
        }
    }

    private CreditorPortalSite persist(CreditorPortalSite site) {
        try {
            return sites.saveAndFlush(site);
        } catch (DataIntegrityViolationException e) {
            throw slugConflictOr(e);
        }
    }

    /**
     * Só a violação dos índices únicos de endereço vira o 409 genérico "Endereço indisponível"; qualquer outra (credor
     * duplicado numa corrida, {@code check}) segue como veio.
     */
    private static RuntimeException slugConflictOr(DataIntegrityViolationException e) {
        String detail = String.valueOf(e.getMostSpecificCause().getMessage());
        return detail.contains(SLUG_CONSTRAINT) || detail.contains(SLUG_HISTORY_CONSTRAINT) ? CreditorSiteRules.unavailable()
                : e;
    }

    private void store(CreditorPortalSite site, LogoImage logo) {
        byte[] bytes = logo.bytes();
        // nome fixo "logo" e categoria própria; a chave fica sob tenants/<tenant>/ (FileStorage)
        StoredFile stored = fileStorage.store(FileCategory.CREDITOR_PORTAL_BRANDING, "logo", logo.contentType(),
                new ByteArrayInputStream(bytes), bytes.length);
        String previous = site.changeLogo(stored.key(), logo.contentType(), stored.sha256());
        cleanupAfterCompletion(stored.key(), previous);
    }

    /** Apaga o arquivo antigo depois do commit, ou o novo se a transação for desfeita. */
    private void cleanupAfterCompletion(String newKey, String previousKey) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                String obsolete = status == STATUS_COMMITTED ? previousKey : newKey;
                if (obsolete != null) {
                    fileStorage.delete(obsolete);
                }
            }
        });
    }

    private static byte[] readLimited(InputStream in) {
        try (in) {
            byte[] bytes = in.readNBytes(BrandingRules.MAX_LOGO_BYTES + 1);
            Guard.require(bytes.length > 0, "portal.logo_required", "Arquivo vazio");
            Guard.require(bytes.length <= BrandingRules.MAX_LOGO_BYTES, "portal.logo_too_large", "Logotipo até 256 KB");
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Object> snapshot(CreditorPortalSite site) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("slug", site == null ? null : site.getSlug());
        values.put("primaryColor", site == null ? null : site.getPrimaryColor());
        values.put("accentColor", site == null ? null : site.getAccentColor());
        values.put("logoSha256", site == null ? null : site.getLogoSha256());
        return values;
    }

    /** @return true se algum campo mudou (registrado na entrada com o anterior e o novo) */
    private static boolean changes(AuditEntry audit, Map<String, Object> before, Map<String, Object> after) {
        boolean changed = false;
        for (Map.Entry<String, Object> field : before.entrySet()) {
            Object current = after.get(field.getKey());
            if (!java.util.Objects.equals(field.getValue(), current)) {
                audit.change(field.getKey(), field.getValue(), current);
                changed = true;
            }
        }
        return changed;
    }

    private CreditorPortalSiteView view(CreditorUseCases.CreditorView creditor, CreditorPortalSite site) {
        TenantView tenant = tenants.findById(currentActor.tenantId())
                .orElseThrow(() -> ResourceNotFoundException.of("tenant", currentActor.tenantId()));
        String entry = baseUrl + "/credor/" + tenant.slug();
        boolean enabled = accounts.findAccess(creditor.id()).map(CreditorPortalAccess::isEnabled).orElse(false);
        boolean debtorBrand = debtorBrands.brandOf(creditor.id()).filter(this::canCopy).isPresent();
        return new CreditorPortalSiteView(site != null, site == null ? null : site.getSlug(),
                site == null ? suggestion(creditor) : null, site == null ? null : site.getPrimaryColor(),
                site == null ? null : site.getAccentColor(), site != null && site.getLogoFileKey() != null,
                site == null ? null : site.getLogoSha256(),
                site == null ? null : entry + "/" + site.getSlug() + "/entrar", entry + "/entrar", enabled, debtorBrand,
                BrandingRules.MIN_PRIMARY_CONTRAST, BrandingRules.MIN_ACCENT_CONTRAST);
    }

    /** Sugestão livre na assessoria (nome + sufixo aleatório; tenta de novo se cair num endereço já usado). */
    private String suggestion(CreditorUseCases.CreditorView creditor) {
        // credor pessoa física (CPF): o nome é o de uma pessoa e nunca vai para o endereço (cai em "credor-xxxx" — RC-05);
        // o cadastro usa a razão social como nome fantasia quando ele falta
        boolean person = creditor.document() != null && Document.canonicalKey(creditor.document()).matches("\\d{11}");
        String name = !person && creditor.tradeName() != null && !creditor.tradeName().isBlank() ? creditor.tradeName()
                : null;
        String candidate = CreditorSiteRules.suggest(name);
        for (int i = 0; i < 4 && (CreditorSiteRules.RESERVED.contains(candidate) || sites.findSlug(candidate).isPresent()); i++) {
            candidate = CreditorSiteRules.suggest(name);
        }
        return candidate;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static BusinessRuleException debtorBrandUnavailable() {
        return new BusinessRuleException("creditor_portal.debtor_brand_unavailable",
                "Este credor não tem marca no portal do devedor para copiar.");
    }
}
