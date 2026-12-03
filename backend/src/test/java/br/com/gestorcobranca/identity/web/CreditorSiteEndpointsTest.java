package br.com.gestorcobranca.identity.web;

import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication.CreditorSiteView;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorAuthentication.LogoContent;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.web.OriginPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Rotas públicas da marca do credor no controller: o logotipo revalidado ({@code If-None-Match}) responde 304 sem
 * deixar o arquivo do armazenamento aberto (RC-01), e o limite por IP responde o mesmo 429 com {@code Retry-After} para
 * endereço existente ou não (RS-146).
 */
class CreditorSiteEndpointsTest {

    private static final String SHA = "a".repeat(64);

    private final CreditorAuthentication authentication = mock(CreditorAuthentication.class);
    private final LoginRateLimiter rateLimiter = mock(LoginRateLimiter.class);
    private MockMvc mvc;
    private final AtomicBoolean closed = new AtomicBoolean();

    @BeforeEach
    void setUp() {
        CreditorAuthController controller = new CreditorAuthController(authentication, rateLimiter,
                mock(CreditorRefreshCookie.class), mock(AccessLogger.class), new OriginPolicy(List.of("http://localhost")));
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(rateLimiter.acquire(any())).thenReturn(LoginRateLimiter.Decision.ALLOWED);
        when(authentication.creditorSiteLogo("aurora", "horizonte-demo")).thenAnswer(inv -> Optional.of(
                new LogoContent("image/png", SHA, new ByteArrayInputStream(new byte[]{1, 2, 3}) {
                    @Override
                    public void close() {
                        closed.set(true);
                    }
                })));
    }

    @Test
    void revalidatedLogoAnswers304AndClosesTheStoredFile() throws Exception {
        MvcResult notModified = mvc.perform(get("/api/creditor/v1/sites/aurora/horizonte-demo/logo")
                .header("If-None-Match", "W/\"x\", \"" + SHA + "\"")).andReturn();
        assertThat(notModified.getResponse().getStatus()).isEqualTo(304);
        assertThat(notModified.getResponse().getHeader("ETag")).isEqualTo("\"" + SHA + "\"");
        assertThat(notModified.getResponse().getHeader("Cache-Control")).isEqualTo("max-age=300, public");
        assertThat(notModified.getResponse().getContentAsByteArray()).isEmpty();
        assertThat(closed).as("o arquivo aberto no armazenamento é fechado na resposta 304").isTrue();

        closed.set(false);
        assertThat(mvc.perform(get("/api/creditor/v1/sites/aurora/horizonte-demo/logo").header("If-None-Match", "*"))
                .andReturn().getResponse().getStatus()).isEqualTo(304);
        assertThat(closed).isTrue();

        MvcResult full = mvc.perform(get("/api/creditor/v1/sites/aurora/horizonte-demo/logo")
                .header("If-None-Match", "\"outro\"")).andReturn();
        assertThat(full.getResponse().getStatus()).isEqualTo(200);
        assertThat(full.getResponse().getContentAsByteArray()).containsExactly(1, 2, 3);
    }

    @Test
    void exhaustedLimitAnswersTheSame429WithRetryAfterForAnyAddress() throws Exception {
        when(rateLimiter.acquire(any())).thenReturn(LoginRateLimiter.Decision.REJECTED);
        when(authentication.creditorSite(any(), any())).thenReturn(Optional.of(new CreditorSiteView("Aurora", null)));
        MvcResult known = mvc.perform(get("/api/creditor/v1/sites/aurora/horizonte-demo")).andReturn();
        MvcResult unknown = mvc.perform(get("/api/creditor/v1/sites/aurora/nao-existe")).andReturn();
        MvcResult logo = mvc.perform(get("/api/creditor/v1/sites/aurora/nao-existe/logo")).andReturn();
        for (MvcResult r : List.of(known, unknown, logo)) {
            assertThat(r.getResponse().getStatus()).isEqualTo(429);
            assertThat(r.getResponse().getHeader("Retry-After")).isNotBlank();
        }
        assertThat(stripRequestId(unknown.getResponse().getContentAsString()))
                .isEqualTo(stripRequestId(known.getResponse().getContentAsString()));
    }

    private static String stripRequestId(String body) {
        // o caminho pedido ("instance") é o que o próprio cliente mandou; o resto do corpo é igual
        return body.replaceAll("\"(requestId|instance)\":(null|\"[^\"]*\"),?", "");
    }
}
