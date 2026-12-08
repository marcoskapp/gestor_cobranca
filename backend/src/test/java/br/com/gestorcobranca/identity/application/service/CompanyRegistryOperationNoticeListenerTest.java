package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.domain.model.Role;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.RoleRepository;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.shared.events.companyregistry.CompanyRegistryOperationRequested;
import br.com.gestorcobranca.shared.security.Permission;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Texto do aviso aos administradores da plataforma: ação e mês, sem justificativa nem quem pediu. */
class CompanyRegistryOperationNoticeListenerTest {

    private static CompanyRegistryOperationRequested event(String action) {
        return new CompanyRegistryOperationRequested(UUID.randomUUID(), UUID.randomUUID(), Instant.now(),
                UUID.randomUUID(), action, "2026-11", UUID.randomUUID());
    }

    @Test
    void everyActionHasItsTextWithTheMonth() {
        assertThat(CompanyRegistryOperationNoticeListener.subject("RELEASE")).contains("liberar");
        assertThat(CompanyRegistryOperationNoticeListener.subject("ROLLBACK")).contains("voltar");
        assertThat(CompanyRegistryOperationNoticeListener.subject("RETRY")).contains("tentar de novo");
        assertThat(CompanyRegistryOperationNoticeListener.message(event("ROLLBACK")))
                .contains("11/2026").contains("auditoria").contains("em até 1 minuto").doesNotContain("próxima execução");
        assertThat(CompanyRegistryOperationNoticeListener.message(event("RELEASE"))).contains("liberar o mês 11/2026");
    }

    @Test
    void withNoOtherAdministratorNothingIsSentAndASecurityAlertIsLogged() {
        CompanyRegistryOperationRequested event = event("ROLLBACK");
        Role role = mock(Role.class);
        UUID roleId = UUID.randomUUID();
        when(role.isActive()).thenReturn(true);
        when(role.getId()).thenReturn(roleId);
        when(role.getPermissions()).thenReturn(Set.of(Permission.PLATFORM_COMPANY_REGISTRY_MANAGE));
        User requester = mock(User.class);
        when(requester.getId()).thenReturn(event.requestedBy());
        RoleRepository roles = mock(RoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        when(roles.findAll()).thenReturn(List.of(role));
        when(users.findActiveByRoleIds(Set.of(roleId))).thenReturn(List.of(requester));
        IdentityMailer mailer = mock(IdentityMailer.class);
        CompanyRegistryOperationNoticeListener listener = new CompanyRegistryOperationNoticeListener(roles, users,
                mailer, new SimpleMeterRegistry());

        Logger logger = (Logger) LoggerFactory.getLogger(CompanyRegistryOperationNoticeListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            listener.deliver(event);
        } finally {
            logger.detachAppender(appender);
        }
        verify(mailer, never()).sendSecurityAlert(anyString(), anyString(), anyString(), anyString());
        assertThat(appender.list).anySatisfy(e -> {
            assertThat(e.getLevel()).isEqualTo(Level.WARN);
            assertThat(e.getKeyValuePairs()).anySatisfy(kv -> {
                assertThat(kv.key).isEqualTo("event");
                assertThat(kv.value).isEqualTo("companyregistry.operation.unwitnessed");
            });
            assertThat(e.getKeyValuePairs()).anySatisfy(kv -> {
                assertThat(kv.key).isEqualTo("securityAlert");
                assertThat(kv.value).isEqualTo(true);
            });
        });
    }
}
