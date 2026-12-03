package br.com.gestorcobranca.identity.application.port.in;

import java.io.InputStream;
import java.util.UUID;

/**
 * Marca própria do credor no portal do credor, cadastrada pela assessoria na ficha do credor ("Configurações do portal"):
 * endereço {@code /credor/<assessoria>/<slug>}, cores e logotipo. Exige {@code CREDITOR_PORTAL_MANAGE} e o credor no
 * escopo de quem administra (fora dele, 404); escrever exige o credor ativo. Só a web interna da assessoria usa esta
 * porta — nunca o portal do credor nem a API pública ({@code ArchitectureTest}).
 */
public interface CreditorPortalSiteAdministration {

    CreditorPortalSiteView site(UUID creditorId);

    /** Cria ou muda o endereço e as cores (as duas ou nenhuma). Endereço reservado, em uso ou aposentado: o mesmo 409. */
    CreditorPortalSiteView save(UUID creditorId, SiteCommand command);

    /** Troca o logotipo (PNG, JPEG ou WebP até 256 KB e 2048 × 2048, sem metadados). Exige o endereço já salvo. */
    CreditorPortalSiteView uploadLogo(UUID creditorId, InputStream content);

    CreditorPortalSiteView removeLogo(UUID creditorId);

    /** Logotipo atual para a prévia da tela interna. */
    SiteLogo logo(UUID creditorId);

    /**
     * "Usar a marca do portal do devedor": copia cores e logotipo do portal do devedor do mesmo credor (bytes relidos e
     * revalidados, gravados numa chave nova). Exige {@code PORTAL_MANAGE} ou a marca do devedor já publicada.
     */
    CreditorPortalSiteView copyDebtorBrand(UUID creditorId);

    record SiteCommand(String slug, String primaryColor, String accentColor) {
    }

    /**
     * @param configured           já há endereço próprio salvo
     * @param suggestedSlug        sugestão para o primeiro cadastro (nome do credor + sufixo aleatório)
     * @param address              entrada do portal no endereço do credor (nulo sem endereço salvo)
     * @param neutralAddress       entrada do portal no endereço da assessoria (sem marca)
     * @param portalEnabled        portal do credor liberado para o credor (sem isso o endereço responde neutro)
     * @param debtorBrandAvailable há marca do portal do devedor do mesmo credor que esta pessoa pode copiar
     */
    record CreditorPortalSiteView(boolean configured, String slug, String suggestedSlug, String primaryColor,
                                  String accentColor, boolean hasLogo, String logoSha256, String address,
                                  String neutralAddress, boolean portalEnabled, boolean debtorBrandAvailable,
                                  double minPrimaryContrast, double minAccentContrast) {
    }

    record SiteLogo(String contentType, String sha256, InputStream content) {
    }
}
