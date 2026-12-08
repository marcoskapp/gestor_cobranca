package br.com.gestorcobranca.companyregistry.application;

import br.com.gestorcobranca.companyregistry.domain.service.PlausibilityRules;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Parâmetros do módulo companyregistry ({@code app.companyregistry.*}; {@code companyregistry.md}). Validados na
 * subida (SEG-20261204-44): configuração inválida impede a aplicação de subir.
 *
 * @param refresh  job mensal (ligado só onde a carga deve rodar)
 * @param source   fonte dos arquivos: {@code none} (padrão), {@code receita} ou {@code fixture} (sandbox, local, testes)
 * @param limits   tetos de leitura e plausibilidade
 * @param loader   credencial do papel {@code app_reference_loader_login}
 */
@ConfigurationProperties(prefix = "app.companyregistry")
public record CompanyRegistryProperties(Refresh refresh, Source source, Limits limits, Loader loader) {

    private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9]{8,64}$");
    private static final Pattern PATH_SEGMENT = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern HOST = Pattern.compile("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$");

    public CompanyRegistryProperties {
        refresh = refresh == null ? new Refresh(false, null, null, null, null) : refresh;
        source = source == null ? new Source(null, null, null, null, null, null, null, null) : source;
        limits = limits == null ? new Limits(null, null, null, null, null) : limits;
        loader = loader == null ? new Loader(null, null, null) : loader;
        if (source.maxFileDuration().compareTo(refresh.runDeadline()) >= 0) {
            throw new IllegalStateException("app.companyregistry.source.max-file-duration precisa ser menor que run-deadline");
        }
        if (source.provider() == Provider.RECEITA && limits.firstLoadMinimum() < PlausibilityRules.FIRST_LOAD_MINIMUM) {
            throw new IllegalStateException("app.companyregistry.limits.first-load-minimum abaixo do mínimo da base real");
        }
    }

    public enum Provider {
        NONE, RECEITA, FIXTURE
    }

    /**
     * @param enabled job ligado nesta instância (todas as instâncias podem ligar: a trava escolhe uma)
     * @param cron    horário diário de conferência (padrão 20:30, depois da janela de contato)
     * @param runDeadline prazo máximo de cada execução; o que faltar continua no dia seguinte
     * @param windowEnd   fim da janela livre (padrão 00:05 de Brasília, antes da janela noturna 00:10–06:10 dos outros
     *                    jobs e do backup do RDS): nenhuma execução passa dele
     * @param windowStart início da janela livre (padrão 20:30): pedido da plataforma fora dela só faz a execução leve
     *                    (decisão 1968)
     */
    public record Refresh(boolean enabled, String cron, Duration runDeadline, java.time.LocalTime windowEnd,
                          java.time.LocalTime windowStart) {
        public Refresh {
            windowStart = windowStart == null ? java.time.LocalTime.of(20, 30) : windowStart;
            cron = cron == null || cron.isBlank() ? "0 30 20 * * *" : cron;
            runDeadline = runDeadline == null ? Duration.ofHours(7) : runDeadline;
            windowEnd = windowEnd == null ? java.time.LocalTime.of(0, 5) : windowEnd;
        }
    }

    /**
     * @param baseUrl        raiz HTTPS do compartilhamento da Receita (só esquema e host)
     * @param shareToken     token público do compartilhamento Nextcloud da Receita (muda de tempos em tempos)
     * @param path           caminho da pasta do CNPJ dentro do compartilhamento
     * @param allowedHosts   lista estrita de hosts (vazia recusa tudo)
     */
    public record Source(Provider provider, URI baseUrl, String shareToken, String path, List<String> allowedHosts,
                         Duration connectTimeout, Duration readTimeout, Duration maxFileDuration) {
        public Source {
            // prazo total de cada download (SEG-20261204-50): corpo entregue devagar não prende o job e a trava
            maxFileDuration = maxFileDuration == null ? Duration.ofHours(3) : maxFileDuration;
            provider = provider == null ? Provider.NONE : provider;
            baseUrl = baseUrl == null ? URI.create("https://arquivos.receitafederal.gov.br") : baseUrl;
            path = path == null || path.isBlank() ? "Dados/Cadastros/CNPJ" : path;
            allowedHosts = allowedHosts == null || allowedHosts.isEmpty()
                    ? List.of("arquivos.receitafederal.gov.br") : List.copyOf(allowedHosts);
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(20) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofMinutes(2) : readTimeout;
            if (provider == Provider.RECEITA) {
                if (!"https".equals(baseUrl.getScheme()) || baseUrl.getHost() == null || baseUrl.getUserInfo() != null
                        || baseUrl.getPort() != -1 || !(baseUrl.getRawPath() == null || baseUrl.getRawPath().isEmpty())
                        || baseUrl.getRawQuery() != null || baseUrl.getRawFragment() != null) {
                    throw new IllegalStateException("app.companyregistry.source.base-url: só https://<host>");
                }
                if (shareToken == null || !TOKEN.matcher(shareToken).matches()) {
                    throw new IllegalStateException("app.companyregistry.source.share-token em formato inválido");
                }
                for (String segment : path.split("/", -1)) {
                    if (!PATH_SEGMENT.matcher(segment).matches()) {
                        throw new IllegalStateException("app.companyregistry.source.path em formato inválido");
                    }
                }
                for (String host : allowedHosts) {
                    if (host == null || !HOST.matcher(host).matches()) {
                        throw new IllegalStateException("app.companyregistry.source.allowed-hosts: host exato, sem curinga");
                    }
                }
                if (!allowedHosts.contains(baseUrl.getHost())) {
                    throw new IllegalStateException("app.companyregistry.source.base-url fora de allowed-hosts");
                }
            }
        }
    }

    /**
     * @param maxFileBytes          teto de cada zip baixado
     * @param maxUncompressedBytes  teto descompactado de cada zip
     * @param maxMonthUncompressedBytes teto descompactado somado do mês
     * @param maxCompressionRatio   razão máxima entre descompactado e compactado (bomba de descompressão)
     * @param firstLoadMinimum      mínimo de estabelecimentos na primeira carga (menor só na fonte fictícia)
     */
    public record Limits(Long maxFileBytes, Long maxUncompressedBytes, Long maxMonthUncompressedBytes,
                         Integer maxCompressionRatio, Long firstLoadMinimum) {
        public Limits {
            maxFileBytes = maxFileBytes == null ? 5L * 1024 * 1024 * 1024 : maxFileBytes;
            maxUncompressedBytes = maxUncompressedBytes == null ? 10L * 1024 * 1024 * 1024 : maxUncompressedBytes;
            maxMonthUncompressedBytes = maxMonthUncompressedBytes == null ? 60L * 1024 * 1024 * 1024 : maxMonthUncompressedBytes;
            maxCompressionRatio = maxCompressionRatio == null ? 50 : maxCompressionRatio;
            firstLoadMinimum = firstLoadMinimum == null ? PlausibilityRules.FIRST_LOAD_MINIMUM : firstLoadMinimum;
        }
    }

    /**
     * @param url      URL JDBC (padrão: a mesma da aplicação, {@code spring.datasource.url})
     * @param username usuário do loader (padrão {@code app_reference_loader_login})
     * @param password senha; sem ela, o job fica desligado
     */
    public record Loader(String url, String username, String password) {
        public Loader {
            username = username == null || username.isBlank() ? "app_reference_loader_login" : username;
        }

        public boolean configured() {
            return password != null && !password.isBlank();
        }

        @Override
        public String toString() {
            return "Loader[url=" + url + ", username=" + username + ", password=" + (configured() ? "***" : "") + "]";
        }
    }
}
