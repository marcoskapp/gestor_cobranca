package br.com.gestorcobranca.portal.web;

import br.com.gestorcobranca.shared.web.ApiPaths;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Cookie do token de renovação da sessão do devedor (decisão 1683): {@code gc_portal_refresh}, {@code HttpOnly},
 * {@code Secure}, {@code SameSite=Strict}, caminho do portal ({@code /api/portal/v1/sites/{slug}} — cobre a retomada e
 * o acesso, para a nova entrada encerrar a sessão anterior do navegador) e <strong>de sessão</strong> (sem
 * {@code Max-Age}: some ao fechar o navegador; o prazo real — 15 min de inatividade, 60 min no total — está no
 * servidor). Nunca se mistura com os cookies do app interno e do portal do credor. O caminho usa só o endereço
 * canônico do portal (minúsculas, letras, dígitos e hífen); qualquer outro valor não gera cabeçalho.
 */
@Component
class PortalRefreshCookie {

    static final String NAME = "gc_portal_refresh";
    private static final Pattern SLUG = Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,58}[a-z0-9])?");

    private final boolean secure;

    PortalRefreshCookie(@Value("${app.security.cookie-secure:true}") boolean secure, Environment environment) {
        if (!secure && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("app.security.cookie-secure não pode ser falso no perfil prod "
                    + "(cookie de renovação do portal sem Secure)");
        }
        this.secure = secure;
    }

    /** {@code Set-Cookie} com o token novo, ou vazio se o endereço não for canônico. */
    Optional<String> create(String slug, String token) {
        return path(slug).map(path -> ResponseCookie.from(NAME, token).httpOnly(true).secure(secure).sameSite("Strict")
                .path(path).build().toString());
    }

    /** {@code Set-Cookie} que apaga o cookie do portal, ou vazio se o endereço não for canônico. */
    Optional<String> clear(String slug) {
        return path(slug).map(path -> ResponseCookie.from(NAME, "").httpOnly(true).secure(secure).sameSite("Strict")
                .path(path).maxAge(Duration.ZERO).build().toString());
    }

    private static Optional<String> path(String slug) {
        String normalized = slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
        return SLUG.matcher(normalized).matches()
                ? Optional.of(ApiPaths.PORTAL + "/sites/" + normalized) : Optional.empty();
    }
}
