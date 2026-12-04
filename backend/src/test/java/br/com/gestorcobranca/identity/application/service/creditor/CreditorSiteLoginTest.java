package br.com.gestorcobranca.identity.application.service.creditor;

import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication.CreditorClient;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication.CreditorLoginResult;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication.LoginStatus;
import br.com.gestorcobranca.identity.application.port.out.CreditorLoginThrottle;
import br.com.gestorcobranca.identity.application.port.out.CreditorTokenIssuer;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorUser;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorUserStatus;
import br.com.gestorcobranca.identity.domain.repository.CreditorAccountRepository;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantView;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.security.AuthenticationFailedException;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.ThrottlePolicy;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Entrada pelo endereço do credor (RS-147): em todo ramo há exatamente uma conferência de senha (o mesmo custo); o
 * endereço que não é o do credor da conta recusa como a senha errada, sem contar tentativa na conta e sem o endereço
 * no log de acesso.
 */
class CreditorSiteLoginTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final String TENANT_SLUG = "aurora";

    private final TenantAdministration tenants = mock(TenantAdministration.class);
    private final TenantExecution tenantExecution = mock(TenantExecution.class);
    private final CreditorAccountRepository accounts = mock(CreditorAccountRepository.class);
    private final CreditorPortalGate gate = mock(CreditorPortalGate.class);
    private final CreditorPortalSites sites = mock(CreditorPortalSites.class);
    private final CreditorTokenIssuer tokenIssuer = mock(CreditorTokenIssuer.class);
    private final CreditorLoginThrottle throttle = mock(CreditorLoginThrottle.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final AccessLogger accessLogger = mock(AccessLogger.class);

    private final UUID tenantId = UUID.randomUUID();
    private final UUID creditorA = UUID.randomUUID();
    private final UUID creditorB = UUID.randomUUID();
    private CreditorUser personOfB;
    private CreditorAuthenticationService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");
        when(tenants.findBySlug(TENANT_SLUG)).thenReturn(Optional.of(new TenantView(tenantId, TENANT_SLUG, "Aurora",
                "Aurora Cobranças", null, "ACTIVE", false, null, null, false, false, 0)));
        when(tenantExecution.callInTenant(any(), any(), any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(2)).get());
        when(throttle.update(any(), any(), any())).thenReturn(ThrottlePolicy.State.fresh(NOW));
        when(tokenIssuer.issueStepToken(any(), any(), any())).thenReturn("etapa");
        personOfB = mock(CreditorUser.class);
        when(personOfB.getId()).thenReturn(UUID.randomUUID());
        when(personOfB.getTenantId()).thenReturn(tenantId);
        when(personOfB.getCreditorId()).thenReturn(creditorB);
        when(personOfB.getStatus()).thenReturn(CreditorUserStatus.ACTIVE);
        when(personOfB.canAuthenticate(any())).thenReturn(true);
        when(personOfB.getPasswordHash()).thenReturn("real-hash");
        when(gate.isOpen(any())).thenReturn(true);
        service = new CreditorAuthenticationService(tenants, tenantExecution, accounts, mock(CreditorSessions.class),
                mock(CreditorCredentials.class), gate, sites, mock(FileStorage.class), tokenIssuer, throttle,
                mock(BlindIndex.class), passwordEncoder, mock(IdentityMailer.class), accessLogger, mock(AuditTrail.class),
                mock(BusinessEventLogger.class), mock(CurrentActor.class), null, null, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void siteOfAnotherCreditorIsRefusedLikeAWrongPasswordWithoutCountingAFailure() {
        when(accounts.findUserByEmailForUpdate("bia@loja-b.test")).thenReturn(Optional.of(personOfB));
        when(sites.open("banco-a-7k2p")).thenReturn(Optional.of(new CreditorPortalSite(creditorA, "banco-a-7k2p")));

        assertThatThrownBy(() -> login("banco-a-7k2p", "bia@loja-b.test"))
                .isInstanceOf(AuthenticationFailedException.class)
                .hasMessage(AuthenticationFailedException.invalidCredentials().getMessage());

        verify(passwordEncoder, times(1)).matches("senha", "dummy-hash");
        verify(passwordEncoder, never()).matches("senha", "real-hash");
        verify(personOfB, never()).registerFailure(any(), any());
        verify(accounts, never()).saveUser(any());
        verify(throttle, times(2)).update(any(), any(), any()); // pedido + falha por IP
        assertThat(lastReason()).isEqualTo("creditor_site_mismatch").doesNotContain("banco-a");
    }

    @Test
    void unknownSiteIsRefusedTheSameWayAndNeverFallsBackToTheNeutralEntry() {
        when(accounts.findUserByEmailForUpdate("bia@loja-b.test")).thenReturn(Optional.of(personOfB));
        when(sites.open("nao-existe")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> login("nao-existe", "bia@loja-b.test"))
                .hasMessage(AuthenticationFailedException.invalidCredentials().getMessage());
        verify(passwordEncoder, times(1)).matches(any(), any());
        verify(personOfB, never()).registerFailure(any(), any());
    }

    @Test
    void unknownPersonOnASiteAlsoCostsOneHash() {
        when(accounts.findUserByEmailForUpdate("ninguem@x.test")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> login("banco-a-7k2p", "ninguem@x.test")).isInstanceOf(AuthenticationFailedException.class);
        verify(passwordEncoder, times(1)).matches(any(), any());
    }

    @Test
    void ownSiteAndTheNeutralEntryGoOnToTheSecondFactor() {
        when(accounts.findUserByEmailForUpdate("bia@loja-b.test")).thenReturn(Optional.of(personOfB));
        when(sites.open("loja-b-9x3z")).thenReturn(Optional.of(new CreditorPortalSite(creditorB, "loja-b-9x3z")));
        when(passwordEncoder.matches("senha", "real-hash")).thenReturn(true);

        CreditorLoginResult own = login("loja-b-9x3z", "bia@loja-b.test");
        assertThat(own.status()).isEqualTo(LoginStatus.MFA_REQUIRED);
        verify(passwordEncoder, times(1)).matches(any(), any());

        CreditorLoginResult neutral = login(null, "bia@loja-b.test");
        assertThat(neutral.status()).isEqualTo(LoginStatus.MFA_REQUIRED);
        verify(passwordEncoder, times(2)).matches(any(), any());
        verify(sites, times(1)).open(any());
    }

    private CreditorLoginResult login(String site, String email) {
        return service.login(TENANT_SLUG, site, email, "senha", new CreditorClient("203.0.113.9", "teste"));
    }

    private String lastReason() {
        ArgumentCaptor<AccessEvent> events = ArgumentCaptor.forClass(AccessEvent.class);
        verify(accessLogger, atLeastOnce()).log(events.capture());
        AccessEvent last = events.getValue();
        assertThat(last.details().values()).noneMatch(v -> v.contains("banco-a") || v.contains("nao-existe"));
        return last.details().get("reason");
    }
}
