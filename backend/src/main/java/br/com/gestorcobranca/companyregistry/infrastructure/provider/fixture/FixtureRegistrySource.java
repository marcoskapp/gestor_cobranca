package br.com.gestorcobranca.companyregistry.infrastructure.provider.fixture;

import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.companyregistry.spi.FixtureCompanies;
import br.com.gestorcobranca.companyregistry.spi.FixtureCompanies.FixtureCompany;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Fonte fictícia da base do CNPJ ({@code companyregistry.md} §10): gera, no layout da Receita, os zips de Empresas e
 * Estabelecimentos com as empresas informadas pela SPI {@link FixtureCompanies} (o sandbox informa os CNPJs fictícios
 * dos devedores PJ) mais linhas de ruído com CNPJ alfanumérico fictício. Publica o mês corrente. Nenhum acesso à
 * internet e nenhum dado real; recusada no perfil {@code prod}.
 */
@Component
@ConditionalOnProperty(prefix = "app.companyregistry.source", name = "provider", havingValue = "fixture")
class FixtureRegistrySource implements CompanyRegistrySource {

    /** Linhas de ruído (CNPJ alfanumérico fictício "FX…"), para a validação de plausibilidade ter volume. */
    static final int NOISE = 400;

    private final ObjectProvider<FixtureCompanies> companies;
    private final Clock clock;
    private final Map<YearMonth, Map<String, byte[]>> cache = new LinkedHashMap<>();

    FixtureRegistrySource(ObjectProvider<FixtureCompanies> companies, Clock clock, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("app.companyregistry.source.provider=fixture não é permitido no perfil prod");
        }
        this.companies = companies;
        this.clock = clock;
    }

    @Override
    public List<YearMonth> releases() {
        return List.of(YearMonth.now(clock.withZone(TimeConfig.BUSINESS_ZONE)));
    }

    @Override
    public synchronized Map<String, RemoteFile> files(YearMonth month) {
        Map<String, RemoteFile> files = new LinkedHashMap<>();
        build(month).forEach((name, bytes) -> files.put(name, new RemoteFile(name, bytes.length, etag(bytes))));
        return files;
    }

    @Override
    public synchronized Download open(YearMonth month, String name) {
        byte[] bytes = build(month).get(name);
        if (bytes == null) {
            throw new SourceException(RefreshFailure.FILE_MISSING.name(), "Arquivo fictício inexistente", null);
        }
        return new Download(new ByteArrayInputStream(bytes), bytes.length, etag(bytes));
    }

    private Map<String, byte[]> build(YearMonth month) {
        return cache.computeIfAbsent(month, m -> generate(rows()));
    }

    /** Empresas da SPI mais o ruído, sem CNPJ repetido. */
    List<FixtureCompany> rows() {
        Map<String, FixtureCompany> rows = new LinkedHashMap<>();
        companies.orderedStream().flatMap(c -> c.companies().stream())
                .filter(c -> Document.isValid(Document.DocumentType.CNPJ, c.cnpj()))
                .forEach(c -> rows.putIfAbsent(c.cnpj(), c));
        for (int i = 0; i < NOISE; i++) {
            String cnpj = noiseCnpj(i);
            rows.putIfAbsent(cnpj, new FixtureCompany(cnpj, noiseStatus(i), i % 10 == 0 ? 2135 : 2062,
                    i % 50 == 7 ? "RECUPERACAO JUDICIAL" : i % 50 == 21 ? "FALIDO" : null));
        }
        return List.copyOf(rows.values());
    }

    static Map<String, byte[]> generate(List<FixtureCompany> rows) {
        List<List<String>> companies = new ArrayList<>();
        List<List<String>> establishments = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            companies.add(new ArrayList<>());
            establishments.add(new ArrayList<>());
        }
        for (int i = 0; i < rows.size(); i++) {
            FixtureCompany row = rows.get(i);
            String base = row.cnpj().substring(0, 8);
            int file = Math.floorMod(base.hashCode(), 10);
            companies.get(file).add(line(base, "EMPRESA FICTICIA " + (i + 1) + " LTDA", "%04d".formatted(row.legalNature()),
                    "49", "1000,00", "01", ""));
            String[] f = new String[30];
            java.util.Arrays.fill(f, "");
            f[0] = base;
            f[1] = row.cnpj().substring(8, 12);
            f[2] = row.cnpj().substring(12);
            f[3] = "1";
            f[4] = "NOME FANTASIA FICTICIO";
            f[5] = "%02d".formatted(row.status());
            f[6] = "20200115";
            f[7] = row.status() == 2 ? "00" : "01";
            f[10] = "20100301";
            f[11] = "4711302";
            f[13] = "RUA";
            f[14] = "FICTICIA";
            f[19] = "SP";
            f[27] = "contato@exemplo.test";
            if (row.specialStatus() != null) {
                f[28] = row.specialStatus();
                f[29] = "20240510";
            }
            establishments.get(file).add(line(f));
        }
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            files.put(RegistryRefreshService.COMPANY_FILES.get(i), zip("K3241.K03200Y" + i + ".D00000.EMPRECSV", companies.get(i)));
        }
        for (int i = 0; i < 10; i++) {
            files.put(RegistryRefreshService.ESTABLISHMENT_FILES.get(i), zip("K3241.K03200Y" + i + ".D00000.ESTABELE",
                    establishments.get(i)));
        }
        return files;
    }

    private static String line(String... fields) {
        return "\"" + String.join("\";\"", fields) + "\"";
    }

    private static byte[] zip(String entryName, List<String> lines) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            ZipEntry entry = new ZipEntry(entryName);
            entry.setTime(0);
            zip.putNextEntry(entry);
            for (String line : lines) {
                zip.write((line + "\n").getBytes(StandardCharsets.ISO_8859_1));
            }
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static String etag(byte[] bytes) {
        try {
            return "\"fx-" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 24) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int noiseStatus(int i) {
        int slot = i % 20;
        if (slot < 9) {
            return 2;
        }
        if (slot < 13 || slot >= 17) {
            return 8;
        }
        if (slot < 15) {
            return 4;
        }
        return slot == 15 ? 3 : 1;
    }

    /** CNPJ alfanumérico fictício "FX" + 6 dígitos + "0001" + DV (letras: nenhum CNPJ numérico real coincide). */
    static String noiseCnpj(int i) {
        String twelve = "FX" + "%06d".formatted(i) + "0001";
        return twelve + checkDigits(twelve);
    }

    /** Dígitos verificadores do CNPJ (alfanumérico: valor do caractere = código ASCII − 48). */
    static String checkDigits(String twelve) {
        int first = digit(twelve);
        int second = digit(twelve + first);
        return "" + first + second;
    }

    private static int digit(String base) {
        int sum = 0;
        int weight = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            sum += (base.charAt(i) - '0') * weight;
            weight = weight == 9 ? 2 : weight + 1;
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
