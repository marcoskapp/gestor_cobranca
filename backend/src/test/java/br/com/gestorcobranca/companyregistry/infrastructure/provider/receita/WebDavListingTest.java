package br.com.gestorcobranca.companyregistry.infrastructure.provider.receita;

import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebDavListingTest {

    private static final String BASE = "/public.php/dav/files/TokenFicticio1/Dados/Cadastros/CNPJ/";

    private static String response(String href, boolean collection, String length, String etag) {
        return """
                <d:response><d:href>%s</d:href><d:propstat><d:prop>
                <d:resourcetype>%s</d:resourcetype>%s%s
                </d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""
                .formatted(href, collection ? "<d:collection/>" : "",
                        length == null ? "" : "<d:getcontentlength>" + length + "</d:getcontentlength>",
                        etag == null ? "" : "<d:getetag>" + etag + "</d:getetag>");
    }

    private static byte[] multistatus(String... responses) {
        return ("<?xml version=\"1.0\"?><d:multistatus xmlns:d=\"DAV:\">" + String.join("", responses)
                + "</d:multistatus>").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void keepsOnlyDirectChildrenOfTheRequestedPath() {
        List<WebDavListing.Entry> entries = WebDavListing.parse(multistatus(
                response(BASE, true, null, null),
                response(BASE + "2026-11/", true, null, "\"abc\""),
                response(BASE + "2026-10/", true, null, null),
                response(BASE + "2026-11/Empresas0.zip", false, "10", "\"x\""),
                response("/public.php/dav/files/OutroToken/2099-01/", true, null, null),
                response("https://malicioso.example.test" + BASE + "2026-12/", true, null, null),
                response(BASE + "..%2F2026-09/", true, null, null),
                response(BASE + "Empresas0.zip", false, "123", "\"etag-1\""),
                response(BASE + "estranho.zip", false, "1", "&lt;script&gt;")), BASE);
        assertThat(entries).extracting(WebDavListing.Entry::name)
                .containsExactly("2026-11", "2026-10", "Empresas0.zip", "estranho.zip");
        assertThat(entries.get(0).collection()).isTrue();
        assertThat(entries.get(2).size()).isEqualTo(123);
        assertThat(entries.get(2).etag()).isEqualTo("\"etag-1\"");
        // ETag fora do formato não vai para o banco nem para o S3
        assertThat(entries.get(3).etag()).isNull();
    }

    @Test
    void refusesDoctypeAndExternalEntities() {
        byte[] xxe = ("<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>" + BASE + "&x;/</d:href></d:response>"
                + "</d:multistatus>").getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> WebDavListing.parse(xxe, BASE)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void redirectsAndErrorsBecomeClosedCodes() {
        assertThat(ReceitaWebDavSource.statusFailure(302).code()).isEqualTo(RefreshFailure.SOURCE_REFUSED.name());
        assertThat(ReceitaWebDavSource.statusFailure(404).code()).isEqualTo(RefreshFailure.FILE_MISSING.name());
        assertThat(ReceitaWebDavSource.statusFailure(503).code()).isEqualTo(RefreshFailure.SOURCE_UNAVAILABLE.name());
        assertThat(ReceitaWebDavSource.statusFailure(401).code()).isEqualTo(RefreshFailure.SOURCE_INVALID.name());
    }

    @Test
    void guardRefusesEmptyListOtherHostsHttpAndInternalAddresses() throws Exception {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ReceitaEgressGuard publicDns = new ReceitaEgressGuard(List.of("arquivos.receitafederal.gov.br"),
                host -> new InetAddress[]{InetAddress.getByName("161.148.164.31")}, meters);
        publicDns.requireAllowed(URI.create("https://arquivos.receitafederal.gov.br/public.php/dav/files/x/"));
        assertThatThrownBy(() -> publicDns.requireAllowed(URI.create("http://arquivos.receitafederal.gov.br/")))
                .hasFieldOrPropertyWithValue("code", RefreshFailure.SOURCE_REFUSED.name());
        assertThatThrownBy(() -> publicDns.requireAllowed(URI.create("https://outro.gov.br/")))
                .hasFieldOrPropertyWithValue("code", RefreshFailure.SOURCE_REFUSED.name());
        assertThatThrownBy(() -> publicDns.requireAllowed(URI.create("https://user@arquivos.receitafederal.gov.br/")))
                .hasFieldOrPropertyWithValue("code", RefreshFailure.SOURCE_REFUSED.name());
        ReceitaEgressGuard empty = new ReceitaEgressGuard(List.of(),
                host -> new InetAddress[]{InetAddress.getByName("161.148.164.31")}, meters);
        assertThatThrownBy(() -> empty.requireAllowed(URI.create("https://arquivos.receitafederal.gov.br/")))
                .hasFieldOrPropertyWithValue("code", RefreshFailure.SOURCE_REFUSED.name());
        for (String internal : List.of("169.254.169.254", "10.0.0.5", "64:ff9b::a9fe:a9fe", "2002:a9fe:a9fe::")) {
            ReceitaEgressGuard rebound = new ReceitaEgressGuard(List.of("arquivos.receitafederal.gov.br"),
                    host -> new InetAddress[]{InetAddress.getByName("161.148.164.31"), InetAddress.getByName(internal)},
                    meters);
            assertThatThrownBy(() -> rebound.requireAllowed(URI.create("https://arquivos.receitafederal.gov.br/")))
                    .as(internal).hasFieldOrPropertyWithValue("code", RefreshFailure.SOURCE_REFUSED.name());
        }
        assertThat(meters.counter("companyregistry.source.refused", "reason", "internal_address").count()).isEqualTo(4);
    }

    @Test
    void slowBodyFailsAtTheTotalDeadlineEvenWhileBytesKeepArriving() throws Exception {
        java.io.InputStream trickle = new java.io.InputStream() {
            @Override
            public int read() throws java.io.IOException {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    throw new java.io.IOException(e);
                }
                return 'x';
            }
        };
        java.util.concurrent.ScheduledExecutorService watchdog = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        try (var in = new ReceitaWebDavSource.IdleTimeoutInputStream(trickle, java.time.Duration.ofSeconds(1),
                java.time.Duration.ofMillis(200), watchdog)) {
            long started = System.nanoTime();
            assertThatThrownBy(() -> {
                while (true) {
                    in.read();
                }
            }).isInstanceOf(java.io.IOException.class);
            assertThat(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).isLessThan(1000);
        } finally {
            watchdog.shutdownNow();
        }
    }
}
