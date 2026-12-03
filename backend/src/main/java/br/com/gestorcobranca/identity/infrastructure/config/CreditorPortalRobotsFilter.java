package br.com.gestorcobranca.identity.infrastructure.config;

import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Páginas do portal do credor ({@code /credor/**}) e a marca pública ({@code /api/creditor/v1/sites/**}) fora dos
 * buscadores (RS-159): o endereço do credor revela a quem o conhece qual credor a assessoria atende, e não deve ser
 * indexado por quem o encontrar num link.
 */
@Component
class CreditorPortalRobotsFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Robots-Tag";
    static final String VALUE = "noindex, nofollow";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/credor/") && !path.equals("/credor") && !path.startsWith(ApiPaths.CREDITOR + "/sites/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(HEADER, VALUE);
        chain.doFilter(request, response);
    }
}
