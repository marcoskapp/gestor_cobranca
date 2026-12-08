package br.com.gestorcobranca.companyregistry;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import br.com.gestorcobranca.companyregistry.domain.model.CompanyRecord;
import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.companyregistry.domain.model.RegistrationStatus;
import br.com.gestorcobranca.companyregistry.domain.model.Snapshot;
import br.com.gestorcobranca.companyregistry.domain.model.SnapshotStatus;
import br.com.gestorcobranca.companyregistry.domain.model.SpecialStatus;
import br.com.gestorcobranca.companyregistry.domain.model.TargetTable;
import br.com.gestorcobranca.companyregistry.spi.FixtureCompanies;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.support.IntegrationTest;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Base aberta do CNPJ contra PostgreSQL real ({@code companyregistry.md} §10): carga completa pela fonte fictícia,
 * consulta, minimização de pessoa natural, duplicados, proteção da tabela ativa (SEG-20261204-41), {@code TRUNCATE} que
 * não espera leituras (SEG-20261204-40), consulta durante a carga, plano pelo índice, privilégios mínimos dos papéis
 * (SEG-20261204-48) e nenhum CNPJ em log (SEG-20261204-43).
 */
@TestPropertySource(properties = {
        "app.companyregistry.source.provider=fixture",
        "app.companyregistry.limits.first-load-minimum=1"})
class CompanyRegistryIT extends IntegrationTest {

    // CNPJs alfanuméricos fictícios ("TT…"): nenhum CNPJ numérico real coincide
    static final String ACTIVE_LTDA = cnpj("TT000001");
    static final String RECOVERY_LTDA = cnpj("TT000002");
    static final String MEI_DECEASED = cnpj("TT000003");
    static final String CLOSED_LTDA = cnpj("TT000004");
    static final String ABSENT = cnpj("TT000099");

    @TestConfiguration
    static class Companies {
        @Bean
        FixtureCompanies testCompanies() {
            return () -> List.of(
                    new FixtureCompanies.FixtureCompany(ACTIVE_LTDA, 2, 2062, null),
                    new FixtureCompanies.FixtureCompany(RECOVERY_LTDA, 2, 2062, "RECUPERACAO JUDICIAL"),
                    new FixtureCompanies.FixtureCompany(MEI_DECEASED, 8, 2135, "ESPOLIO EV 407"),
                    new FixtureCompanies.FixtureCompany(CLOSED_LTDA, 8, 2062, null));
        }
    }

    @Autowired
    RegistryRefreshService refresh;
    @Autowired
    CompanyRegistryLookup lookup;
    @Autowired
    ReferenceDatabase database;
    @Autowired
    DataSource dataSource;
    @Autowired
    Clock clock;
    @Value("${spring.datasource.url}")
    String url;

