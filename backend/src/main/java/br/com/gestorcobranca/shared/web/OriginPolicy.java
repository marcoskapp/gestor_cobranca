package br.com.gestorcobranca.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Única regra de origem confiável das rotas que usam cookie de renovação (defesa além do {@code SameSite}): a origem
 * precisa ser a da própria aplicação (o frontend é servido pelo backend — ADR-0007) ou uma das origens liberadas no
 * CORS ({@code app.security.cors.allowed-origins}, ex.: o servidor de desenvolvimento do Angular). Usada pela renovação
 * do app interno ({@link #trustedIfPresent}), pelo portal do credor e pelo portal do devedor ({@link #requireTrusted};
 * decisão 1683). A chave é a mesma de {@code IdentityProperties.Cors} (CORS da cadeia de segurança), lida aqui sem
 * depender da identity; o valor passa pela mesma limpeza (sem espaços nem itens vazios).
 */
@Component
public class OriginPolicy {

    static final String ALLOWED_ORIGINS = "app.security.cors.allowed-origins";

    private final List<String> allowedOrigins;

    @Autowired
    public OriginPolicy(Environment environment) {
        this(Binder.get(environment).bind(ALLOWED_ORIGINS, Bindable.listOf(String.class)).orElse(List.of()));
    }

    public OriginPolicy(List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins == null ? List.of()
                : allowedOrigins.stream().filter(o -> o != null && !o.isBlank()).map(String::trim).toList();
    }

    /**
     * Origem da própria aplicação. Atrás do ALB, esquema e host refletem os cabeçalhos X-Forwarded-* dos proxies
     * confiáveis ({@code server.forward-headers-strategy}, {@link TrustedProxyFilter}).
     */
    public static String ownOrigin(HttpServletRequest http) {
        String scheme = http.getScheme();
        int port = http.getServerPort();
        boolean defaultPort = ("https".equals(scheme) && port == 443) || ("http".equals(scheme) && port == 80);
        return scheme + "://" + http.getServerName() + (defaultPort ? "" : ":" + port);
    }

    /** {@code Origin} presente e confiável (rotas públicas que só o navegador da própria aplicação chama). */
    public boolean requireTrusted(HttpServletRequest http) {
        String origin = http.getHeader(HttpHeaders.ORIGIN);
        return origin != null && trusted(origin, http);
    }

    /** {@code Origin} ausente ou confiável (renovação do app interno, que também aceita chamada sem o cabeçalho). */
    public boolean trustedIfPresent(HttpServletRequest http) {
        String origin = http.getHeader(HttpHeaders.ORIGIN);
        return origin == null || trusted(origin, http);
    }

    private boolean trusted(String origin, HttpServletRequest http) {
        return origin.equals(ownOrigin(http)) || allowedOrigins.contains(origin);
    }
}
