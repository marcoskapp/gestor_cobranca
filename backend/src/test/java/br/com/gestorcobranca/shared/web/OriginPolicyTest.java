package br.com.gestorcobranca.shared.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regra única de origem confiável das renovações por cookie (app interno, portal do credor e portal do devedor —
 * decisão 1683): a própria origem (o frontend é servido pelo backend) ou uma origem liberada no CORS.
 */
class OriginPolicyTest {

    private final OriginPolicy policy = new OriginPolicy(Arrays.asList(" http://localhost:4200 ", "", null));

    private static MockHttpServletRequest request(String scheme, String host, int port, String origin) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setScheme(scheme);
        r.setServerName(host);
        r.setServerPort(port);
        if (origin != null) {
            r.addHeader("Origin", origin);
        }
        return r;
    }

    @Test
    void ownOriginOmitsDefaultPortsAndKeepsOthers() {
        assertThat(OriginPolicy.ownOrigin(request("https", "app.gestorcobranca.com.br", 443, null)))
                .isEqualTo("https://app.gestorcobranca.com.br");
        assertThat(OriginPolicy.ownOrigin(request("http", "localhost", 8080, null))).isEqualTo("http://localhost:8080");
    }

    @Test
    void ownOriginAndConfiguredOriginsAreTrusted() {
        assertThat(policy.requireTrusted(request("https", "app.exemplo.test", 443, "https://app.exemplo.test"))).isTrue();
        // a lista do CORS passa pela mesma limpeza da configuração (espaços e itens vazios)
        assertThat(policy.requireTrusted(request("https", "app.exemplo.test", 443, "http://localhost:4200"))).isTrue();
    }

    @Test
    void foreignOriginIsNeverTrusted() {
        MockHttpServletRequest foreign = request("https", "app.exemplo.test", 443, "https://atacante.exemplo.test");
        assertThat(policy.requireTrusted(foreign)).isFalse();
        assertThat(policy.trustedIfPresent(foreign)).isFalse();
        // mesmo host com outro esquema é outra origem
        assertThat(policy.requireTrusted(request("https", "app.exemplo.test", 443, "http://app.exemplo.test"))).isFalse();
    }

    @Test
    void missingOriginOnlyPassesWhereTheRouteAcceptsIt() {
        MockHttpServletRequest none = request("https", "app.exemplo.test", 443, null);
        assertThat(policy.requireTrusted(none)).isFalse();
        assertThat(policy.trustedIfPresent(none)).isTrue();
        assertThat(new OriginPolicy(List.of()).trustedIfPresent(none)).isTrue();
    }
}
