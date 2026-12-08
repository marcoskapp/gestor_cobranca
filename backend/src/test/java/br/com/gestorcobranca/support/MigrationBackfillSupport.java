package br.com.gestorcobranca.support;

import org.flywaydb.core.Flyway;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Apoio dos ITs de preenchimento feito por migration (backfill): o banco chega ao estado real de antes da migration
 * ({@link #migrateWithout} — todas as outras faixas aplicadas), o teste semeia dados como {@code app_owner} e a
 * migration (com as posteriores do mesmo módulo) entra depois ({@link #migrateAll}), fora de ordem, como no deploy. O contexto Spring da
 * {@link IntegrationTest} sobe (é a mesma base dos ITs e reaproveita o contêiner do PostgreSQL), mas o teste não usa os
 * beans: trabalha só no banco novo, por JDBC.
 */
public abstract class MigrationBackfillSupport extends IntegrationTest {

    /**
     * Banco novo com todas as migrations menos a que começa com {@code versionPrefix} (ex.: {@code "V0329__"}) e as
     * posteriores a ela na mesma pasta de módulo: uma migration seguinte do módulo pode depender dela (ex.: a V0330 usa a
     * coluna criada pela V0329), e no deploy as duas entram juntas, na ordem. Limite: migration de outro módulo ou
     * repetível que dependa da retirada falharia antes dela (hoje não há nenhuma).
     */
    protected static String migrateWithout(String versionPrefix) throws IOException, URISyntaxException {
        String url = newEmptyDatabase();
        Path copy = migrationsWithout(versionPrefix);
        try {
            flyway(url, "filesystem:" + copy).migrate();
        } finally {
            deleteRecursively(copy);
        }
        return url;
    }

    /** Aplica o que falta (as migrations retiradas em {@link #migrateWithout}), na ordem. */
    protected static void migrateAll(String url) {
        flyway(url, "classpath:db/migration").migrate();
    }

    protected static Connection owner(String url) throws SQLException {
        return DriverManager.getConnection(url, "app_owner", ownerPassword());
    }

    /** Tenant da sessão (RLS forçada: o {@code app_owner} também só enxerga a assessoria corrente). */
    protected static void tenant(Statement st, UUID tenant) throws SQLException {
        st.execute("select set_config('app.tenant_id', '" + tenant + "', false)");
    }

    /** Texto de uma migration do classpath (ex.: {@code "payment/V0816__payment_creditor_report_title.sql"}). */
    protected static String migrationSql(String relativePath) throws IOException, URISyntaxException {
        return Files.readString(Path.of(MigrationBackfillSupport.class.getResource("/db/migration/" + relativePath)
                .toURI()));
    }

    /**
     * Assessoria ativa com credor, contrato de serviço e carteira; deixa o tenant na sessão. Devolve
     * {@code [credor, carteira]}.
     */
    protected static UUID[] seedTenantWithCreditor(Statement st, UUID tenant, String cnpj) throws SQLException {
        UUID creditor = UUID.randomUUID();
        UUID portfolio = UUID.randomUUID();
        insert(st, "organization", "tenant", values("id", q(tenant), "status", "'ACTIVE'",
                "cnpj", "'" + cnpj + "'", "contact_window_start", "time '08:00'",
                "contact_window_end", "time '20:00'", "slug", "'migr-" + tenant.toString().substring(0, 8) + "'"));
        tenant(st, tenant);
        insert(st, "organization", "creditor", values("id", q(creditor), "tenant_id", q(tenant),
                "status", "'ACTIVE'", "document", "'11444777000161'"));
        UUID contract = UUID.randomUUID();
        insert(st, "organization", "service_contract", values("id", q(contract), "tenant_id", q(tenant),
                "creditor_id", q(creditor), "status", "'ACTIVE'", "settlement_day", "10", "end_date", "null"));
        insert(st, "organization", "portfolio", values("id", q(portfolio), "tenant_id", q(tenant),
                "creditor_id", q(creditor), "contract_id", q(contract), "status", "'ACTIVE'",
                "valid_until", "null"));
        return new UUID[]{creditor, portfolio};
    }

    /** Credor a mais na assessoria corrente, com contrato e carteira. Devolve {@code [credor, carteira]}. */
    protected static UUID[] seedCreditor(Statement st, UUID tenant) throws SQLException {
        UUID creditor = UUID.randomUUID();
        UUID portfolio = UUID.randomUUID();
        UUID contract = UUID.randomUUID();
        insert(st, "organization", "creditor", values("id", q(creditor), "tenant_id", q(tenant),
                "status", "'ACTIVE'", "document", "'45997418000153'"));
        insert(st, "organization", "service_contract", values("id", q(contract), "tenant_id", q(tenant),
                "creditor_id", q(creditor), "status", "'ACTIVE'", "settlement_day", "10", "end_date", "null"));
        insert(st, "organization", "portfolio", values("id", q(portfolio), "tenant_id", q(tenant),
                "creditor_id", q(creditor), "contract_id", q(contract), "status", "'ACTIVE'",
                "valid_until", "null"));
        return new UUID[]{creditor, portfolio};
    }

    /** Devedor pessoa física fictício (documento cifrado de mentira; hash único por devedor). */
    protected static UUID seedDebtor(Statement st, UUID tenant) throws SQLException {
        UUID debtor = UUID.randomUUID();
        insert(st, "debt", "debtor", values("id", q(debtor), "tenant_id", q(tenant),
                "person_type", "'INDIVIDUAL'", "status", "'ACTIVE'", "document_encrypted", "'cifrado-ficticio'",
                "document_hash", "'" + (debtor.toString().replace("-", "") + "0".repeat(32)) + "'"));
        return debtor;
    }

    protected static Map<String, String> values(String... columnsAndValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < columnsAndValues.length; i += 2) {
            map.put(columnsAndValues[i], columnsAndValues[i + 1]);
        }
        return map;
    }

    protected static String q(UUID id) {
        return "'" + id + "'";
    }

    /**
     * Linha mínima: os valores dados mais um valor do tipo para cada coluna obrigatória sem padrão (o teste só precisa
     * das chaves e do status).
     */
    protected static void insert(Statement st, String schema, String table, Map<String, String> given)
            throws SQLException {
        List<String> columns = new ArrayList<>();
        List<String> values = new ArrayList<>();
        given.forEach((column, value) -> {
            columns.add(column);
            values.add(value);
        });
        try (Statement columnsQuery = st.getConnection().createStatement();
             ResultSet rs = columnsQuery.executeQuery("""
                select column_name, data_type from information_schema.columns
                 where table_schema = '%s' and table_name = '%s' and is_nullable = 'NO'
                   and column_default is null order by ordinal_position""".formatted(schema, table))) {
            while (rs.next()) {
                String column = rs.getString(1);
                if (given.containsKey(column)) {
                    continue;
                }
                columns.add(column);
                values.add(switch (rs.getString(2)) {
                    case "uuid" -> "gen_random_uuid()";
                    case "bigint", "integer", "smallint", "numeric" -> "0";
                    case "boolean" -> "false";
                    case "date" -> "current_date";
                    case "time without time zone" -> "time '08:00'";
                    case "timestamp with time zone" -> "now()";
                    default -> "'Teste'";
                });
            }
        }
        st.execute("insert into " + schema + "." + table + " (" + String.join(", ", columns) + ") values ("
                + String.join(", ", values) + ")");
    }

    /**
     * Cópia das migrations sem a que começa com {@code versionPrefix} e sem as posteriores da mesma pasta de módulo, em
     * {@code target/} (nunca no temporário do sistema); apagada por {@link #migrateWithout} logo depois do
     * {@code migrate}.
     */
    private static Path migrationsWithout(String versionPrefix) throws IOException, URISyntaxException {
        Path source = Path.of(MigrationBackfillSupport.class.getResource("/db/migration").toURI());
        Path removed = locate(source, versionPrefix);
        int removedVersion = version(removed);
        if (removedVersion == Integer.MIN_VALUE) {
            throw new IllegalArgumentException("Só migrations versionadas: " + removed.getFileName());
        }
        Path base = Files.createDirectories(Path.of("target", "migration-backfill"));
        Path target = Files.createTempDirectory(base, "sem-" + versionPrefix.replace("_", "").toLowerCase());
        try (Stream<Path> files = Files.walk(source)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                Path copy = target.resolve(source.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(copy);
                } else if (!(file.getParent().equals(removed.getParent()) && version(file) >= removedVersion)) {
                    Files.copy(file, copy);
                }
            }
        }
        return target;
    }

    private static Path locate(Path source, String versionPrefix) throws IOException {
        try (Stream<Path> files = Files.walk(source)) {
            List<Path> found = files.filter(f -> f.getFileName().toString().startsWith(versionPrefix)).toList();
            if (found.size() != 1) {
                throw new IllegalArgumentException("Esperava uma migration com o prefixo " + versionPrefix + ": " + found);
            }
            return found.get(0);
        }
    }

    /**
     * Número da versão de {@code V0330__nome.sql} (convenção do projeto: só dígitos; repetíveis ficam sempre).
     */
    private static int version(Path file) {
        String name = file.getFileName().toString();
        int end = name.indexOf("__");
        if (!name.startsWith("V") || end < 2) {
            return Integer.MIN_VALUE;
        }
        return Integer.parseInt(name.substring(1, end));
    }

    private static void deleteRecursively(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(file);
            }
        }
    }

    private static Flyway flyway(String url, String location) {
        return Flyway.configure().dataSource(url, "app_owner", ownerPassword()).locations(location)
                .defaultSchema("shared").createSchemas(true).outOfOrder(true).load();
    }
}
