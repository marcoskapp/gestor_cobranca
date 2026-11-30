package br.com.gestorcobranca.portal.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cookie do token de renovação do portal do devedor (decisão 1683). */
class PortalRefreshCookieTest {

    private final PortalRefreshCookie cookie = new PortalRefreshCookie(true, new MockEnvironment());

    @Test
    void sessionCookieOnlyForThisPortalWithAllTheFlags() {
        String header = cookie.create("Banco-A", "tokenzinho").orElseThrow();

        assertThat(header).startsWith("gc_portal_refresh=tokenzinho;").contains("Path=/api/portal/v1/sites/banco-a")
                .contains("Secure").contains("HttpOnly").contains("SameSite=Strict")
                .doesNotContain("Max-Age").doesNotContain("Expires");
        assertThat(cookie.clear("banco-a").orElseThrow()).startsWith("gc_portal_refresh=;").contains("Max-Age=0")
                .contains("Path=/api/portal/v1/sites/banco-a");
    }

    @Test
    void nonCanonicalAddressNeverBecomesAHeader() {
        assertThat(cookie.create("../x", "t")).isEmpty();
        assertThat(cookie.create("a b", "t")).isEmpty();
        assertThat(cookie.clear("banco-a;Domain=exemplo.test")).isEmpty();
        assertThat(cookie.clear(null)).isEmpty();
    }

    @Test
    void productionNeverStartsWithoutSecure() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        assertThatThrownBy(() -> new PortalRefreshCookie(false, prod)).isInstanceOf(IllegalStateException.class);
        assertThat(new PortalRefreshCookie(false, new MockEnvironment()).create("banco-a", "t").orElseThrow())
                .doesNotContain("Secure");
    }
}
