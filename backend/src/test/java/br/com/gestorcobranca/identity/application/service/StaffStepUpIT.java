package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.RoleRepository;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.identity.domain.service.Totp;
import br.com.gestorcobranca.identity.domain.service.TotpTestCodes;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.CreateTenantCommand;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.security.StaffStepUp;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.support.IntegrationTest;
import br.com.gestorcobranca.support.TestCnpj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Nova verificação do MFA do usuário interno (ADR 0019; SEG-20261207-10): acerto no passo atual, código repetido
 * recusado sem contar, código errado somando ao bloqueio mesmo com a ação desfeita, bloqueio no limite com as sessões
 * revogadas, sem MFA ativo recusado e finalidade do credor recusada.
 */
class StaffStepUpIT extends IntegrationTest {

    private static final String WRONG_CODE = "12a456";

    @Autowired
    TenantExecution tenantExecution;
    @Autowired
    TenantAdministration tenantAdministration;
    @Autowired
    DefaultRolesSynchronizer synchronizer;
    @Autowired
    StaffStepUp stepUp;
    @Autowired
    RoleRepository roles;
    @Autowired
    UserRepository users;
    @Autowired
    JdbcTemplate jdbcTemplate;

    UUID tenant;

    @BeforeEach
    void setUp() {
        String slug = "stepup-" + UUID.randomUUID().toString().substring(0, 8);
        tenant = tenantExecution.callInTenant(Ids.newId(), "test.setup", () -> tenantAdministration
                .createTenant(new CreateTenantCommand(slug, "Step Up Ltda", "Step Up", TestCnpj.next())).id());
        synchronizer.syncTenant(tenant);
    }

    @Test
    void theCurrentCodeVerifiesOnceAndAReusedCodeIsRefusedWithoutCounting() {
        String secret = Totp.generateSecret();
        UUID userId = user(secret, true);
        long step = TotpTestCodes.stepNow();
        String code = TotpTestCodes.codeAt(secret, step);

        Instant at = asUser(userId, () -> stepUp.verify(code, StepUpPurpose.COMPANY_REGISTRY_ROLLBACK, "rollback:x"));
        assertThat(at).isNotNull();
        assertThatThrownBy(() -> asUser(userId,
                () -> stepUp.verify(code, StepUpPurpose.COMPANY_REGISTRY_ROLLBACK, "rollback:x")))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("staff_step_up.invalid");
        assertThat(load(userId).getFailedAttempts()).isZero();
        assertThat(accessEvents(userId, "MFA_SUCCESS")).isEqualTo(1);
    }

    @Test
    void wrongCodesCountEvenWhenTheActionIsUndoneAndTheFifthLocksAndRevokesTheSessions() {
        String secret = Totp.generateSecret();
        UUID userId = user(secret, true);
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> asUser(userId,
                    () -> stepUp.verify(WRONG_CODE, StepUpPurpose.COMPANY_REGISTRY_RELEASE, "release:x")))
                    .isInstanceOf(BusinessRuleException.class);
        }
        assertThat(load(userId).getFailedAttempts()).isEqualTo(4);
        assertThatThrownBy(() -> asUser(userId,
                () -> stepUp.verify(WRONG_CODE, StepUpPurpose.COMPANY_REGISTRY_RELEASE, "release:x")))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(load(userId).isLocked(Instant.now())).isTrue();
        assertThat(accessEvents(userId, "LOGIN_BLOCKED")).isEqualTo(1);
        // bloqueada: nem o código certo passa
        assertThatThrownBy(() -> asUser(userId, () -> stepUp.verify(TotpTestCodes.current(secret, Instant.now()),
                StepUpPurpose.COMPANY_REGISTRY_RELEASE, "release:x"))).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void withoutMfaOrWithACreditorPurposeTheVerificationIsRefused() {
        UUID withoutMfa = user(null, false);
        assertThatThrownBy(() -> asUser(withoutMfa,
                () -> stepUp.verify("123456", StepUpPurpose.COMPANY_REGISTRY_RETRY, "retry:x")))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("staff_step_up.mfa_required");

        String secret = Totp.generateSecret();
        UUID userId = user(secret, true);
        assertThatThrownBy(() -> asUser(userId, () -> stepUp.verify(TotpTestCodes.current(secret, Instant.now()),
                StepUpPurpose.PAYMENT_REPORT, "x"))).isInstanceOf(ScopeAccessDeniedException.class);
        // fora de uma transação da ação, nada é verificado
        assertThatThrownBy(() -> stepUp.verify("123456", StepUpPurpose.COMPANY_REGISTRY_RETRY, "retry:x"))
                .isInstanceOf(RuntimeException.class);
    }

    private UUID user(String secret, boolean mfa) {
        return tenantExecution.callInTenant(tenant, "test.setup", () -> {
            User user = new User("Pessoa da Plataforma", UUID.randomUUID() + "@stepup.test", null);
            user.assignRoles(Set.of(roles.findByCode(DefaultRoles.OPERADOR).orElseThrow().getId()));
            user.defineCreditorScope(true, Set.of());
            user.definePassword("{noop}nao-usada-no-teste", Instant.now());
            if (mfa) {
                user.startMfaEnrollment(secret);
                // passo antigo: o código do passo atual continua aceito no teste
                user.confirmMfaEnrollment(Instant.now(), 1);
            }
            return users.save(user).getId();
        });
    }

    private <T> T asUser(UUID userId, java.util.function.Supplier<T> action) {
        return tenantExecution.callAs(new Actor(Actor.ActorType.USER, userId, tenant, Ids.newId(), "Pessoa",
                Set.of(), CreditorScope.ALL), action);
    }

    private User load(UUID id) {
        return tenantExecution.callInTenant(tenant, "test", () -> users.findById(id).orElseThrow());
    }

    private long accessEvents(UUID userId, String type) {
        return tenantExecution.callInTenant(tenant, "test", () -> jdbcTemplate.queryForObject("""
                select count(*) from shared.access_log
                 where tenant_id = ? and actor_id = ? and event_type = ? and details ->> 'stepUp' = 'true'""",
                Long.class, tenant, userId, type));
    }
}
