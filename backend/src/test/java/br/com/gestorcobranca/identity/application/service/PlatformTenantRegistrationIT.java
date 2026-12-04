package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning;
import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning.ProvisionTenantCommand;
import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning.ProvisionedTenant;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.CorrectRegistrationCommand;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.CreateTenantCommand;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.TenantRegistration;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.UpdateTenantSettingsCommand;
import br.com.gestorcobranca.organization.application.port.in.TenantView;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.DomainException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.support.IntegrationTest;
import br.com.gestorcobranca.support.TestCnpj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalTime;
import java.util.EnumSet;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Correção do cadastro da assessoria pela plataforma (decisões 1800–1803): só a plataforma, alvo diferente dela, versão
 * lida, motivo, CNPJ só CNPJ e único, identificador só antes do primeiro uso, auditoria nas duas trilhas e aviso por
 * evento; suspensão e reativação também na trilha da assessoria.
 */
class PlatformTenantRegistrationIT extends IntegrationTest {

    private static final String PLATFORM_CNPJ = "11.444.777/0001-61";

    @Autowired
    TenantExecution tenantExecution;
    @Autowired
    TenantAdministration tenants;
    @Autowired
    TenantProvisioning provisioning;
    @Autowired
    UserRepository users;
    @Autowired
    CredentialService credentialService;
    @Autowired
    JdbcTemplate jdbc;

    TenantView platform;
    Actor platformAdmin;

    @BeforeEach
    void setUp() {
        platform = tenantExecution.callInTenant(Ids.newId(), "test.setup",
                () -> tenants.ensurePlatformTenant(PLATFORM_CNPJ).tenant());
        platformAdmin = new Actor(Actor.ActorType.USER, Ids.newId(), platform.id(), Ids.newId(), "plataforma",
                EnumSet.of(Permission.TENANT_MANAGE), CreditorScope.ALL);
    }

    @Test
    void correctsNamesAndCnpjWithBothTrailsAndNotice() throws Exception {
        ProvisionedTenant agency = provision("corr");
        UUID tenant = agency.tenant().id();
        TenantRegistration before = as(platformAdmin, () -> tenants.registration(tenant));
        assertThat(before.tenant().slug()).isEqualTo(agency.tenant().slug());
        assertThat(before.slugEditable()).isTrue();
        assertThat(count("select count(*) from shared.access_log where event_type = 'PLATFORM_TENANT_DATA_VIEWED' "
                + "and tenant_id = ? and details ->> 'targetTenantId' = ?", platform.id(), tenant.toString()))
                .isEqualTo(1);

        String cnpj = TestCnpj.next();
        TenantView corrected = as(platformAdmin, () -> tenants.correctRegistration(tenant, new CorrectRegistrationCommand(
                before.tenant().version(), before.tenant().slug(), "Assessoria Corrigida Ltda", "Corrigida", cnpj,
                "  Razão social com erro de digitação no provisionamento  ")));
        assertThat(corrected.legalName()).isEqualTo("Assessoria Corrigida Ltda");
        assertThat(corrected.tradeName()).isEqualTo("Corrigida");
        assertThat(corrected.cnpj()).isEqualTo(cnpj.replaceAll("\\D", ""));
        assertThat(corrected.slug()).isEqualTo(before.tenant().slug());
        assertThat(corrected.version()).isGreaterThan(before.tenant().version());

        // trilha da plataforma (quem, onde e por quê) e trilha da assessoria (intervenção visível, com o usuário)
        assertThat(inTenant(platform.id(), () -> jdbc.queryForObject("""
                select reason from shared.audit_event where tenant_id = ? and action = 'tenant.registration_corrected'
                   and entity_id = ?""", String.class, platform.id(), tenant)))
                .isEqualTo("Razão social com erro de digitação no provisionamento");
        assertThat(inTenant(tenant, () -> jdbc.queryForObject("""
                select metadata ->> 'requestedByPlatformUserId' from shared.audit_event
                 where tenant_id = ? and action = 'tenant.registration_corrected_by_platform'
                   and after_state ->> 'legalName' = 'Assessoria Corrigida Ltda'
                   and after_state ->> 'cnpj' is not null and after_state ->> 'slug' is null""", String.class, tenant)))
                .isEqualTo(platformAdmin.id().toString());
        awaitNotice(tenant);

        // sem diferença: nada é gravado nem auditado
        long audits = count("select count(*) from shared.audit_event where action like 'tenant.registration_corrected%'");
        TenantView same = as(platformAdmin, () -> tenants.correctRegistration(tenant, new CorrectRegistrationCommand(
                corrected.version(), corrected.slug(), corrected.legalName(), corrected.tradeName(),
                corrected.cnpj(), "conferência")));
        assertThat(same.version()).isEqualTo(corrected.version());
        assertThat(count("select count(*) from shared.audit_event where action like 'tenant.registration_corrected%'"))
                .isEqualTo(audits);
    }