    @BeforeEach
    void loadOnce() {
        if (lookup.currentSnapshot().isEmpty()) {
            Logger logger = (Logger) LoggerFactory.getLogger("br.com.gestorcobranca.companyregistry");
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                assertThat(refresh.runOnce(Instant.now().plusSeconds(600))).isEqualTo(RegistryRefreshService.Outcome.ACTIVATED);
            } finally {
                logger.detachAppender(appender);
            }
            // SEG-20261204-43: nenhum CNPJ (nem os fictícios do teste, nem o ruído "FX…") em mensagem ou par chave-valor
            for (ILoggingEvent event : appender.list) {
                String text = event.getFormattedMessage() + " " + event.getKeyValuePairs();
                assertThat(text).doesNotContainPattern("[0-9A-Z]{12}[0-9]{2}");
            }
        }
    }

    @Test
    void fullLoadActivatesTheMonthAndLookupAnswersOnlyTheMinimalColumns() {
        YearMonth month = YearMonth.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        assertThat(lookup.currentSnapshot()).hasValueSatisfying(s -> assertThat(s.referenceMonth()).isEqualTo(month));

        Map<Document, CompanyRegistration> found = lookup.find(List.of(Document.parse(ACTIVE_LTDA),
                Document.parse(RECOVERY_LTDA), Document.parse(MEI_DECEASED), Document.parse(CLOSED_LTDA),
                Document.parse(ABSENT)));
        assertThat(found).hasSize(4).doesNotContainKey(Document.parse(ABSENT));

        CompanyRegistration active = found.get(Document.parse(ACTIVE_LTDA));
        assertThat(active.status()).isEqualTo(CompanyRegistration.Status.ACTIVE);
        assertThat(active.legalNature()).isEqualTo(2062);
        assertThat(active.naturalPerson()).isFalse();
        assertThat(active.openedOn()).isEqualTo(LocalDate.of(2010, 3, 1));
        assertThat(active.mainCnae()).isEqualTo(4711302);
        assertThat(active.referenceMonth()).isEqualTo(month);

        assertThat(found.get(Document.parse(RECOVERY_LTDA)).specialStatus())
                .isEqualTo(CompanyRegistration.SpecialStatus.JUDICIAL_RECOVERY);

        // MEI: só situação, data e natureza — o motivo e o "espólio" (óbito do titular) nunca entram na base
        CompanyRegistration mei = found.get(Document.parse(MEI_DECEASED));
        assertThat(mei.naturalPerson()).isTrue();
        assertThat(mei.status()).isEqualTo(CompanyRegistration.Status.CLOSED);
        assertThat(mei.statusReason()).isNull();
        assertThat(mei.specialStatus()).isNull();
        assertThat(mei.openedOn()).isNull();
        assertThat(mei.mainCnae()).isNull();

        // staging esvaziado ao fim da carga (SEG-20261204-42)
        try (Connection loader = loader(); Statement st = loader.createStatement();
             ResultSet rs = st.executeQuery("select (select count(*) from companyregistry.stg_company)"
                     + " + (select count(*) from companyregistry.stg_establishment)")) {
            rs.next();
            assertThat(rs.getLong(1)).isZero();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        // nada novo na Receita: a próxima execução não faz nada
        assertThat(refresh.runOnce(Instant.now().plusSeconds(600))).isEqualTo(RegistryRefreshService.Outcome.UP_TO_DATE);
    }

    @Test
    void lookupRefusesCpfAndOversizedBatches() {
        assertThatThrownBy(() -> lookup.find(List.of(Document.parse("52998224725"))))
                .hasFieldOrPropertyWithValue("code", "company_registry.not_cnpj");
        List<Document> many = new ArrayList<>();
        for (int i = 0; i <= CompanyRegistryLookup.MAX_BATCH; i++) {
            many.add(Document.parse(cnpj("TU%06d".formatted(i))));
        }
        assertThatThrownBy(() -> lookup.find(many)).hasFieldOrPropertyWithValue("code", "company_registry.batch_too_large");
    }

    @Test
    void duplicatesAreExcludedAndUnknownNatureIsTreatedAsNaturalPerson() throws Exception {
        String duplicated = cnpj("TV000001");
        String withoutCompany = cnpj("TV000002");
        String companyTwice = cnpj("TV000003");
        String regular = cnpj("TV000004");
        TargetTable inactive = activeTable().other();
        // mês fictício em carga (o progresso da faixa é gravado na mesma transação dela; RC-01)
        Snapshot loading = new Snapshot(UUID.randomUUID(), YearMonth.of(2000, 1), inactive, SnapshotStatus.STAGED, 0,
                null, Map.of(), null, null, null, Map.of(SnapshotStatus.DISCOVERED, Instant.now()));
        database.inSession(session -> {
            session.insert(loading, Instant.now());
            session.truncateStaging();
            session.copyCompanies(List.of(new CompanyRecord(duplicated.substring(0, 8), 2062),
                    new CompanyRecord(companyTwice.substring(0, 8), 2062),
                    new CompanyRecord(companyTwice.substring(0, 8), 2135),
                    new CompanyRecord(regular.substring(0, 8), 2062)).iterator());
            session.copyEstablishments(List.of(
                    establishment(duplicated), establishment(duplicated),
                    establishment(withoutCompany), establishment(companyTwice), establishment(regular)).iterator());
            assertThat(session.stagingCounts().duplicateCompanyBases()).isEqualTo(1);
            session.truncateTarget(inactive);
            assertThat(session.loadRange(loading.id(), inactive, "00", null)).isEqualTo(3);
            return null;
        });
        try (Connection loader = loader(); Statement st = loader.createStatement();
             ResultSet rs = st.executeQuery("select cnpj, legal_nature, status_reason, special_status, main_cnae from "
                     + table(inactive) + " order by cnpj")) {
            List<String> seen = new ArrayList<>();
            while (rs.next()) {
                String cnpj = rs.getString(1);
                seen.add(cnpj);
                boolean natural = !cnpj.equals(regular);
                assertThat(rs.getObject(2) == null).as(cnpj).isEqualTo(natural);
                assertThat(rs.getObject(3) == null).as(cnpj).isEqualTo(natural);
                assertThat(rs.getObject(4) == null).as(cnpj).isEqualTo(natural);
                assertThat(rs.getObject(5) == null).as(cnpj).isEqualTo(natural);
            }
            assertThat(seen).containsExactly(withoutCompany, companyTwice, regular);
        }
        try (Connection runtime = dataSource.getConnection(); Statement st = runtime.createStatement();
             ResultSet rs = st.executeQuery("select load_cursor from companyregistry.snapshot where id = '"
                     + loading.id() + "'")) {
            rs.next();
            assertThat(rs.getString(1)).isEqualTo("00");
        }
        database.inSession(session -> {
            session.truncateTarget(inactive);
            session.truncateStaging();
            loading.rejected("TEST", Instant.now());
            session.save(loading, Instant.now());
            return null;
        });
        // a base ativa continua respondendo
        assertThat(lookup.find(List.of(Document.parse(ACTIVE_LTDA)))).hasSize(1);
    }

    @Test
    void theActiveTableNeverAcceptsWritesFromTheLoader() throws Exception {
        TargetTable activeTable = activeTable();
        String active = table(activeTable);
        try (Connection loader = loader(); Statement st = loader.createStatement()) {
            assertThatThrownBy(() -> st.execute("truncate " + active)).isInstanceOf(SQLException.class)
                    .extracting("SQLState").isEqualTo("42501");
            assertThatThrownBy(() -> st.execute("insert into " + active + " (cnpj, registration_status, legal_nature) "
                    + "values ('" + cnpj("TW000001") + "', 2, 2062)")).isInstanceOf(SQLException.class)
                    .extracting("SQLState").isEqualTo("42501");
        }
        assertThatThrownBy(() -> database.inSession(session -> {
            session.truncateTarget(activeTable);
            return null;
        })).isInstanceOf(ReferenceDatabase.DatabaseException.class)
                .extracting("failure").isEqualTo(RefreshFailure.ACTIVE_TABLE_PROTECTED);
    }

    @Test
    void truncateGivesUpInsteadOfQueueingBehindReaders() throws Exception {
        TargetTable inactive = activeTable().other();
        try (Connection reader = dataSource.getConnection()) {
            reader.setAutoCommit(false);
            try (Statement st = reader.createStatement()) {
                st.executeQuery("select count(*) from companyregistry.establishment_current").close();
            }
            long started = System.nanoTime();
            assertThatThrownBy(() -> database.inSession(session -> {
                session.truncateTarget(inactive);
                return null;
            })).isInstanceOf(ReferenceDatabase.DatabaseException.class)
                    .extracting("failure").isEqualTo(RefreshFailure.LOCK_TIMEOUT);
            assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)).isLessThan(15);
            reader.rollback();
        }
    }

    @Test
    void lookupAnswersWhileTheLoadIsWritingTheInactiveTable() throws Exception {
        TargetTable inactive = activeTable().other();
        try (Connection loader = loader()) {
            loader.setAutoCommit(false);
            try (Statement st = loader.createStatement()) {
                st.execute("insert into " + table(inactive) + " (cnpj, registration_status, legal_nature) values ('"
                        + cnpj("TX000001") + "', 2, 2062)");
            }
            Map<Document, CompanyRegistration> found = CompletableFuture
                    .supplyAsync(() -> lookup.find(List.of(Document.parse(ACTIVE_LTDA))))
                    .get(5, TimeUnit.SECONDS);
            assertThat(found).hasSize(1);
            loader.rollback();
        }
    }

    @Test
    void lookupUsesTheIndexOfTheActiveTableOnly() throws Exception {
        try (Connection runtime = dataSource.getConnection()) {
            runtime.setAutoCommit(false);
            try (Statement st = runtime.createStatement()) {
                st.execute("set local enable_seqscan = off");
            }
            StringBuilder plan = new StringBuilder();
            try (PreparedStatement ps = runtime.prepareStatement("explain (analyze, costs off) select cnpj from "
                    + "companyregistry.establishment_current where cnpj = any(cast(? as varchar[]))")) {
                ps.setArray(1, runtime.createArrayOf("varchar", new Object[]{ACTIVE_LTDA, CLOSED_LTDA}));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        plan.append(rs.getString(1)).append('\n');
                    }
                }
            }
            runtime.rollback();
            assertThat(plan.toString()).contains("Index").contains("never executed").doesNotContain("Seq Scan");
        }
    }

    @Test
    void rolesHaveOnlyTheMinimalPrivileges() throws Exception {
        try (Connection runtime = dataSource.getConnection(); Statement st = runtime.createStatement()) {
            List<String> granted = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("""
                    select c.relname, p.privilege
                    from pg_class c join pg_namespace n on n.oid = c.relnamespace
                    cross join unnest(array['SELECT','INSERT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER']) p(privilege)
                    where n.nspname = 'companyregistry' and c.relkind in ('r', 'v', 'm', 'p', 'f')
                      and has_table_privilege('app_runtime', c.oid, p.privilege)
                    order by 1, 2""")) {
                while (rs.next()) {
                    granted.add(rs.getString(1) + ":" + rs.getString(2));
                }
            }
            // pedido da plataforma: a aplicação só grava e lê; quem muda o estado é o job (ADR 0019, SEG-20261207-11)
            assertThat(granted).containsExactly("establishment_current:SELECT", "operation_request:INSERT",
                    "operation_request:SELECT", "snapshot:SELECT");
            assertThatThrownBy(() -> st.executeQuery("select * from companyregistry.establishment_a"))
                    .isInstanceOf(SQLException.class).extracting("SQLState").isEqualTo("42501");

            try (ResultSet rs = st.executeQuery("""
                    select n.nspname from pg_namespace n
                    where has_schema_privilege('app_reference_loader', n.oid, 'USAGE')
                      and n.nspname not in ('pg_catalog', 'information_schema', 'public')""")) {
                List<String> schemas = new ArrayList<>();
                while (rs.next()) {
                    schemas.add(rs.getString(1));
                }
                assertThat(schemas).containsExactly("companyregistry");
            }
            try (ResultSet rs = st.executeQuery("""
                    select count(*) from pg_namespace n where has_schema_privilege('app_reference_loader', n.oid, 'CREATE')""")) {
                rs.next();
                assertThat(rs.getLong(1)).isZero();
            }
            List<String> loaderGrants = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("""
                    select c.relname || ':' || p.privilege
                    from pg_class c join pg_namespace n on n.oid = c.relnamespace
                    cross join unnest(array['SELECT','INSERT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER']) p(privilege)
                    where n.nspname not in ('pg_catalog', 'information_schema') and n.nspname not like 'pg_toast%'
                      and c.relkind in ('r', 'v', 'm', 'p', 'f')
                      and has_table_privilege('app_reference_loader_login', c.oid, p.privilege)
                    order by 1""")) {
                while (rs.next()) {
                    loaderGrants.add(rs.getString(1));
                }
            }
            List<String> expected = new ArrayList<>();
            for (String t : List.of("snapshot", "snapshot_file")) {
                expected.addAll(List.of(t + ":INSERT", t + ":SELECT", t + ":UPDATE"));
            }
            for (String t : List.of("establishment_a", "establishment_b", "stg_company", "stg_establishment")) {
                expected.addAll(List.of(t + ":INSERT", t + ":SELECT", t + ":TRUNCATE"));
            }
            expected.add("operation_request:SELECT");
            assertThat(loaderGrants).containsExactlyInAnyOrderElementsOf(expected);
            // o job só muda o desfecho do pedido: nunca a ação, o mês, quem pediu ou a verificação do MFA
            try (ResultSet rs = st.executeQuery("""
                    select a.attname from pg_attribute a
                    where a.attrelid = 'companyregistry.operation_request'::regclass and a.attnum > 0
                      and not a.attisdropped
                      and has_column_privilege('app_reference_loader_login', a.attrelid, a.attnum, 'UPDATE')
                    order by 1""")) {
                List<String> columns = new ArrayList<>();
                while (rs.next()) {
                    columns.add(rs.getString(1));
                }
                assertThat(columns).containsExactly("applied_at", "result_code", "status");
            }
            try (ResultSet rs = st.executeQuery("""
                    select has_any_column_privilege('app_runtime', 'companyregistry.operation_request', 'UPDATE')""")) {
                rs.next();
                assertThat(rs.getBoolean(1)).isFalse();
            }
            for (String role : List.of("pg_read_server_files", "pg_write_server_files", "pg_execute_server_program",
                    "app_runtime", "app_owner")) {
                try (ResultSet rs = st.executeQuery("select pg_has_role('app_reference_loader_login', '" + role + "', 'MEMBER')")) {
                    rs.next();
                    assertThat(rs.getBoolean(1)).as(role).isFalse();
                }
            }
            try (ResultSet rs = st.executeQuery("""
                    select count(*) from information_schema.columns
                    where table_schema = 'companyregistry' and column_name = 'tenant_id'""")) {
                rs.next();
                assertThat(rs.getLong(1)).isZero();
            }
            try (ResultSet rs = st.executeQuery("""
                    select coalesce(array_to_string(reloptions, ','), '') from pg_class
                    where oid = 'companyregistry.establishment_current'::regclass""")) {
                rs.next();
                assertThat(rs.getString(1)).doesNotContain("security_invoker");
            }
        }
        try (Connection loader = loader(); Statement st = loader.createStatement()) {
            assertThatThrownBy(() -> st.execute("copy companyregistry.stg_company from '/etc/passwd'"))
                    .isInstanceOf(SQLException.class).extracting("SQLState").isEqualTo("42501");
            assertThatThrownBy(() -> st.execute("copy companyregistry.stg_company from program 'id'"))
                    .isInstanceOf(SQLException.class).extracting("SQLState").isEqualTo("42501");
        }
    }

    @Test
    void naturalPersonCheckHoldsEvenForTheTableOwner() throws Exception {
        String inactive = table(activeTable().other());
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword())) {
            owner.setAutoCommit(false);
            try (Statement st = owner.createStatement()) {
                assertThatThrownBy(() -> st.execute("insert into " + inactive
                        + " (cnpj, registration_status, status_reason, legal_nature) values ('" + cnpj("TY000001")
                        + "', 8, 1, 2135)")).isInstanceOf(SQLException.class).extracting("SQLState").isEqualTo("23514");
            }
            owner.rollback();
            try (Statement st = owner.createStatement()) {
                assertThatThrownBy(() -> st.execute("insert into " + inactive
                        + " (cnpj, registration_status, main_cnae, legal_nature) values ('" + cnpj("TY000002")
                        + "', 2, 4711302, null)")).isInstanceOf(SQLException.class).extracting("SQLState").isEqualTo("23514");
            }
            owner.rollback();
        }
    }

    // ------------------------------------------------------------------ apoio

    private TargetTable activeTable() throws SQLException {
        try (Connection runtime = dataSource.getConnection(); Statement st = runtime.createStatement();
             ResultSet rs = st.executeQuery("select target_table from companyregistry.snapshot where status = 'ACTIVE'")) {
            assertThat(rs.next()).isTrue();
            return TargetTable.valueOf(rs.getString(1));
        }
    }

    private Connection loader() throws SQLException {
        return DriverManager.getConnection(url, "app_reference_loader_login", referenceLoaderPassword());
    }

    private static String table(TargetTable table) {
        return table == TargetTable.A ? "companyregistry.establishment_a" : "companyregistry.establishment_b";
    }

    private static EstablishmentRecord establishment(String cnpj) {
        return new EstablishmentRecord(cnpj, RegistrationStatus.ACTIVE, LocalDate.of(2020, 1, 1), 1,
                LocalDate.of(2010, 1, 1), 4711302, SpecialStatus.OTHER, LocalDate.of(2024, 1, 1));
    }

    /** CNPJ alfanumérico fictício: 8 caracteres de raiz + "0001" + DV (ASCII − 48, módulo 11). */
    static String cnpj(String base) {
        String twelve = base + "0001";
        int first = dv(twelve);
        int second = dv(twelve + first);
        return twelve + first + second;
    }

    private static int dv(String base) {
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
