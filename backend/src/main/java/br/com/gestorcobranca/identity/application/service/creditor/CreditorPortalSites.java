package br.com.gestorcobranca.identity.application.service.creditor;

import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication.CreditorBrandView;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.CreditorMailBrand;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.LogoReference;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import br.com.gestorcobranca.identity.domain.repository.CreditorPortalSiteRepository;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.TenantView;
import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.shared.domain.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Marca própria do credor no portal do credor, lida na transação (e no tenant) de quem chama: resolução do endereço
 * público (sempre dentro do tenant, sob RLS — RS-142), a marca da entrada, o endereço da conta nos links dos e-mails
 * (RS-149) e a marca dos e-mails (RS-160). Sem cache: trocar ou desativar vale na chamada seguinte (RS-158).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class CreditorPortalSites {

    static final int LOGO_VERSION_LENGTH = 12;
    /** Credor que não existe: a porta responde fechada pelo mesmo caminho (sem liberação). */
    private static final UUID NO_CREDITOR = new UUID(0L, 0L);

    private final CreditorPortalSiteRepository sites;
    private final CreditorPortalGate gate;
    private final CreditorUseCases creditors;
    private final String baseUrl;

    CreditorPortalSites(CreditorPortalSiteRepository sites, CreditorPortalGate gate, CreditorUseCases creditors,
                        @Value("${app.base-url}") String baseUrl) {
        this.sites = sites;
        this.gate = gate;
        this.creditors = creditors;
        this.baseUrl = baseUrl;
    }

    /**
     * Endereço que mostra marca: existe na assessoria corrente <b>e</b> o portal do credor está aberto (liberado e credor
     * ativo). Fora disso — inclusive formato inválido —, vazio: quem chama responde a marca neutra.
     */
    Optional<CreditorPortalSite> open(String siteSlug) {
        Optional<CreditorPortalSite> site = BrandingRules.isSlugFormat(siteSlug) ? sites.findBySlug(siteSlug)
                : Optional.empty();
        // a porta é sempre consultada (credor sentinela sem endereço) para aproximar o custo das recusas; o resíduo de
        // tempo entre os motivos é risco aceito (SEG-20261202-12)
        boolean open = gate.isOpen(site.map(CreditorPortalSite::getCreditorId).orElse(NO_CREDITOR));
        return site.filter(s -> open);
    }

    CreditorBrandView brand(CreditorPortalSite site) {
        return new CreditorBrandView(tradeName(site.getCreditorId()), site.getPrimaryColor(), site.getAccentColor(),
                logoVersion(site.getLogoSha256()));
    }

    /** Endereço atual do credor (nulo sem marca própria). */
    String slugOf(UUID creditorId) {
        return sites.findByCreditor(creditorId).map(CreditorPortalSite::getSlug).orElse(null);
    }

    /**
     * Link de uma página do portal com o endereço do credor <b>da conta</b> (lido aqui, nunca do pedido nem do Host —
     * RS-149) e o token no fragmento, quando houver.
     */
    String link(TenantView tenant, UUID creditorId, String page, String token) {
        String site = slugOf(creditorId);
        return baseUrl + "/credor/" + tenant.slug() + (site == null ? "" : "/" + site) + "/" + page
                + (token == null ? "" : "#token=" + token);
    }

    /** Marca do e-mail: nome fantasia, primária e o logotipo validado (CID); neutra sem marca própria (RS-160). */
    CreditorMailBrand mailBrand(UUID creditorId) {
        Optional<CreditorPortalSite> found = sites.findByCreditor(creditorId);
        if (found.isEmpty()) {
            return CreditorMailBrand.NEUTRAL;
        }
        CreditorPortalSite site = found.get();
        // só a referência: os bytes são lidos pelo adaptador de e-mail depois do commit, fora desta transação
        LogoReference logo = site.getLogoFileKey() == null ? null : new LogoReference(site.getTenantId(),
                site.getLogoFileKey(), site.getLogoContentType(), site.getLogoSha256());
        return new CreditorMailBrand(tradeName(creditorId), site.getPrimaryColor(), logo);
    }

    static String logoVersion(String sha256) {
        return sha256 == null ? null : sha256.substring(0, LOGO_VERSION_LENGTH);
    }

    /** Nome fantasia (a razão social nunca vai para a marca pública nem para o cabeçalho do e-mail). */
    private String tradeName(UUID creditorId) {
        try {
            String trade = creditors.get(creditorId).tradeName();
            return trade == null || trade.isBlank() ? null : trade;
        } catch (DomainException e) {
            return null;
        }
    }
}
