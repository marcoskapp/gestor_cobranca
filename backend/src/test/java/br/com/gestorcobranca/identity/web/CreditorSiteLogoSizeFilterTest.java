package br.com.gestorcobranca.identity.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Teto do envio do logotipo da marca do credor antes do multipart (RS-154). */
class CreditorSiteLogoSizeFilterTest {

    private static final String PATH = "/api/v1/creditors/7b1c6a3e-0000-4000-8000-000000000001/portal/site/logo";

    private final CreditorSiteLogoSizeFilter filter = new CreditorSiteLogoSizeFilter();

    @Test
    void refusesTooLargeAndUnknownLengthBeforeReadingTheBody() throws Exception {
        assertThat(run(PATH, "multipart/form-data; boundary=x", 400 * 1024).getStatus()).isEqualTo(413);
        MockHttpServletRequest noLength = request(PATH, "multipart/form-data; boundary=x", -1);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(noLength, response, chain);
        assertThat(response.getStatus()).isEqualTo(411);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void encodedPathDoesNotEscapeTheLimit() throws Exception {
        String encoded = "/api/v1/creditors/x/portal/site/%6Cogo";
        assertThat(run(encoded, "multipart/form-data; boundary=x", 400 * 1024).getStatus()).isEqualTo(413);
    }

    @Test
    void letsNormalUploadsAndOtherRoutesThrough() throws Exception {
        assertThat(run(PATH, "multipart/form-data; boundary=x", 200 * 1024).getStatus()).isEqualTo(200);
        assertThat(run("/api/v1/creditors/x/portal/site", "application/json", 10 * 1024 * 1024).getStatus()).isEqualTo(200);
        assertThat(run("/api/v1/portal/configurations/x/logo", "multipart/form-data; boundary=x", 10 * 1024 * 1024)
                .getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse run(String path, String contentType, long length) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request(path, contentType, length), response, new MockFilterChain());
        return response;
    }

    private static MockHttpServletRequest request(String path, String contentType, long length) {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", path) {
            @Override
            public long getContentLengthLong() {
                return length;
            }
        };
        request.setContentType(contentType);
        return request;
    }
}
