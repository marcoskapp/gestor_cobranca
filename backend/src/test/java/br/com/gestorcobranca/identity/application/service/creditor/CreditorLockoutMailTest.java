package br.com.gestorcobranca.identity.application.service.creditor;

import br.com.gestorcobranca.identity.application.IdentityProperties;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.CreditorMailBrand;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorUser;
import br.com.gestorcobranca.identity.domain.repository.CreditorAccountRepository;
import br.com.gestorcobranca.identity.domain.repository.CreditorPortalSiteRepository;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases.CreditorView;
import br.com.gestorcobranca.organization.application.port.in.TenantView;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Aviso de bloqueio do login com o endereço e a marca do credor DA CONTA, nunca do pedido (RS-149, RS-160). */
class CreditorLockoutMailTest {

    @Test
    void lockoutMailUsesTheAccountsSiteAndBrand() {
        UUID creditorId = UUID.randomUUID();
        CreditorPortalSiteRepository siteRepository = mock(CreditorPortalSiteRepository.class);
        CreditorPortalSite site = new CreditorPortalSite(creditorId, "loja-b-9x3z");
        site.changeColors("#1F4E79", "#0E7C66");
        when(siteRepository.findByCreditor(creditorId)).thenReturn(Optional.of(site));
        CreditorUseCases creditors = mock(CreditorUseCases.class);
        CreditorView creditor = mock(CreditorView.class);
        when(creditor.tradeName()).thenReturn("Loja B");
        when(creditors.get(creditorId)).thenReturn(creditor);
        CreditorPortalSites sites = new CreditorPortalSites(siteRepository, mock(CreditorPortalGate.class), creditors,
                "https://app.exemplo.test");
        IdentityMailer mailer = mock(IdentityMailer.class);
        IdentityProperties identity = new IdentityProperties(null, new IdentityProperties.Password(12, 5, null), null, null,
                null, null);
        CreditorCredentials credentials = new CreditorCredentials(mock(CreditorAccountRepository.class),
                mock(PasswordEncoder.class), mailer, mock(AuditTrail.class), identity, null, sites, Clock.systemUTC());
        CreditorUser user = new CreditorUser(creditorId, "Bia da Loja", "bia@loja-b.test", CreditorRole.GESTOR,
                UUID.randomUUID(), Instant.now());
        TenantView tenant = new TenantView(UUID.randomUUID(), "aurora", "Aurora", "Aurora Cobranças", null, "ACTIVE", false,
                null, null, false, false, 0);

        credentials.notifyLockout(user, tenant);

        ArgumentCaptor<CreditorMailBrand> brand = ArgumentCaptor.forClass(CreditorMailBrand.class);
        verify(mailer).sendCreditorLockout(eq("bia@loja-b.test"), eq("Bia da Loja"), eq("Aurora Cobranças"),
                eq("https://app.exemplo.test/credor/aurora/loja-b-9x3z/entrar"), brand.capture());
        assertThat(brand.getValue().creditorName()).isEqualTo("Loja B");
        assertThat(brand.getValue().primaryColor()).isEqualTo("#1F4E79");
        assertThat(brand.getValue().hasLogo()).isFalse();

        // sem endereço próprio: a entrada neutra da assessoria e a marca neutra
        when(siteRepository.findByCreditor(creditorId)).thenReturn(Optional.empty());
        credentials.notifyLockout(user, tenant);
        verify(mailer).sendCreditorLockout(any(), any(), any(), eq("https://app.exemplo.test/credor/aurora/entrar"),
                eq(CreditorMailBrand.NEUTRAL));
    }
}