    @Test
    void cnpjIsOnlyCnpjAndUniqueAndTheVersionMustMatch() {
        ProvisionedTenant first = provision("cnpj-a");
        ProvisionedTenant second = provision("cnpj-b");
        TenantView target = second.tenant();

        // CNPJ de outra assessoria: 409
        assertCode(() -> correct(target, target.slug(), first.tenant().cnpj()), "tenant.cnpj_taken");
        // CPF válido no campo CNPJ e CNPJ com letra: recusados (nunca reduzidos aos dígitos)
        assertCode(() -> correct(target, target.slug(), "529.982.247-25"), "document.invalid");
        assertCode(() -> correct(target, target.slug(), "12.ABC.345/0001-00"), "document.invalid");
        // provisionar com CNPJ já usado: 409
        assertThatThrownBy(() -> provision("cnpj-c", first.tenant().cnpj()))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ConflictException) e).code()).isEqualTo("tenant.cnpj_taken"));

        // a assessoria editou o próprio cadastro depois que a plataforma leu: a versão lida é recusada (409)
        UUID tenant = target.id();
        UUID admin = second.adminUserId();
        activate(tenant, admin);
        Actor agencyAdmin = new Actor(Actor.ActorType.USER, admin, tenant, Ids.newId(), "admin",
                EnumSet.of(Permission.ORG_SETTINGS_MANAGE), CreditorScope.ALL);
        TenantView read = as(platformAdmin, () -> tenants.registration(tenant)).tenant();
        as(agencyAdmin, () -> tenants.updateCurrentTenant(new UpdateTenantSettingsCommand(read.version(),
                "Nome Escolhido pela Assessoria", read.tradeName(), LocalTime.of(8, 0), LocalTime.of(20, 0), true,
                false)));
        assertCode(() -> as(platformAdmin, () -> tenants.correctRegistration(tenant, new CorrectRegistrationCommand(
                read.version(), read.slug(), "Outro Nome", read.tradeName(), read.cnpj(), "correção"))),
                "tenant.stale");
        assertThat(as(platformAdmin, () -> tenants.registration(tenant)).tenant().legalName())
                .isEqualTo("Nome Escolhido pela Assessoria");
        // e o contrário: a assessoria com a versão antiga também é recusada
        assertCode(() -> as(agencyAdmin, () -> tenants.updateCurrentTenant(new UpdateTenantSettingsCommand(
                read.version(), "Outro", read.tradeName(), LocalTime.of(8, 0), LocalTime.of(20, 0), true, false))),
                "tenant.stale");
    }

    @Test
    void slugChangesOnlyBeforeTheFirstUse() {
        ProvisionedTenant agency = provision("ident");
        UUID tenant = agency.tenant().id();
        String newSlug = "ident-novo-" + suffix();

        // reservado, ocupado por outra assessoria e formato inválido
        assertCode(() -> correct(agency.tenant(), "credor", agency.tenant().cnpj()), "tenant.slug_reserved");
        ProvisionedTenant other = provision("ident-outra");
        assertCode(() -> correct(agency.tenant(), other.tenant().slug(), agency.tenant().cnpj()), "tenant.slug_taken");

        // sem uso (administrador só convidado): troca; o login passa a valer pelo novo e o antigo deixa de existir
        TenantView changed = correct(agency.tenant(), "  " + newSlug.toUpperCase() + " ", agency.tenant().cnpj());
        assertThat(changed.slug()).isEqualTo(newSlug);
        assertThat(tenants.findBySlug(newSlug)).map(TenantView::id).hasValue(tenant);
        assertThat(tenants.findBySlug(agency.tenant().slug())).isEmpty();
        assertThat(inTenant(tenant, () -> jdbc.queryForObject("""
                select count(*) from shared.audit_event where tenant_id = ?
                   and action = 'tenant.registration_corrected_by_platform' and after_state ->> 'slug' = ?""",
                Long.class, tenant, newSlug))).isEqualTo(1);

        // depois do primeiro uso (administrador ativado): o identificador não muda mais
        activate(tenant, agency.adminUserId());
        TenantRegistration used = as(platformAdmin, () -> tenants.registration(tenant));
        assertThat(used.slugEditable()).isFalse();
        assertCode(() -> correct(used.tenant(), "ident-tarde-" + suffix(), used.tenant().cnpj()), "tenant.slug_in_use");
        // os demais campos continuam corrigíveis
        TenantView renamed = as(platformAdmin, () -> tenants.correctRegistration(tenant, new CorrectRegistrationCommand(
                used.tenant().version(), used.tenant().slug(), "Razão Nova Ltda", used.tenant().tradeName(),
                used.tenant().cnpj(), "correção")));
        assertThat(renamed.legalName()).isEqualTo("Razão Nova Ltda");
    }

    @Test
    void onlyThePlatformCorrectsAndNeverItsOwnRegistration() {
        ProvisionedTenant agency = provision("perm");
        UUID tenant = agency.tenant().id();
        TenantView view = agency.tenant();

        // TENANT_MANAGE fora do tenant da plataforma: 403 e ACCESS_DENIED
        Actor outsider = new Actor(Actor.ActorType.USER, Ids.newId(), tenant, Ids.newId(), "intruso",
                EnumSet.of(Permission.TENANT_MANAGE), CreditorScope.ALL);
        String deniedSql = "select count(*) from shared.access_log where tenant_id = ? and event_type = 'ACCESS_DENIED' "
                + "and details ->> 'reason' = 'platform_tenant_required'";
        long denied = inTenant(tenant, () -> jdbc.queryForObject(deniedSql, Long.class, tenant));
        assertThatThrownBy(() -> as(outsider, () -> tenants.correctRegistration(tenant, new CorrectRegistrationCommand(
                view.version(), view.slug(), "X", "X", view.cnpj(), "x")))).isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> as(outsider, () -> tenants.registration(tenant)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> as(outsider, () -> tenants.changeTenantStatus(tenant, false, "x")))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThat(inTenant(tenant, () -> jdbc.queryForObject(deniedSql, Long.class, tenant))).isEqualTo(denied + 3);
        // sem a permissão: 403
        Actor withoutPermission = new Actor(Actor.ActorType.USER, Ids.newId(), platform.id(), Ids.newId(), "p",
                EnumSet.of(Permission.USER_VIEW), CreditorScope.ALL);
        assertThatThrownBy(() -> as(withoutPermission, () -> tenants.registration(tenant)))
                .isInstanceOf(ScopeAccessDeniedException.class);

        // o tenant da plataforma e um id inexistente: 404
        assertThatThrownBy(() -> as(platformAdmin, () -> tenants.registration(platform.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> as(platformAdmin, () -> tenants.correctRegistration(platform.id(),
                new CorrectRegistrationCommand(platform.version(), platform.slug(), "Outra", "Outra", platform.cnpj(),
                        "x")))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> as(platformAdmin, () -> tenants.registration(Ids.newId())))
                .isInstanceOf(ResourceNotFoundException.class);

        // motivo obrigatório
        assertCode(() -> as(platformAdmin, () -> tenants.correctRegistration(tenant, new CorrectRegistrationCommand(
                view.version(), view.slug(), "Outra Ltda", view.tradeName(), view.cnpj(), "   "))),
                "tenant.reason_required");
    }

    @Test
    void suspensionAndReactivationAppearInTheAgencyTrail() {
        ProvisionedTenant agency = provision("susp");
        UUID tenant = agency.tenant().id();
        as(platformAdmin, () -> tenants.changeTenantStatus(tenant, false, "inadimplência"));
        as(platformAdmin, () -> tenants.changeTenantStatus(tenant, true, "regularizado"));
        assertThat(inTenant(tenant, () -> jdbc.queryForList("""
                select after_state ->> 'status' from shared.audit_event
                 where tenant_id = ? and action = 'tenant.status_changed_by_platform'
                   and metadata ->> 'requestedByPlatformUserId' = ? order by seq""", String.class, tenant,
                platformAdmin.id().toString()))).containsExactly("SUSPENDED", "ACTIVE");
        // a trilha da plataforma continua com a ação e o motivo
        assertThat(inTenant(platform.id(), () -> jdbc.queryForList("""
                select reason from shared.audit_event where tenant_id = ? and action = 'tenant.status_changed'
                   and entity_id = ? order by seq""", String.class, platform.id(), tenant)))
                .containsExactly("inadimplência", "regularizado");
    }

    @Test
    void createTenantKeepsCpfOutOfTheCnpjField() {
        assertCode(() -> tenantExecution.callAs(platformAdmin, () -> tenants.createTenant(new CreateTenantCommand(
                "cpf-" + suffix(), "Pessoa", "Pessoa", "529.982.247-25"))), "document.invalid");
    }

    // ------------------------------------------------------------------ apoio

    private TenantView correct(TenantView current, String slug, String cnpj) {
        TenantView fresh = as(platformAdmin, () -> tenants.registration(current.id())).tenant();
        return as(platformAdmin, () -> tenants.correctRegistration(current.id(), new CorrectRegistrationCommand(
                fresh.version(), slug, fresh.legalName(), fresh.tradeName(), cnpj, "correção do cadastro")));
    }

    private ProvisionedTenant provision(String prefix) {
        return provision(prefix, TestCnpj.next());
    }

    private ProvisionedTenant provision(String prefix, String cnpj) {
        String slug = prefix + "-" + suffix();
        return as(platformAdmin, () -> provisioning.provision(new ProvisionTenantCommand(slug, "Assessoria " + prefix,
                prefix, cnpj, "Admin " + prefix, "admin@" + slug + ".test")));
    }

    private void activate(UUID tenant, UUID admin) {
        inTenant(tenant, () -> {
            User user = users.findById(admin).orElseThrow();
            credentialService.changePassword(user, "Senha-Forte-2026!x");
            return null;
        });
    }

    private void awaitNotice(UUID tenant) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        long consumed = 0;
        while (System.currentTimeMillis() < deadline && consumed == 0) {
            consumed = inTenant(tenant, () -> jdbc.queryForObject("""
                    select count(*) from shared.consumed_event where consumer = 'identity.tenant-registration-notice'
                       and tenant_id = ?""", Long.class, tenant));
            if (consumed == 0) {
                Thread.sleep(100);
            }
        }
        assertThat(consumed).as("aviso consumido pelo identity").isEqualTo(1);
    }

    private static void assertCode(Supplier<?> action, String code) {
        assertThatThrownBy(action::get).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(code));
    }

    private long count(String sql, Object... args) {
        return inTenant(platform.id(), () -> {
            Long value = jdbc.queryForObject(sql, Long.class, args);
            return value == null ? 0L : value;
        });
    }

    private <T> T inTenant(UUID tenant, Supplier<T> action) {
        return tenantExecution.callInTenant(tenant, "test", action);
    }

    private <T> T as(Actor actor, Supplier<T> action) {
        return tenantExecution.callAs(actor, action);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

}
