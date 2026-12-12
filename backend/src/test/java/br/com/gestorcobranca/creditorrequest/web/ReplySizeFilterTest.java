package br.com.gestorcobranca.creditorrequest.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Teto do corpo da resposta da assessoria com documentos, antes de ler o multipart (decisão 1893 revista). */
class ReplySizeFilterTest {

    private final ReplySizeFilter filter = new ReplySizeFilter();

    @Test
    void replyRouteIsLimitedByTheDecodedPath() throws Exception {
        long max = ReplySizeFilter.MAX_BYTES;
        assertThat(run("/api/v1/creditor-requests/x/replies", max, "multipart/form-data; boundary=x")).isEqualTo(200);
        assertThat(run("/api/v1/creditor-requests/x/replies", max + 1, "multipart/form-data; boundary=x"))
                .isEqualTo(413);
        assertThat(run("/api/v1/creditor-requests/x/repl%69es", max + 1, "multipart/form-data; boundary=x"))
                .isEqualTo(413);
        assertThat(run("/api/v1/creditor-requests/x/replies", -1, "multipart/form-data; boundary=x")).isEqualTo(411);
        // outras rotas e corpo que não é multipart ficam com os limites gerais
        assertThat(run("/api/v1/creditor-requests/x/documents/y/attach", max + 1, "multipart/form-data; boundary=x"))
                .isEqualTo(200);
        assertThat(run("/api/v1/creditor-requests/x/replies", max + 1, "application/json")).isEqualTo(200);
    }

    private int run(String path, long length, String contentType) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path) {
            @Override
            public long getContentLengthLong() {
                return length;
            }
        };
        request.setContentType(contentType);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }
}
