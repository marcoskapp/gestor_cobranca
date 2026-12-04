package br.com.gestorcobranca.identity;

import br.com.gestorcobranca.identity.application.port.in.CreditorPortalAdministration;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.SiteCommand;
import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning;
import br.com.gestorcobranca.identity.application.port.in.TenantProvisioning.ProvisionTenantCommand;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases.CreditorCommand;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import br.com.gestorcobranca.support.TestCnpj;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Isolamento da marca do credor entre assessorias (RS-142): o mesmo endereço de credor em duas assessorias resolve cada
 * um dentro do próprio tenant (RLS, sem tabela global); quem administra numa assessoria não vê nem escreve o credor da
 * outra (404).
 */
class CreditorPortalBrandingIsolationIT extends IntegrationTest {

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
    JdbcTemplate jdbcTemplate;
    @Autowired
    JsonMapper json;
    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    @Test
    void mesmoEnderecoEmDuasAssessoriasEGestorDeUmaNaoAlcancaAOutra() {
        Tenant a = tenant("iso-a");
        Tenant b = tenant("iso-b");
        String shared = "mesmo-credor-" + UUID.randomUUID().toString().substring(0, 6);
        UUID creditorOfA = in(a, () -> creditors.create(new CreditorCommand("Credor Um S.A.", "Credor Um",
                "11.222.333/0001-81", null, null)).id());
        UUID creditorOfB = in(b, () -> creditors.create(new CreditorCommand("Credor Dois S.A.", "Credor Dois",
                "45.997.418/0001-53", null, null)).id());
        asAdmin(a, () -> administration.enable(creditorOfA));
        asAdmin(b, () -> administration.enable(creditorOfB));
        // o mesmo endereço nas duas: o único é por assessoria
        asAdmin(a, () -> sites.save(creditorOfA, new SiteCommand(shared, "#1F4E79", "#0E7C66")));
        asAdmin(b, () -> sites.save(creditorOfB, new SiteCommand(shared, "#5B2C83", "#0B6E4F")));

        JsonNode brandA = brand(a.slug(), shared);
        JsonNode brandB = brand(b.slug(), shared);
        assertThat(brandA.get("brand").get("creditorName").asString()).isEqualTo("Credor Um");
        assertThat(brandA.get("brand").get("primaryColor").asString()).isEqualTo("#1F4E79");
        assertThat(brandB.get("brand").get("creditorName").asString()).isEqualTo("Credor Dois");
        assertThat(brandB.get("brand").get("primaryColor").asString()).isEqualTo("#5B2C83");

        // gestor da assessoria A, com todos os credores dela, não alcança o credor da B
        assertThatThrownBy(() -> as(a, DefaultRoles.GESTOR, () -> sites.site(creditorOfB)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> as(a, DefaultRoles.GESTOR, () -> sites.save(creditorOfB,
                new SiteCommand("tomado-" + UUID.randomUUID().toString().substring(0, 6), null, null))))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> as(a, DefaultRoles.GESTOR, () -> sites.copyDebtorBrand(creditorOfB)))
                .isInstanceOf(ResourceNotFoundException.class);

        // sem RLS ninguém leria a linha da outra assessoria: a sessão de A só vê a própria
        Long visible = in(a, () -> jdbcTemplate.queryForObject(
                "select count(*) from identity.creditor_portal_site where slug = ?", Long.class, shared));
        assertThat(visible).isEqualTo(1L);
        Long history = in(a, () -> jdbcTemplate.queryForObject(
                "select count(*) from identity.creditor_portal_site_slug where slug = ?", Long.class, shared));
        assertThat(history).isEqualTo(1L);
    }

    // ------------------------------------------------------------------ apoio

    private record Tenant(UUID id, String slug, UUID admin) {
    }

    private Tenant tenant(String prefix) {
        String slug = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        TenantProvisioning.ProvisionedTenant p = tenantExecution.callInTenant(Ids.newId(), "test.setup",
                () -> provisioning.provision(new ProvisionTenantCommand(slug, "Assessoria " + prefix + " Ltda", prefix,
                        TestCnpj.next(), "Admin", "admin@" + slug + ".test")));
        return new Tenant(p.tenant().id(), slug, p.adminUserId());
    }

    private <T> T in(Tenant t, Supplier<T> action) {
        return tenantExecution.callInTenant(t.id(), "test", action);
    }

    private <T> T as(Tenant t, String role, Supplier<T> action) {
        Set<Permission> permissions = DefaultRoles.forTenant().stream().filter(d -> d.code().equals(role)).findFirst()
                .orElseThrow().permissions();
        return tenantExecution.callAs(new Actor(Actor.ActorType.USER, t.admin(), t.id(), Ids.newId(), role, permissions,
                CreditorScope.ALL), action);
    }

    private <T> T asAdmin(Tenant t, Supplier<T> action) {
        return as(t, DefaultRoles.ADMIN, action);
    }

    private JsonNode brand(String tenantSlug, String site) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                    + "/api/creditor/v1/sites/" + tenantSlug + "/" + site)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).isEqualTo(200);
            return json.readTree(r.body());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
