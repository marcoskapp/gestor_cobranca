package br.com.gestorcobranca.portal.application.service;

import br.com.gestorcobranca.portal.domain.model.PortalConfiguration;
import br.com.gestorcobranca.portal.domain.repository.PortalConfigurationRepository;
import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.identity.application.port.spi.DebtorPortalBrands;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Marca do portal do devedor de um credor para o portal do credor ({@code identity :: spi}, decisão 1703). Sem permissão nem escopo aqui: quem
 * chama ({@code identity}) já conferiu; roda na transação e no tenant de quem chama.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
class DebtorPortalBrandProvider implements DebtorPortalBrands {

    private final PortalConfigurationRepository configurations;
    private final FileStorage fileStorage;

    DebtorPortalBrandProvider(PortalConfigurationRepository configurations, FileStorage fileStorage) {
        this.configurations = configurations;
        this.fileStorage = fileStorage;
    }

    @Override
    public Optional<DebtorBrand> brandOf(UUID creditorId) {
        return configurations.findByCreditorId(creditorId).map(c -> new DebtorBrand(c.isEnabled(), c.getPrimaryColor(),
                c.getAccentColor(), c.getLogoFileKey() != null));
    }

    @Override
    public Optional<byte[]> logoOf(UUID creditorId) {
        Optional<PortalConfiguration> found = configurations.findByCreditorId(creditorId)
                .filter(c -> c.getLogoFileKey() != null);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        try (InputStream in = fileStorage.open(found.get().getLogoFileKey())) {
            // um a mais que o teto: quem chama revalida e recusa o que passar
            return Optional.of(in.readNBytes(BrandingRules.MAX_LOGO_BYTES + 1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
