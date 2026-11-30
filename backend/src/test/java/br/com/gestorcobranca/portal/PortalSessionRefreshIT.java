package br.com.gestorcobranca.portal;

import br.com.gestorcobranca.portal.application.port.in.PortalConfigurationUseCases.ConfigurationCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalOperationsUseCases.AccessLinkView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Retomada da sessão do portal pelo cookie {@code HttpOnly} ao recarregar a página (decisão 1683; avaliação preventiva
 * PV-01 a PV-12): o token de renovação nunca vai no corpo, gira a cada uso, é amarrado ao portal no servidor, o reuso
 * revoga a sessão, toda recusa é o mesmo 401 com o cookie apagado e a nova entrada no mesmo navegador encerra a anterior.
 */
class PortalSessionRefreshIT extends PortalTestSupport {

    private static final Pattern COOKIE = Pattern.compile("gc_portal_refresh=([A-Za-z]*)");

    @BeforeEach
    void setUp() {
        provision("pref");
    }

    private record Login(String accessToken, String cookie, UUID sessionId, Response response) {
    }

    private Login loginWithCookie(String cpf, String presentedCookie) {
        UUID challenge = requestCode(cpf);
        String code = sentCode(challenge);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri("/api/portal/v1/sites/" + slug + "/access/challenges/"
                        + challenge + "/verify")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"" + code + "\"}"));
        if (presentedCookie != null) {
            builder.header("Cookie", "gc_portal_refresh=" + presentedCookie);
        }
        Response r = send(builder, null);
        assertThat(r.status()).isEqualTo(200);
        return new Login(r.json().get("accessToken").asString(), cookieValue(r), UUID.fromString(r.json().get("sessionId").asString()),
                r);
    }

    private Response resume(String portalSlug, String cookie, String origin) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri("/api/portal/v1/sites/" + portalSlug + "/session/refresh"))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (cookie != null) {
            builder.header("Cookie", "gc_portal_refresh=" + cookie);
        }
        if (origin != null) {
            builder.header("Origin", origin);
        }
        return send(builder, null);
    }

    private Response resume(String cookie) {
        return resume(slug, cookie, ownOrigin());
    }

    private String ownOrigin() {
        return "http://localhost:" + port;
    }

    private static String cookieValue(Response r) {
        Matcher m = COOKIE.matcher(r.setCookie());
        return m.find() ? m.group(1) : null;
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private String status(UUID sessionId) {
        return statusIn(tenant, sessionId);
    }

    private String statusIn(UUID tenantId, UUID sessionId) {
        return tenantExecution.callInTenant(tenantId, "test", () -> jdbcTemplate.queryForObject(
                "select status || ':' || coalesce(end_reason, '') from portal.portal_session where id = ?", String.class,
                sessionId));
    }

    private static void assertSessionCookie(Response r, String portalSlug) {
        assertThat(r.setCookie()).startsWith("gc_portal_refresh=").contains("HttpOnly").contains("SameSite=Strict")
                .contains("Path=/api/portal/v1/sites/" + portalSlug).doesNotContain("Max-Age").doesNotContain("Expires");
    }

    private void setEnabled(boolean enabled) {
        var c = configuration(slug, "NONE");
        asAdmin(() -> portalConfigurations.update(portal.id(), new ConfigurationCommand(c.creditorId(), c.slug(), enabled,
                c.displayName(), c.primaryColor(), c.accentColor(), c.portfolioIds(), c.otpChannels(),
                c.knowledgeChallenge(), c.linkValidityHours(), c.privacyNoticeText(), c.supportText())));
    }

    @Test
    void loginSetsASessionCookieOnlyForThisPortalAndTheBodyNeverCarriesTheRefreshToken() {
        Login login = loginWithCookie(CPF_MARIA, null);

        assertThat(login.cookie()).hasSize(45);
        assertSessionCookie(login.response(), slug);
        assertThat(login.response().body()).doesNotContain(login.cookie()).doesNotContain("refresh");
        assertThat(login.response().headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        Response again = resume(login.cookie());
        String setCookie = again.setCookie();
        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Strict")
                .contains("Path=/api/portal/v1/sites/" + slug).doesNotContain("Max-Age").doesNotContain("Expires");
        // o corpo leva só o token de acesso: nada do cookie
        assertThat(again.body()).doesNotContain(cookieValue(again)).doesNotContain(login.cookie()).doesNotContain("refresh");
        assertThat(again.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        // o banco guarda só o SHA-256
        assertThat(count("select count(*) from portal.portal_session where refresh_token_hash = ? or "
                + "previous_refresh_token_hash = ?", login.cookie(), login.cookie())).isZero();
    }

    @Test
    void resumeRotatesTheCookieIssuesAWorkingTokenAndKeepsTheAbsoluteDeadline() {
        Login login = loginWithCookie(CPF_MARIA, null);
        Instant expiresAt = system(() -> jdbcTemplate.queryForObject(
                "select expires_at from portal.portal_session where id = ?", Instant.class, login.sessionId()));

        Response r = resume(login.cookie());

        assertThat(r.status()).isEqualTo(200);
        String rotated = cookieValue(r);
        assertThat(rotated).isNotNull().isNotEqualTo(login.cookie());
        assertThat(r.json().get("sessionId").asString()).isEqualTo(login.sessionId().toString());
        assertThat(get("/api/portal/v1/me/session", r.json().get("accessToken").asString()).status()).isEqualTo(200);
        assertThat(system(() -> jdbcTemplate.queryForObject("select expires_at from portal.portal_session where id = ?",
                Instant.class, login.sessionId()))).isEqualTo(expiresAt);
        assertThat(count("select count(*) from shared.access_log where event_type = 'PORTAL_SESSION_RESUMED' and actor_id = ?",
                maria)).isEqualTo(1);
        // e gira de novo com o cookie novo
        assertThat(resume(rotated).status()).isEqualTo(200);
    }

    @Test
    void reusingThePreviousCookieRevokesTheSession() {
        Login login = loginWithCookie(CPF_MARIA, null);
        String rotated = cookieValue(resume(login.cookie()));

        Response reuse = resume(login.cookie());

        assertThat(reuse.status()).isEqualTo(401);
        assertThat(reuse.setCookie()).contains("gc_portal_refresh=").contains("Max-Age=0");
        assertThat(status(login.sessionId())).isEqualTo("REVOKED:refresh_reuse");
        assertThat(resume(rotated).status()).isEqualTo(401);
        assertThat(count("select count(*) from shared.access_log where event_type = 'TOKEN_REUSE_DETECTED' and actor_id = ?",
                maria)).isEqualTo(1);
    }

    @Test
    void everyRefusalIsTheSame401AndClearsTheCookie() {
        Login login = loginWithCookie(CPF_MARIA, null);
        String unknown = "A".repeat(45);
        List<Response> refusals = List.of(resume(null), resume("curto"), resume(unknown),
                resume("portal-que-nao-existe", login.cookie(), ownOrigin()));

        for (Response r : refusals) {
            assertThat(r.status()).isEqualTo(401);
            assertThat(r.json().get("code").asString()).isEqualTo("auth.invalid_token");
            assertThat(r.json().get("detail").asString()).isEqualTo(refusals.get(0).json().get("detail").asString());
        }
        assertThat(refusals.get(2).setCookie()).contains("Max-Age=0").contains("Path=/api/portal/v1/sites/" + slug);
        // nada disso tocou a sessão: o cookie verdadeiro continua valendo
        assertThat(status(login.sessionId())).isEqualTo("ACTIVE:");
        assertThat(resume(login.cookie()).status()).isEqualTo(200);
    }

    @Test
    void cookieOfAnotherPortalOfTheSameAgencyIsRefusedWithoutRevoking() {
        UUID portfolioB = portfolio(creditorB, "B-01");
        String slugB = "loja-b-" + UUID.randomUUID().toString().substring(0, 6);
        asAdmin(() -> portalConfigurations.create(new ConfigurationCommand(creditorB, slugB, true, "Loja B", "#1D4E89",
                "#0B6E4F", Set.of(portfolioB), Set.of("WHATSAPP"), "NONE", 48, NOTICE, "Atendimento")));
        Login login = loginWithCookie(CPF_MARIA, null);

        Response other = resume(slugB, login.cookie(), ownOrigin());

        assertThat(other.status()).isEqualTo(401);
        assertThat(status(login.sessionId())).isEqualTo("ACTIVE:");
        assertThat(resume(login.cookie()).status()).isEqualTo(200);
    }

    @Test
    void missingOrForeignOriginIsRefusedWithoutTouchingTheSession() {
        Login login = loginWithCookie(CPF_MARIA, null);

        assertThat(resume(slug, login.cookie(), null).status()).isEqualTo(401);
        // origem estranha nem chega ao controller: o filtro de CORS da cadeia de segurança recusa antes (403)
        assertThat(resume(slug, login.cookie(), "https://atacante.exemplo.test").status()).isIn(401, 403);

        // não girou: o mesmo cookie ainda é o atual
        // (o ACCESS_DENIED anônimo, sem assessoria, não é visível pela RLS do teste)
        assertThat(resume(login.cookie()).status()).isEqualTo(200);
    }

    @Test
    void idleSessionCannotBeResumed() {
        Login login = loginWithCookie(CPF_MARIA, null);
        system(() -> jdbcTemplate.update("update portal.portal_session set last_seen_at = now() - interval '16 minutes' "
                + "where id = ?", login.sessionId()));

        assertThat(resume(login.cookie()).status()).isEqualTo(401);
        assertThat(status(login.sessionId())).isEqualTo("EXPIRED:idle");
    }

    @Test
    void logoutClearsTheCookieAndEndsIt() {
        Login login = loginWithCookie(CPF_MARIA, null);

        Response logout = send(HttpRequest.newBuilder(uri("/api/portal/v1/me/session/logout"))
                .POST(HttpRequest.BodyPublishers.noBody()), login.accessToken());

        assertThat(logout.status()).isEqualTo(204);
        assertThat(logout.setCookie()).contains("gc_portal_refresh=;").contains("Max-Age=0")
                .contains("Path=/api/portal/v1/sites/" + slug);
        assertThat(resume(login.cookie()).status()).isEqualTo(401);
        // sessão encerrada: o cookie é desconhecido, sem alarme falso de reuso
        assertThat(status(login.sessionId())).isEqualTo("ENDED:logout");
        assertThat(count("select count(*) from portal.portal_session where id = ? and refresh_token_hash is null "
                + "and previous_refresh_token_hash is null", login.sessionId())).isEqualTo(1);
    }

    @Test
    void newLoginInTheSameBrowserEndsThePreviousSessionEvenOfAnotherDebtor() {
        Login first = loginWithCookie(CPF_MARIA, null);

        Login second = loginWithCookie(CPF_JOAO, first.cookie());

        assertThat(status(first.sessionId())).isEqualTo("ENDED:browser_replaced");
        assertThat(resume(first.cookie()).status()).isEqualTo(401);
        assertThat(resume(second.cookie()).status()).isEqualTo(200);
    }

    @Test
    void concurrentResumesWithTheSameCookieRotateOnlyOnce() throws Exception {
        Login login = loginWithCookie(CPF_MARIA, null);
        Callable<Integer> call = () -> resume(login.cookie()).status();
        List<Integer> statuses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> futures = pool.invokeAll(List.of(call, call));
            statuses = List.of(futures.get(0).get(), futures.get(1).get());
        }

        // um gira; o outro chega depois da trava e apresenta o anterior: reuso (a trava entre abas evita isso no navegador)
        assertThat(statuses).containsExactlyInAnyOrder(200, 401);
        assertThat(status(login.sessionId())).isEqualTo("REVOKED:refresh_reuse");
    }

    @Test
    void linkEntryAlsoSetsTheCookieAndReplacesThePreviousSessionOfThisBrowser() {
        Login first = loginWithCookie(CPF_MARIA, null);
        AccessLinkView link = sendLink(joao);

        Response redeemed = send(HttpRequest.newBuilder(uri("/api/portal/v1/sites/" + slug + "/access/link"))
                .header("Content-Type", "application/json").header("Cookie", "gc_portal_refresh=" + first.cookie())
                .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"" + linkToken(link) + "\"}")), null);

        assertThat(redeemed.status()).isEqualTo(200);
        assertSessionCookie(redeemed, slug);
        assertThat(redeemed.json().get("session").get("accessToken").asString()).isNotBlank();
        assertThat(redeemed.body()).doesNotContain(cookieValue(redeemed));
        assertThat(status(first.sessionId())).isEqualTo("ENDED:browser_replaced");
        assertThat(resume(cookieValue(redeemed)).status()).isEqualTo(200);
    }

    @Test
    void pastTheAbsoluteDeadlineCannotBeResumed() {
        Login login = loginWithCookie(CPF_MARIA, null);
        system(() -> jdbcTemplate.update("update portal.portal_session set expires_at = now() - interval '1 second' "
                + "where id = ?", login.sessionId()));

        assertThat(resume(login.cookie()).status()).isEqualTo(401);
        assertThat(status(login.sessionId())).isEqualTo("EXPIRED:absolute");
    }

    @Test
    void disabledPortalRefusesTheResumeWithoutTouchingTheSession() {
        Login login = loginWithCookie(CPF_MARIA, null);
        setEnabled(false);

        Response refused = resume(login.cookie());

        assertThat(refused.status()).isEqualTo(401);
        assertThat(refused.json().get("code").asString()).isEqualTo("auth.invalid_token");
        assertThat(status(login.sessionId())).isEqualTo("ACTIVE:");
        setEnabled(true);
        assertThat(resume(login.cookie()).status()).isEqualTo(200);
    }

    @Test
    void loginInAnotherPortalNeverEndsTheSessionOfThisOne() {
        UUID portfolioB = portfolio(creditorB, "B-02");
        String slugB = "loja-b-" + UUID.randomUUID().toString().substring(0, 6);
        asAdmin(() -> portalConfigurations.create(new ConfigurationCommand(creditorB, slugB, true, "Loja B", "#1D4E89",
                "#0B6E4F", Set.of(portfolioB), Set.of("WHATSAPP"), "NONE", 48, NOTICE, "Atendimento")));
        system(() -> {
            ingestion.upsertTitle(new br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.TitleRecord(
                    creditorB, portfolioB, maria, "LB-0001", null, 1, today.minusDays(15), new java.math.BigDecimal("90.00"),
                    null, null), br.com.gestorcobranca.shared.domain.Ids.newId());
            return null;
        });
        Login inA = loginWithCookie(CPF_JOAO, null);

        // o cookie de A forçado na entrada do portal B (o navegador nem o enviaria: caminho de A)
        UUID challenge = requestCodeIn(slugB, CPF_MARIA);
        Response inB = send(HttpRequest.newBuilder(uri("/api/portal/v1/sites/" + slugB + "/access/challenges/" + challenge
                        + "/verify")).header("Content-Type", "application/json").header("Cookie", "gc_portal_refresh=" + inA.cookie())
                .POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"" + sentCode(challenge) + "\"}")), null);

        assertThat(inB.status()).isEqualTo(200);
        assertSessionCookie(inB, slugB);
        assertThat(status(inA.sessionId())).isEqualTo("ACTIVE:");
        assertThat(resume(inA.cookie()).status()).isEqualTo(200);
    }

    @Test
    void cookieOfAnotherAgencyIsUnknownThere() {
        UUID tenantA = tenant;
        Login inA = loginWithCookie(CPF_MARIA, null);
        String slugA = slug;
        provision("prefx");

        Response other = resume(slug, inA.cookie(), ownOrigin());

        assertThat(other.status()).isEqualTo(401);
        assertThat(other.json().get("code").asString()).isEqualTo("auth.invalid_token");
        assertThat(statusIn(tenantA, inA.sessionId())).isEqualTo("ACTIVE:");
        assertThat(resume(slugA, inA.cookie(), ownOrigin()).status()).isEqualTo(200);
    }

    private UUID requestCodeIn(String portalSlug, String cpf) {
        Response r = post("/api/portal/v1/sites/" + portalSlug + "/access/code", Map.of("document", cpf, "channel", "WHATSAPP"),
                null);
        assertThat(r.status()).isEqualTo(202);
        return UUID.fromString(r.json().get("challengeId").asString());
    }
}
