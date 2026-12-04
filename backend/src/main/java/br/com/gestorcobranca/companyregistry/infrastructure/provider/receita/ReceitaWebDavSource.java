package br.com.gestorcobranca.companyregistry.infrastructure.provider.receita;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Fonte da Receita Federal: compartilhamento público Nextcloud em {@code arquivos.receitafederal.gov.br}, lido por
 * WebDAV ({@code companyregistry.md} §2). Só HTTPS, host da lista estrita, sem redirecionamento, sem proxy, sem
 * {@code TrustManager} próprio; respostas do {@code PROPFIND} limitadas a 1 MB; leitura do corpo com prazo de
 * inatividade. Nenhum link vindo da resposta é seguido: a URL é montada da configuração e da lista fechada de nomes.
 */
@Component
@ConditionalOnProperty(prefix = "app.companyregistry.source", name = "provider", havingValue = "receita")
class ReceitaWebDavSource implements CompanyRegistrySource {

    /** Limite da resposta do {@code PROPFIND}. */
    static final int MAX_LISTING_BYTES = 1024 * 1024;

    private static final Pattern MONTH = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    private static final String PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getetag/></d:prop></d:propfind>""";

    private final CompanyRegistryProperties.Source config;
    private final ReceitaEgressGuard guard;
    private final HttpClient client;
    private final ScheduledExecutorService watchdog;

    @Autowired
    ReceitaWebDavSource(CompanyRegistryProperties properties, MeterRegistry meterRegistry) {
        this(properties.source(), new ReceitaEgressGuard(properties.source().allowedHosts(), InetAddress::getAllByName,
                meterRegistry));
    }

    ReceitaWebDavSource(CompanyRegistryProperties.Source config, ReceitaEgressGuard guard) {
        this.config = config;
        this.guard = guard;
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(config.connectTimeout())
                .proxy(java.net.ProxySelector.of(null))
                .build();
        this.watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "companyregistry-download-watchdog");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Caminho da pasta do CNPJ no WebDAV, com a barra final. */
    String basePath() {
        return "/public.php/dav/files/" + config.shareToken() + "/" + config.path() + "/";
    }

    @PreDestroy
    void shutdown() {
        watchdog.shutdownNow();
    }

    @Override
    public List<YearMonth> releases() {
        List<YearMonth> months = new ArrayList<>();
        for (WebDavListing.Entry entry : list(basePath())) {
            if (entry.collection() && MONTH.matcher(entry.name()).matches()) {
                try {
                    months.add(YearMonth.parse(entry.name()));
                } catch (DateTimeParseException ignored) {
                    // formato conferido acima; mês impossível é ignorado
                }
            }
        }
        return months;
    }

    @Override
    public Map<String, RemoteFile> files(YearMonth month) {
        Map<String, RemoteFile> files = new LinkedHashMap<>();
        for (WebDavListing.Entry entry : list(basePath() + month + "/")) {
            if (!entry.collection() && RegistryRefreshService.FILES.contains(entry.name()) && entry.size() > 0
                    && entry.etag() != null) {
                files.put(entry.name(), new RemoteFile(entry.name(), entry.size(), entry.etag()));
            }
        }
        return files;
    }

    @Override
    public Download open(YearMonth month, String name) {
        if (!RegistryRefreshService.FILES.contains(name)) {
            throw new SourceException(RefreshFailure.SOURCE_INVALID.name(), "Arquivo fora da lista", null);
        }
        URI uri = uri(basePath() + month + "/" + name);
        guard.requireAllowed(uri);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(config.readTimeout()).GET().build();
        HttpResponse<InputStream> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw unavailable(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable(e);
        }
        if (response.statusCode() != 200) {
            closeQuietly(response.body());
            throw statusFailure(response.statusCode());
        }
        OptionalLong length = response.headers().firstValueAsLong("Content-Length");
        Optional<String> etag = response.headers().firstValue("ETag");
        if (length.isEmpty() || etag.isEmpty()) {
            closeQuietly(response.body());
            throw new SourceException(RefreshFailure.SOURCE_INVALID.name(), "Resposta sem tamanho ou ETag", null);
        }
        return new Download(new IdleTimeoutInputStream(response.body(), config.readTimeout(), config.maxFileDuration(),
                watchdog),
                length.getAsLong(), etag.get().strip());
    }

    private List<WebDavListing.Entry> list(String path) {
        URI uri = uri(path);
        guard.requireAllowed(uri);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(config.readTimeout())
                .header("Depth", "1")
                .header("Content-Type", "application/xml; charset=utf-8")
                .method("PROPFIND", HttpRequest.BodyPublishers.ofString(PROPFIND_BODY))
                .build();
        HttpResponse<InputStream> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw unavailable(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable(e);
        }
        try (InputStream body = new IdleTimeoutInputStream(response.body(), config.readTimeout(), config.readTimeout(),
                watchdog)) {
            if (response.statusCode() != 207) {
                throw statusFailure(response.statusCode());
            }
            byte[] bytes = body.readNBytes(MAX_LISTING_BYTES + 1);
            if (bytes.length > MAX_LISTING_BYTES) {
                throw new SourceException(RefreshFailure.SOURCE_INVALID.name(), "Listagem da Receita grande demais", null);
            }
            return WebDavListing.parse(bytes, path);
        } catch (IOException e) {
            throw unavailable(e);
        } catch (IllegalArgumentException e) {
            throw new SourceException(RefreshFailure.SOURCE_INVALID.name(), "Listagem da Receita inválida", null);
        }
    }

    private URI uri(String path) {
        return URI.create(config.baseUrl().toString() + path);
    }

    static SourceException statusFailure(int status) {
        if (status == 404) {
            return new SourceException(RefreshFailure.FILE_MISSING.name(), "Receita respondeu 404", null);
        }
        if (status >= 300 && status < 400) {
            return new SourceException(RefreshFailure.SOURCE_REFUSED.name(), "Redirecionamento recusado", null);
        }
        if (status >= 500 || status == 429) {
            return new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "Receita indisponível (" + status + ")", null);
        }
        return new SourceException(RefreshFailure.SOURCE_INVALID.name(), "Resposta inesperada (" + status + ")", null);
    }

    private static SourceException unavailable(Exception e) {
        return new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "Receita indisponível ("
                + e.getClass().getSimpleName() + ")", null);
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // resposta descartada
        }
    }

    /**
     * Corpo da resposta com prazo de inatividade e prazo total: sem bytes novos por {@code idle}, ou passado
     * {@code total} desde a abertura, o fluxo é fechado e a leitura falha (o {@code HttpClient} não tem prazo de leitura
     * do corpo; SEG-20261204-50).
     */
    static final class IdleTimeoutInputStream extends FilterInputStream {
        private final long idleNanos;
        private final long hardDeadline;
        private final ScheduledFuture<?> check;
        private volatile long lastProgress = System.nanoTime();
        private volatile boolean expired;

        IdleTimeoutInputStream(InputStream in, Duration idle, Duration total, ScheduledExecutorService watchdog) {
            super(in);
            this.idleNanos = idle.toNanos();
            this.hardDeadline = System.nanoTime() + total.toNanos();
            long period = Math.max(1, Math.min(Math.min(idle.toMillis(), total.toMillis()) / 4, 10_000));
            this.check = watchdog.scheduleAtFixedRate(this::expireIfIdle, period, period, TimeUnit.MILLISECONDS);
        }

        private void expireIfIdle() {
            long now = System.nanoTime();
            if (now - lastProgress > idleNanos || now - hardDeadline > 0) {
                expired = true;
                closeQuietly(in);
                check.cancel(false);
            }
        }

        @Override
        public int read() throws IOException {
            int b = guard(super.read());
            lastProgress = System.nanoTime();
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = guard(super.read(b, off, len));
            lastProgress = System.nanoTime();
            return n;
        }

        private int guard(int value) throws IOException {
            if (expired) {
                throw new IOException("leitura sem progresso");
            }
            return value;
        }

        @Override
        public void close() throws IOException {
            check.cancel(false);
            super.close();
        }
    }
}
