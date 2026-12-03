package br.com.gestorcobranca.identity.web;

import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Teto do corpo do envio do logotipo da marca do credor, conferido <b>antes</b> de o multipart ser lido (o limite geral
 * da aplicação é de 105 MB): acima de ~300 KiB → 413; multipart sem {@code Content-Length} → 411 (RS-154; como o
 * {@code CreditorRequestSizeFilter} do portal do credor). O serviço ainda lê no máximo 256 KiB do arquivo.
 */
@Component
class CreditorSiteLogoSizeFilter extends OncePerRequestFilter {

    /** Logotipo de até 256 KiB mais a folga do envelope multipart. */
    static final long MAX_BODY_BYTES = BrandingRules.MAX_LOGO_BYTES + 44L * 1024;

    private static final Pattern PATH = Pattern.compile(
            Pattern.quote(ApiPaths.V1) + "/creditors/[^/]+/portal/site/logo/?");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String contentType = request.getContentType();
        // caminho decodificado (como o roteamento o vê): "%6Cogo" não escapa do teto (SEG-20261202-11)
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return !PATH.matcher(path).matches() || contentType == null
                || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long length = request.getContentLengthLong();
        if (length < 0) {
            reject(response, HttpStatus.LENGTH_REQUIRED, "request.length_required",
                    "Envio de arquivo sem o tamanho informado. Tente de novo.");
            return;
        }
        if (length > MAX_BODY_BYTES) {
            reject(response, HttpStatus.PAYLOAD_TOO_LARGE, "request.too_large", "Logotipo até 256 KB.");
            return;
        }
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response, HttpStatus status, String code, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setHeader("Connection", "close");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"%s\",\"status\":%d,\"code\":\"%s\",\"detail\":\"%s\"}"
                .formatted(status.getReasonPhrase(), status.value(), code, detail));
    }
}
