package br.com.gestorcobranca.identity;

import br.com.gestorcobranca.identity.application.port.in.AuthenticationUseCases;
import br.com.gestorcobranca.identity.application.port.in.AuthenticationUseCases.ClientInfo;
import br.com.gestorcobranca.identity.application.port.in.AuthenticationUseCases.LoginCommand;
import br.com.gestorcobranca.identity.application.port.in.AuthenticationUseCases.LoginResult;
import br.com.gestorcobranca.identity.application.port.in.AuthenticationUseCases.LoginStatus;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalAdministration;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalAdministration.InviteCommand;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.CreditorPortalSiteView;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.SiteCommand;
import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning;
import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning.ProvisionTenantCommand;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.CreditorMailBrand;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.RoleRepository;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.identity.domain.service.Totp;
import br.com.gestorcobranca.identity.domain.service.TotpTestCodes;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases.CreditorCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalConfigurationUseCases;
import br.com.gestorcobranca.portal.application.port.in.PortalConfigurationUseCases.ConfigurationCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalConfigurationUseCases.LogoUpload;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.zip.CRC32;
import br.com.gestorcobranca.support.TestCnpj;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

/**
 * Marca própria por credor no portal do credor: cadastro pela assessoria (perfis, escopo, endereço reservado, em uso e
 * aposentado), marca pública neutra igual para toda recusa (RS-144), logotipo servido pela aplicação sem metadados
 * (RS-145/154), entrada pelo endereço do credor (RS-147), links e marca dos e-mails pela conta (RS-149/150/160) e a
 * cópia da marca do portal do devedor (RS-155), com auditoria do antes e do depois (RS-156).
 */
class CreditorPortalBrandingIT extends IntegrationTest {

    private static final String PASSWORD = "Senha-forte-do-credor-2026";

    @MockitoBean
    IdentityMailer mailer;
    @Autowired
    TenantProvisioning provisioning;
    @Autowired
    TenantExecution tenantExecution;
    @Autowired
    CreditorUseCases creditors;
    @Autowired
    CreditorPortalAdministration administration;
    @Autowired
    CreditorPortalSiteAdministration sites;
    @Autowired
    PortalConfigurationUseCases debtorPortal;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    AuthenticationUseCases internalAuth;
    @Autowired
    RoleRepository roles;
    @Autowired
    UserRepository users;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    JsonMapper json;
    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private UUID tenant;
    private String tenantSlug;
    private UUID admin;
    private UUID creditorA;
    private UUID creditorB;
    private String slugA;
    private String slugB;

    @BeforeEach
    void setUp() {
        tenantSlug = "marca-" + UUID.randomUUID().toString().substring(0, 8);
        TenantProvisioning.ProvisionedTenant provisioned = tenantExecution.callInTenant(Ids.newId(), "test.setup",
                () -> provisioning.provision(new ProvisionTenantCommand(tenantSlug, "Assessoria Marca Ltda", "Marca",
                        TestCnpj.next(), "Admin", "admin@" + tenantSlug + ".test")));
        tenant = provisioned.tenant().id();
        admin = provisioned.adminUserId();
        creditorA = system(() -> creditors.create(new CreditorCommand("Banco A S.A.", "Banco A", "11.222.333/0001-81",
                null, null)).id());
        creditorB = system(() -> creditors.create(new CreditorCommand("Loja B S.A.", "Loja B", "45.997.418/0001-53",
                null, null)).id());
        slugA = "banco-a-" + suffix();
        slugB = "loja-b-" + suffix();
        asAdmin(() -> administration.enable(creditorA));
        asAdmin(() -> administration.enable(creditorB));
        asAdmin(() -> sites.save(creditorA, new SiteCommand(slugA, "#1F4E79", "#0E7C66")));
        asAdmin(() -> sites.save(creditorB, new SiteCommand(slugB, null, null)));
        clearInvocations(mailer);
    }

