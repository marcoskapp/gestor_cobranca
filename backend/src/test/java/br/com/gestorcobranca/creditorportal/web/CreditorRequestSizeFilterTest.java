package br.com.gestorcobranca.creditorportal.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Teto do multipart do portal do credor pelo caminho decodificado (SEG-20261202-11). */
class CreditorRequestSizeFilterTest {

    private final CreditorRequestSizeFilter filter = new CreditorRequestSizeFilter();

    @Test
    void encodedPrefixDoesNotEscapeTheLimit() throws Exception {
        long tooLarge = CreditorRequestSizeFilter.MAX_MULTIPART_BYTES + 1;
        assertThat(run("/api/cr%65ditor/v1/disputes/x/responses", tooLarge)).isEqualTo(413);
        assertThat(run("/api/creditor/v1/disputes/x/responses", tooLarge)).isEqualTo(413);
        assertThat(run("/api/creditor/v1/disputes/x/responses", 1024)).isEqualTo(200);
        assertThat(run("/api/v1/outra/rota", tooLarge)).isEqualTo(200);
    }

    /** Teto por rota (decisão 1894): a rota multipart não listada fica só com a folga, antes de ler o corpo. */
    @Test
    void limitIsPerRoute() throws Exception {
        long fiveDocuments = CreditorRequestSizeFilter.MAX_MULTIPART_BYTES;
        assertThat(run("/api/creditor/v1/disputes/x/messages", fiveDocuments)).isEqualTo(200);
        assertThat(run("/api/creditor/v1/disputes/x/messages", fiveDocuments + 1)).isEqualTo(413);
        assertThat(run("/api/cr%65ditor/v1/disputes/x/messages", fiveDocuments + 1)).isEqualTo(413);
        assertThat(run("/api/creditor/v1/payments", CreditorRequestSizeFilter.MAX_SINGLE_DOCUMENT_BYTES)).isEqualTo(200);
        assertThat(run("/api/creditor/v1/payments", CreditorRequestSizeFilter.MAX_SINGLE_DOCUMENT_BYTES + 1))
                .isEqualTo(413);
        assertThat(run("/api/creditor/v1/disputes/x/return-report", CreditorRequestSizeFilter.SLACK_BYTES + 1))
                .isEqualTo(413);
        assertThat(run("/api/creditor/v1/disputes/x/messages/extra", fiveDocuments)).isEqualTo(413);
        assertThat(run("/api/creditor/v1/disputes/x/return-report", 1024)).isEqualTo(200);
        assertThat(run("/api/creditor/v1/disputes/x/messages", -1)).isEqualTo(411);
    }

    private int run(String path, long length) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path) {
            @Override
            public long getContentLengthLong() {
                return length;
            }
        };
        request.setContentType("multipart/form-data; boundary=x");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }
}
