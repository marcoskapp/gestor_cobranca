package br.com.gestorcobranca.creditorrequest.web;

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
 * Teto do corpo da resposta da assessoria com documentos (decisão 1893 revista), conferido <b>antes</b> de o multipart
 * ser lido (o limite geral da aplicação é de 105 MB): 5 documentos de 10 MB mais 1 MiB de folga. Acima → 413; multipart
 * sem {@code Content-Length} → 411. Pelo caminho decodificado (como o roteamento o vê), como o filtro do portal do
 * credor (decisão 1894).
 */
@Component
class ReplySizeFilter extends OncePerRequestFilter {

    static final long SLACK_BYTES = 1024 * 1024;
    static final long MAX_BYTES = CreditorRequestController.MAX_DOCUMENTS * CreditorRequestController.MAX_DOCUMENT_BYTES
            + SLACK_BYTES;
    private static final Pattern REPLIES = Pattern.compile(
            Pattern.quote(ApiPaths.V1) + "/creditor-requests/[^/]+/replies/?");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/")
                || !REPLIES.matcher(UrlPathHelper.defaultInstance.getPathWithinApplication(request)).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long length = request.getContentLengthLong();
        if (length < 0) {
            reject(response, HttpStatus.LENGTH_REQUIRED, "request.length_required",
                    "Envio de arquivos sem o tamanho informado. Tente de novo.");
            return;
        }
        if (length > MAX_BYTES) {
            reject(response, HttpStatus.PAYLOAD_TOO_LARGE, "request.too_large",
                    "Envio grande demais: no máximo %d documentos de até 10 MB cada."
                            .formatted(CreditorRequestController.MAX_DOCUMENTS));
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