    @Test
    void cadastroPorPerfilEscopoEEnderecoIndisponivel() {
        CreditorPortalSiteView view = asAdmin(() -> sites.site(creditorA));
        assertThat(view.configured()).isTrue();
        assertThat(view.slug()).isEqualTo(slugA);
        assertThat(view.address()).endsWith("/credor/" + tenantSlug + "/" + slugA + "/entrar");
        assertThat(view.neutralAddress()).endsWith("/credor/" + tenantSlug + "/entrar");
        assertThat(view.portalEnabled()).isTrue();
        // o gestor administra; financeiro, operador e auditor não (sem CREDITOR_PORTAL_MANAGE)
        assertThat(as(DefaultRoles.GESTOR, () -> sites.site(creditorA)).slug()).isEqualTo(slugA);
        for (String role : List.of(DefaultRoles.FINANCEIRO, DefaultRoles.OPERADOR, DefaultRoles.AUDITOR)) {
            assertThatThrownBy(() -> as(role, () -> sites.site(creditorA))).isInstanceOf(ScopeAccessDeniedException.class);
            assertThatThrownBy(() -> as(role, () -> sites.save(creditorA, new SiteCommand(slugA, null, null))))
                    .isInstanceOf(ScopeAccessDeniedException.class);
        }
        // credor fora do escopo: 404 (nem diz que existe)
        Actor onlyB = actor(DefaultRoles.GESTOR, CreditorScope.of(Set.of(creditorB)));
        assertThatThrownBy(() -> tenantExecution.callAs(onlyB, () -> sites.site(creditorA)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> tenantExecution.callAs(onlyB, () -> sites.save(creditorA, new SiteCommand("x-y-z", null, null))))
                .isInstanceOf(ResourceNotFoundException.class);

        // reservado, em uso e aposentado: o mesmo 409 genérico; formato e contraste: 422
        for (String unavailable : List.of("entrar", "sites", "admin", slugA)) {
            assertThatThrownBy(() -> asAdmin(() -> sites.save(creditorB, new SiteCommand(unavailable, null, null))))
                    .isInstanceOf(ConflictException.class).hasMessage("Endereço indisponível. Escolha outro.")
                    .hasFieldOrPropertyWithValue("code", "creditor_portal.site_unavailable");
        }
        assertThatThrownBy(() -> asAdmin(() -> sites.save(creditorB, new SiteCommand("Loja_B", null, null))))
                .hasFieldOrPropertyWithValue("code", "portal.slug_invalid");
        assertThatThrownBy(() -> asAdmin(() -> sites.save(creditorB, new SiteCommand(slugB, "#FFFF00", "#0E7C66"))))
                .hasFieldOrPropertyWithValue("code", "portal.color_contrast_insufficient");
        assertThatThrownBy(() -> asAdmin(() -> sites.save(creditorB, new SiteCommand(slugB, "#1F4E79", null))))
                .hasFieldOrPropertyWithValue("code", "creditor_portal.colors_pair");

        // A troca de endereço: o antigo fica aposentado (B não o pega), A pode voltar a ele
        String novoA = "banco-a-novo-" + suffix();
        asAdmin(() -> sites.save(creditorA, new SiteCommand(novoA, "#1F4E79", "#0E7C66")));
        assertThatThrownBy(() -> asAdmin(() -> sites.save(creditorB, new SiteCommand(slugA, null, null))))
                .isInstanceOf(ConflictException.class).hasFieldOrPropertyWithValue("code", "creditor_portal.site_unavailable");
        // endereço antigo responde neutro (decisão 1704), o novo com a marca
        assertThat(brand(slugA).json().get("brand").isNull()).isTrue();
        assertThat(brand(novoA).json().get("brand").get("primaryColor").asString()).isEqualTo("#1F4E79");
        asAdmin(() -> sites.save(creditorA, new SiteCommand(slugA, "#1F4E79", "#0E7C66")));
        assertThat(brand(slugA).json().get("brand").isNull()).isFalse();

        // auditoria com o antes e o depois
        String change = system(() -> jdbcTemplate.queryForObject("select before_state::text || ' ' || after_state::text "
                + "from shared.audit_event where tenant_id = ? and action = 'creditor_portal.site_changed' "
                + "and creditor_id = ? order by seq desc limit 1", String.class, tenant, creditorA));
        assertThat(change).contains(novoA).contains(slugA);

        // credor inativo: não escreve
        system(() -> creditors.changeStatus(creditorB, false));
        assertThatThrownBy(() -> asAdmin(() -> sites.save(creditorB, new SiteCommand(slugB, null, null))))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void marcaPublicaNeutraIgualParaTodaRecusaELogotipoSemMetadados() {
        // C sem liberação, D com o portal desativado, E inativo — todos com endereço salvo
        UUID creditorC = newCreditor("Credor C S.A.", "Credor C", "98.765.432/0001-98");
        UUID creditorD = newCreditor("Credor D S.A.", "Credor D", "87.654.321/0001-98");
        UUID creditorE = newCreditor("Credor E S.A.", "Credor E", "76.543.210/0001-98");
        String slugC = "credor-c-" + suffix();
        String slugD = "credor-d-" + suffix();
        String slugE = "credor-e-" + suffix();
        asAdmin(() -> sites.save(creditorC, new SiteCommand(slugC, "#5B2C83", "#0B6E4F")));
        asAdmin(() -> administration.enable(creditorD));
        asAdmin(() -> sites.save(creditorD, new SiteCommand(slugD, "#5B2C83", "#0B6E4F")));
        asAdmin(() -> administration.disable(creditorD));
        asAdmin(() -> administration.enable(creditorE));
        asAdmin(() -> sites.save(creditorE, new SiteCommand(slugE, "#5B2C83", "#0B6E4F")));
        system(() -> creditors.changeStatus(creditorE, false));

        Response unknown = brand("nao-existe-" + suffix());
        assertThat(unknown.status()).isEqualTo(200);
        assertThat(unknown.json().get("name").asString()).isEqualTo("Marca");
        assertThat(unknown.json().get("brand").isNull()).isTrue();
        for (String neutral : List.of(slugC, slugD, slugE, "Formato_Invalido", "ab")) {
            Response other = brand(neutral);
            assertThat(other.status()).as(neutral).isEqualTo(200);
            assertThat(other.body()).as(neutral).isEqualTo(unknown.body());
            assertThat(other.headers().firstValue("Cache-Control")).as(neutral).isEqualTo(unknown.headers().firstValue("Cache-Control"));
            assertThat(other.headers().firstValue("Content-Type")).as(neutral).isEqualTo(unknown.headers().firstValue("Content-Type"));
        }
        assertThat(unknown.headers().firstValue("Cache-Control")).hasValue("no-cache");
        assertThat(unknown.headers().firstValue("X-Robots-Tag")).hasValue("noindex, nofollow");
        // assessoria desconhecida: 404
        assertThat(call(get("/api/creditor/v1/sites/nao-existe-" + suffix() + "/" + slugA), null).status()).isEqualTo(404);

        // a marca de A: sem ids, CNPJ, razão social nem o endereço
        Response branded = brand(slugA);
        assertThat(branded.json().get("brand").get("creditorName").asString()).isEqualTo("Banco A");
        assertThat(branded.body()).doesNotContain(creditorA.toString()).doesNotContain(tenant.toString())
                .doesNotContain("11.222.333").doesNotContain("11222333").doesNotContain("S.A.").doesNotContain(slugA)
                .doesNotContain("logoFileKey").doesNotContain("tenants/");

        // logotipo com texto e EXIF: gravado e servido sem eles, com os cabeçalhos do RS-145
        assertThat(call(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugA + "/logo"), null).status()).isEqualTo(404);
        CreditorPortalSiteView withLogo = asAdmin(() -> sites.uploadLogo(creditorA, new ByteArrayInputStream(pngWithMetadata())));
        assertThat(withLogo.hasLogo()).isTrue();
        String version = brand(slugA).json().get("brand").get("logoVersion").asString();
        assertThat(version).hasSize(12).isEqualTo(withLogo.logoSha256().substring(0, 12));
        HttpResponse<byte[]> logo = raw(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugA + "/logo?v=" + version));
        assertThat(logo.statusCode()).isEqualTo(200);
        assertThat(new String(logo.body(), StandardCharsets.ISO_8859_1)).doesNotContain("Pessoa Real").doesNotContain("tEXt");
        HttpHeaders h = logo.headers();
        assertThat(h.firstValue("Content-Type")).hasValue("image/png");
        assertThat(h.firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(h.firstValue("Content-Security-Policy")).hasValue("default-src 'none'; sandbox");
        assertThat(h.firstValue("Content-Disposition")).hasValue("inline");
        assertThat(h.firstValue("Cross-Origin-Resource-Policy")).hasValue("same-origin");
        assertThat(h.firstValue("Cache-Control")).hasValue("max-age=300, public");
        assertThat(h.firstValue("ETag")).hasValue("\"" + withLogo.logoSha256() + "\"");
        // marca neutra, portal desativado ou sem logotipo: o mesmo 404
        assertThat(call(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugD + "/logo"), null).status()).isEqualTo(404);
        assertThat(call(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugB + "/logo"), null).status()).isEqualTo(404);
        // desativar o portal de A: neutro na chamada seguinte (sem cache — RS-158)
        asAdmin(() -> administration.disable(creditorA));
        assertThat(brand(slugA).body()).isEqualTo(unknown.body());
        assertThat(call(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugA + "/logo"), null).status()).isEqualTo(404);
        asAdmin(() -> administration.enable(creditorA));

        // remover o logotipo: auditado com o anterior
        asAdmin(() -> sites.removeLogo(creditorA));
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_portal.logo_removed' "
                + "and before_state::text like '%" + withLogo.logoSha256() + "%'")).isEqualTo(1);
    }

    @Test
    void entradaPeloEnderecoDoCredorELinksPelaConta() {
        // convite de B: o link sai com o endereço de B (lido da conta) e com a marca de B
        String emailB = "bia@loja-b.test";
        asAdmin(() -> administration.invite(creditorB, new InviteCommand("Bia da Loja", emailB, "GESTOR")));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<CreditorMailBrand> mailBrand = ArgumentCaptor.forClass(CreditorMailBrand.class);
        verify(mailer, atLeastOnce()).sendCreditorInvitation(eq(emailB), any(), any(), any(), link.capture(), any(),
                mailBrand.capture());
        assertThat(link.getValue()).contains("/credor/" + tenantSlug + "/" + slugB + "/ativar#token=");
        assertThat(mailBrand.getValue().creditorName()).isEqualTo("Loja B");
        String invitation = link.getValue().substring(link.getValue().indexOf("#token=") + 7);

        // B troca de endereço depois do convite: o convite antigo segue pelo token e a ativação devolve o endereço atual
        String novoB = "loja-b-nova-" + suffix();
        asAdmin(() -> sites.save(creditorB, new SiteCommand(novoB, null, null)));
        Response start = call(post("/api/creditor/v1/auth/activation/start", Map.of("token", invitation)), null);
        assertThat(start.status()).isEqualTo(200);
        assertThat(start.json().get("siteSlug").asString()).isEqualTo(novoB);
        String secret = start.json().get("secret").asString();
        Response activated = call(post("/api/creditor/v1/auth/activation/complete", Map.of("token", invitation,
                "newPassword", PASSWORD, "code", TotpTestCodes.codeAt(secret, TotpTestCodes.stepNow()))), null);
        assertThat(activated.status()).isEqualTo(200);
        assertThat(activated.json().get("me").get("siteSlug").asString()).isEqualTo(novoB);
        assertThat(call(get("/api/creditor/v1/me"), activated.json().get("accessToken").asString()).json()
                .get("siteSlug").asString()).isEqualTo(novoB);

        // entrada: pelo endereço de A, inexistente ou antigo → 401 igual à senha errada, sem contar tentativa na conta
        Response wrongPassword = login(null, emailB, PASSWORD + "-errada");
        assertThat(wrongPassword.status()).isEqualTo(401);
        int failures = failedAttempts(emailB);
        for (String site : List.of(slugA, "nao-existe-" + suffix(), slugB)) {
            Response refused = login(site, emailB, PASSWORD);
            assertThat(refused.status()).as(site).isEqualTo(401);
            assertThat(refused.json().get("code").asString()).isEqualTo(wrongPassword.json().get("code").asString());
            assertThat(refused.json().get("detail").asString()).isEqualTo(wrongPassword.json().get("detail").asString());
        }
        assertThat(failedAttempts(emailB)).isEqualTo(failures);
        assertThat(count("select count(*) from shared.access_log where details->>'reason' = 'creditor_site_mismatch'"))
                .isEqualTo(3);
        assertThat(count("select count(*) from shared.access_log where details::text like '%" + slugA + "%'")).isZero();
        // pelo próprio endereço e pelo neutro: segue para o código do autenticador
        assertThat(login(novoB, emailB, PASSWORD).json().get("status").asString()).isEqualTo("MFA_REQUIRED");
        assertThat(login(null, emailB, PASSWORD).json().get("status").asString()).isEqualTo("MFA_REQUIRED");
        // formato inválido no corpo: 400 da validação (não chega à conta)
        assertThat(login("Loja_B", emailB, PASSWORD).status()).isEqualTo(400);

        // esqueci a senha (pedido feito pelo endereço de A): 202 igual; o e-mail sai com o endereço e a marca de B
        clearInvocations(mailer);
        assertThat(call(post("/api/creditor/v1/auth/password/forgot", Map.of("tenant", tenantSlug, "email", emailB)), null)
                .status()).isEqualTo(202);
        ArgumentCaptor<String> reset = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<CreditorMailBrand> resetBrand = ArgumentCaptor.forClass(CreditorMailBrand.class);
        verify(mailer, atLeastOnce()).sendCreditorPasswordReset(eq(emailB), any(), any(), reset.capture(), any(),
                resetBrand.capture());
        assertThat(reset.getValue()).contains("/credor/" + tenantSlug + "/" + novoB + "/redefinir-senha#token=")
                .doesNotContain(slugA);
        assertThat(resetBrand.getValue().creditorName()).isEqualTo("Loja B");
    }

    @Test
    void copiaDaMarcaDoPortalDoDevedor() throws IOException {
        var config = asAdmin(() -> debtorPortal.create(new ConfigurationCommand(creditorA, "devedor-a-" + suffix(), false,
                "Banco A", "#7B1E3A", "#0B6E4F", Set.of(), Set.of("EMAIL"), null, 48,
                "Aviso de privacidade do portal de autonegociação do Banco A para os devedores, versão de teste.", null)));
        byte[] png = pngWithMetadata();
        asAdmin(() -> debtorPortal.uploadLogo(config.id(), new LogoUpload("logo.png", "image/png", png.length,
                new ByteArrayInputStream(png))));
        // o logotipo do devedor também sai sem metadados (SEG-20261202-08) e a auditoria guarda o anterior (-07)
        String debtorKey = system(() -> jdbcTemplate.queryForObject(
                "select logo_file_key from portal.portal_configuration where id = ?", String.class, config.id()));

        // sem PORTAL_MANAGE e com a marca do devedor ainda não publicada: indisponível
        Actor onlyCreditorPortal = new Actor(Actor.ActorType.USER, admin, tenant, Ids.newId(), DefaultRoles.GESTOR,
                Set.of(Permission.CREDITOR_PORTAL_MANAGE), CreditorScope.ALL);
        assertThat(tenantExecution.callAs(onlyCreditorPortal, () -> sites.site(creditorA)).debtorBrandAvailable()).isFalse();
        assertThatThrownBy(() -> tenantExecution.callAs(onlyCreditorPortal, () -> sites.copyDebtorBrand(creditorA)))
                .hasFieldOrPropertyWithValue("code", "creditor_portal.debtor_brand_unavailable");
        // B não tem portal do devedor
        assertThatThrownBy(() -> asAdmin(() -> sites.copyDebtorBrand(creditorB)))
                .hasFieldOrPropertyWithValue("code", "creditor_portal.debtor_brand_unavailable");

        assertThat(asAdmin(() -> sites.site(creditorA)).debtorBrandAvailable()).isTrue();
        CreditorPortalSiteView copied = asAdmin(() -> sites.copyDebtorBrand(creditorA));
        assertThat(copied.primaryColor()).isEqualTo("#7B1E3A");
        assertThat(copied.accentColor()).isEqualTo("#0B6E4F");
        assertThat(copied.hasLogo()).isTrue();
        String creditorKey = system(() -> jdbcTemplate.queryForObject(
                "select logo_file_key from identity.creditor_portal_site where creditor_id = ?", String.class, creditorA));
        assertThat(creditorKey).isNotEqualTo(debtorKey).contains("creditor-portal-branding");
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_portal.site_copied_from_debtor' "
                + "and metadata->>'copiedFrom' = 'debtor_portal' and before_state::text like '%#1F4E79%'")).isEqualTo(1);
        // depois de publicada, quem não tem PORTAL_MANAGE também pode copiar
        asAdmin(() -> debtorPortal.update(config.id(), new ConfigurationCommand(creditorA, config.slug(), true, "Banco A",
                "#7B1E3A", "#0B6E4F", Set.of(), Set.of("EMAIL"), null, 48,
                "Aviso de privacidade do portal de autonegociação do Banco A para os devedores, versão de teste.", null)));
        assertThat(tenantExecution.callAs(onlyCreditorPortal, () -> sites.site(creditorA)).debtorBrandAvailable()).isTrue();
        assertThat(count("select count(*) from shared.audit_event where action = 'portal.logo_changed' "
                + "and after_state::text like '%logoSha256%'")).isEqualTo(1);
    }

    @Test
    void rotasInternasPorPerfilRevalidacaoESalvarSemMudanca() throws Exception {
        // RS-143 pela HTTP: o financeiro (sem CREDITOR_PORTAL_MANAGE) recebe 403 em todas as rotas; o gestor, 200
        String financeiro = internalToken(DefaultRoles.FINANCEIRO, "fin@" + tenantSlug + ".test");
        String gestor = internalToken(DefaultRoles.GESTOR, "gestor@" + tenantSlug + ".test");
        String base = "/api/v1/creditors/" + creditorA + "/portal/site";
        assertThat(call(get(base), financeiro).status()).isEqualTo(403);
        assertThat(call(put(base, Map.of("slug", slugA)), financeiro).status()).isEqualTo(403);
        assertThat(call(post(base + "/copy-debtor-brand", Map.of()), financeiro).status()).isEqualTo(403);
        assertThat(call(HttpRequest.newBuilder(URI.create("http://localhost:" + port + base + "/logo")).DELETE(), financeiro)
                .status()).isEqualTo(403);
        Response asGestor = call(get(base), gestor);
        assertThat(asGestor.status()).isEqualTo(200);
        assertThat(asGestor.json().get("slug").asString()).isEqualTo(slugA);
        // token do portal do credor nunca alcança a rota interna (e sem token, 401)
        assertThat(call(get(base), null).status()).isEqualTo(401);

        // salvar duas vezes o mesmo valor: uma única entrada de auditoria (RC-06)
        long before = count("select count(*) from shared.audit_event where action = 'creditor_portal.site_changed' "
                + "and creditor_id = '" + creditorA + "'");
        asAdmin(() -> sites.save(creditorA, new SiteCommand(slugA, "#1F4E79", "#0E7C66")));
        asAdmin(() -> sites.save(creditorA, new SiteCommand(slugA, "#1F4E79", "#0E7C66")));
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_portal.site_changed' "
                + "and creditor_id = '" + creditorA + "'")).isEqualTo(before);

        // revalidação do logotipo: If-None-Match com o ETag → 304 sem corpo (RC-01)
        CreditorPortalSiteView withLogo = asAdmin(() -> sites.uploadLogo(creditorA, new ByteArrayInputStream(pngWithMetadata())));
        HttpResponse<byte[]> revalidated = raw(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugA + "/logo")
                .header("If-None-Match", "\"" + withLogo.logoSha256() + "\""));
        assertThat(revalidated.statusCode()).isEqualTo(304);
        assertThat(revalidated.body()).isEmpty();
        assertThat(revalidated.headers().firstValue("ETag")).hasValue("\"" + withLogo.logoSha256() + "\"");

        // credor inativo com endereço e logotipo: o mesmo 404 do logotipo
        system(() -> creditors.changeStatus(creditorA, false));
        assertThat(call(get("/api/creditor/v1/sites/" + tenantSlug + "/" + slugA + "/logo"), null).status()).isEqualTo(404);

        // credor pessoa física: o nome dela nunca vai para o endereço sugerido (RC-05)
        UUID semFantasia = newCreditor("Maria Pessoa Física", null, "123.456.789-09");
        assertThat(asAdmin(() -> sites.site(semFantasia)).suggestedSlug()).matches("credor-[a-z2-9]{4}");
    }

    // ------------------------------------------------------------------ apoio

    private UUID newCreditor(String legal, String trade, String document) {
        return system(() -> creditors.create(new CreditorCommand(legal, trade, document, null, null)).id());
    }

    private int failedAttempts(String email) {
        return system(() -> jdbcTemplate.queryForObject("select failed_attempts from identity.creditor_user where email = ?",
                Integer.class, email));
    }

    private Response brand(String site) {
        return call(get("/api/creditor/v1/sites/" + tenantSlug + "/" + site), null);
    }

    private Response login(String site, String email, String password) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenant", tenantSlug);
        if (site != null) {
            body.put("site", site);
        }
        body.put("email", email);
        body.put("password", password);
        return call(post("/api/creditor/v1/auth/login", body), null);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 6);
    }

    /** PNG 1 × 1 com um bloco de texto (autor) — o tipo de metadado que a remoção tira. */
    static byte[] pngWithMetadata() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        chunk(out, "IHDR", new byte[]{0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0});
        chunk(out, "tEXt", "Author\0Pessoa Real".getBytes(StandardCharsets.ISO_8859_1));
        chunk(out, "IDAT", new byte[]{0x78, (byte) 0x9C, 0x63, (byte) 0xF8, (byte) 0xCF, (byte) 0xC0, 0, 0, 3, 1, 1, 0});
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        int32(out, data.length);
        out.writeBytes(name);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        int32(out, (int) crc.getValue());
    }

    private static void int32(ByteArrayOutputStream out, int v) {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }

    private <T> T system(Supplier<T> action) {
        return tenantExecution.callInTenant(tenant, "test", action);
    }

    private Actor actor(String role, CreditorScope scope) {
        Set<Permission> permissions = DefaultRoles.forTenant().stream().filter(d -> d.code().equals(role)).findFirst()
                .orElseThrow().permissions();
        return new Actor(Actor.ActorType.USER, admin, tenant, Ids.newId(), role, permissions, scope);
    }

    private <T> T as(String role, Supplier<T> action) {
        return tenantExecution.callAs(actor(role, CreditorScope.ALL), action);
    }

    private <T> T asAdmin(Supplier<T> action) {
        return as(DefaultRoles.ADMIN, action);
    }

    private long count(String sql) {
        return system(() -> {
            Long value = jdbcTemplate.queryForObject(sql + " and tenant_id = ?", Long.class, tenant);
            return value == null ? 0L : value;
        });
    }

    // ------------------------------------------------------------------ HTTP

    private record Response(int status, String body, JsonNode json, HttpHeaders headers) {
    }

    private HttpRequest.Builder get(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
    }

    private HttpRequest.Builder put(String path, Object body) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
    }

    /** Pessoa da assessoria com o perfil, senha e MFA confirmados; devolve o token de acesso da API interna. */
    private String internalToken(String role, String email) {
        String secret = Totp.generateSecret();
        system(() -> {
            User user = new User("Pessoa " + role, email, null);
            user.assignRoles(Set.of(roles.findByCode(role).orElseThrow().getId()));
            user.defineCreditorScope(true, Set.of());
            user.definePassword(passwordEncoder.encode(PASSWORD), java.time.Instant.now());
            user.startMfaEnrollment(secret);
            user.confirmMfaEnrollment(java.time.Instant.now(), 1);
            return users.save(user).getId();
        });
        ClientInfo client = new ClientInfo("203.0.113.41", "CreditorBrandingIT/1.0");
        LoginResult step = internalAuth.login(new LoginCommand(tenantSlug, email, PASSWORD, client));
        LoginResult done = step.status() == LoginStatus.MFA_REQUIRED
                ? internalAuth.verifyMfa(step.stepToken(), TotpTestCodes.codeAt(secret, TotpTestCodes.stepNow()), client)
                : step;
        assertThat(done.status()).isEqualTo(LoginStatus.AUTHENTICATED);
        return done.accessToken();
    }

    private HttpRequest.Builder post(String path, Object body) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
    }

    private HttpResponse<byte[]> raw(HttpRequest.Builder builder) {
        try {
            return http.send(builder.header("User-Agent", "CreditorBrandingIT/1.0").build(),
                    HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Response call(HttpRequest.Builder builder, String token) {
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        builder.header("Origin", "http://localhost:" + port);
        HttpResponse<byte[]> r = raw(builder);
        String body = new String(r.body(), StandardCharsets.UTF_8);
        JsonNode node = body.isBlank() || !body.startsWith("{") ? null : json.readTree(body);
        return new Response(r.statusCode(), body, node, r.headers());
    }
}
