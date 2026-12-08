package br.com.gestorcobranca.creditorportal.web;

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

/**
 * Teto do corpo dos envios com arquivos do portal do credor, conferido <b>antes</b> de o multipart ser lido (o limite
 * geral da aplicação é de 105 MB), <b>por rota</b> (decisão 1894): resposta à contestação e mensagem do credor → 5
 * documentos de 10 MB mais folga; pagamento informado → 1 documento de 10 MB mais folga; qualquer outra rota multipart
 * do portal → só a folga (1 MiB). Acima do teto → 413; multipart sem {@code Content-Length} → 411. Roda depois da
 * autenticação (ordem padrão dos filtros da aplicação), então só alcança a pessoa do credor já autenticada (SEG-F01 da
 * fatia 5).
 */
@Component
class CreditorRequestSizeFilter extends OncePerRequestFilter {

    /** Folga para as partes JSON e os cabeçalhos do multipart; também o teto das rotas multipart não listadas. */
    static final long SLACK_BYTES = 1024 * 1024;
    static final long MAX_MULTIPART_BYTES = CreditorDisputeController.MAX_DOCUMENTS
            * CreditorDisputeController.MAX_DOCUMENT_BYTES + SLACK_BYTES;
    static final long MAX_SINGLE_DOCUMENT_BYTES = CreditorDisputeController.MAX_DOCUMENT_BYTES + SLACK_BYTES;
    private static final java.util.regex.Pattern DISPUTE_UPLOADS = java.util.regex.Pattern.compile(
            java.util.regex.Pattern.quote(ApiPaths.CREDITOR) + "/disputes/[^/]+/(responses|messages)/?");
    /** Instruções do Portal 3: nova instrução e mensagem no pedido (até 5 documentos, como a contestação). */
    private static final java.util.regex.Pattern REQUEST_UPLOADS = java.util.regex.Pattern.compile(
            java.util.regex.Pattern.quote(ApiPaths.CREDITOR) + "/requests(/[^/]+/messages)?/?");
    private static final java.util.regex.Pattern PAYMENT_UPLOADS = java.util.regex.Pattern.compile(
            java.util.regex.Pattern.quote(ApiPaths.CREDITOR) + "/payments/?");

    /** Teto da rota pelo caminho decodificado. */
    static long limitFor(String path) {
        if (DISPUTE_UPLOADS.matcher(path).matches() || REQUEST_UPLOADS.matcher(path).matches()) {
            return MAX_MULTIPART_BYTES;
        }
        if (PAYMENT_UPLOADS.matcher(path).matches()) {
            return MAX_SINGLE_DOCUMENT_BYTES;
        }
        return SLACK_BYTES;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String contentType = request.getContentType();
        // caminho decodificado (como o roteamento o vê): "/api/cr%65ditor/..." não escapa do teto (SEG-20261202-11)
        return !UrlPathHelper.defaultInstance.getPathWithinApplication(request).startsWith(ApiPaths.CREDITOR + "/")
                || contentType == null || !contentType.toLowerCase(java.util.Locale.ROOT).startsWith("multipart/");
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
        long limit = limitFor(UrlPathHelper.defaultInstance.getPathWithinApplication(request));
        if (length > limit) {
            reject(response, HttpStatus.PAYLOAD_TOO_LARGE, "request.too_large", limit == MAX_MULTIPART_BYTES
                    ? "Envio grande demais: no máximo %d documentos de até 10 MB cada."
                    .formatted(CreditorDisputeController.MAX_DOCUMENTS)
                    : limit == MAX_SINGLE_DOCUMENT_BYTES ? "Envio grande demais: o documento pode ter até 10 MB."
                    : "Envio grande demais para esta operação.");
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
