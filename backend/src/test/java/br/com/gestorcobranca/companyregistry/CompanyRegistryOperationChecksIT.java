package br.com.gestorcobranca.companyregistry;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;
import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Conferências do executor dos pedidos da plataforma contra PostgreSQL real, sob as travas ({@code JdbcReferenceDatabase};
 * ADR 0019; SEG-20261207-11, SEG-20261208-03; decisão 1972): voltar com a tabela do anterior reaproveitada ou com mês em
 * andamento nela; liberar um mês cuja tabela outra carga (mesmo descartada) já usou; tentar de novo quando a tabela do
 * mês voltou a ser a ativa. Os estados são montados como dono, sem carga real; a execução leve só aplica o pedido.
 */
@TestPropertySource(properties = {
        "app.companyregistry.source.provider=fixture",
        "app.companyregistry.limits.first-load-minimum=1",
        "app.companyregistry.refresh.request-poll=PT1H"})
class CompanyRegistryOperationChecksIT extends IntegrationTest {

    private static final YearMonth JAN = YearMonth.of(2026, 1);
    private static final YearMonth FEB = YearMonth.of(2026, 2);
    private static final YearMonth MAR = YearMonth.of(2026, 3);
    private static final String COUNTS = """
            {"establishments_read": 100, "loaded": 100, "loaded_active": 40, "loaded_without_nature": 0}""";

    @Autowired
    RegistryRefreshService refresh;
    @Autowired
    CompanyRegistryLookup lookup;
    @Autowired
    OperationRequests requests;
    @Value("${spring.datasource.url}")
    String url;

    private final Instant base = Instant.now().minus(Duration.ofDays(30)).truncatedTo(ChronoUnit.MICROS);

    @BeforeEach
    void clean() throws SQLException {
        exec("truncate companyregistry.operation_request, companyregistry.snapshot_file, companyregistry.snapshot");
    }

    @Test
    void rollbackIsRefusedWhenALaterLoadReusedThePreviousTableOrIsInProgressOnIt() throws SQLException {
        UUID previous = month(JAN, "B", "RETIRED", 1, "retired_at = now()");
        UUID active = month(FEB, "A", "ACTIVE", 2, null);
        // o mês seguinte chegou ao staging na tabela do anterior e foi recusado
        UUID later = month(MAR, "B", "REJECTED", 3, "failure_step = 'validation', failure_code = 'TOO_FEW_ROWS'");

        UUID reused = request(OperationAction.ROLLBACK, active);
        applyPending();
        assertThat(requests.find(reused)).hasValueSatisfying(r -> assertThat(r.result()).isEqualTo(OperationResult.TABLE_REUSED));
        assertThat(statusOf(active)).isEqualTo("ACTIVE");
        assertThat(statusOf(previous)).isEqualTo("RETIRED");

        // em andamento na tabela do anterior, ainda sem staging
        exec("update companyregistry.snapshot set status = 'DOWNLOADED', staged_at = null, failure_step = null,"
                + " failure_code = null where id = '" + later + "'");
        UUID busy = request(OperationAction.ROLLBACK, active);
        applyPending();
        assertThat(requests.find(busy)).hasValueSatisfying(r -> assertThat(r.result()).isEqualTo(OperationResult.IN_PROGRESS));
        assertThat(statusOf(active)).isEqualTo("ACTIVE");
    }

    @Test
    void releaseIsRefusedWhenALaterDiscardedLoadReusedTheTableAndActivatesOtherwise() throws SQLException {
        UUID jan = month(JAN, "A", "ACTIVE", 1, null);
        UUID feb = month(FEB, "B", "REJECTED", 2, "failure_step = 'validation', failure_code = 'ACTIVE_SHARE'");
        // carga posterior na mesma tabela, depois descartada pela volta ao anterior: o conteúdo de B já é dela
        UUID mar = month(MAR, "B", "DISCARDED", 3, null);

        UUID reused = request(OperationAction.RELEASE, feb);
        applyPending();
        assertThat(requests.find(reused)).hasValueSatisfying(r -> assertThat(r.result()).isEqualTo(OperationResult.TABLE_REUSED));
        assertThat(statusOf(feb)).isEqualTo("REJECTED");
        assertThat(lookup.currentSnapshot()).hasValueSatisfying(s -> assertThat(s.loadId()).isEqualTo(jan));

        exec("delete from companyregistry.operation_request");
        exec("delete from companyregistry.snapshot where id = '" + mar + "'");
        UUID released = request(OperationAction.RELEASE, feb);
        applyPending();
        assertThat(requests.find(released)).hasValueSatisfying(r -> {
            assertThat(r.status()).isEqualTo(OperationRequests.Status.APPLIED);
            assertThat(r.result()).isEqualTo(OperationResult.RELEASED);
        });
        assertThat(statusOf(feb)).isEqualTo("ACTIVE");
        assertThat(statusOf(jan)).isEqualTo("RETIRED");
        assertThat(lookup.currentSnapshot()).hasValueSatisfying(s -> assertThat(s.loadId()).isEqualTo(feb));
    }

    @Test
    void retryMovesToTheOtherTableFromTheDownloadWhenTheMonthTableIsActiveAgain() throws SQLException {
        // depois da volta ao anterior, a tabela do mês que falhou na troca voltou a ser a ativa
        month(JAN, "A", "ACTIVE", 1, null);
        month(FEB, "B", "DISCARDED", 2, null);
        UUID mar = month(MAR, "A", "FAILED", 3, "failure_step = 'activation', failure_code = 'LOCK_TIMEOUT'");

        UUID retry = request(OperationAction.RETRY, mar);
        applyPending();
        assertThat(requests.find(retry)).hasValueSatisfying(r -> assertThat(r.result()).isEqualTo(OperationResult.RETRY_ARMED));
        assertThat(statusOf(mar)).isEqualTo("DISCOVERED");
        assertThat(query("select target_table from companyregistry.snapshot where id = '" + mar + "'")).isEqualTo("B");
    }

    @Test
    void retryRestartsFromTheDownloadWhenALaterDiscardedLoadReusedTheMonthTable() throws SQLException {
        // FEB falhou na troca em B; MAR passou por B (e pelo staging) depois e foi descartado; JAN voltou a valer em A
        month(JAN, "A", "ACTIVE", 1, null);
        UUID feb = month(FEB, "B", "FAILED", 2, "failure_step = 'activation', failure_code = 'LOCK_TIMEOUT'");
        month(MAR, "B", "DISCARDED", 3, null);

        UUID retry = request(OperationAction.RETRY, feb);
        applyPending();
        assertThat(requests.find(retry)).hasValueSatisfying(r -> assertThat(r.result()).isEqualTo(OperationResult.RETRY_ARMED));
        assertThat(statusOf(feb)).isEqualTo("DISCOVERED");
        assertThat(query("select target_table from companyregistry.snapshot where id = '" + feb + "'")).isEqualTo("B");
    }

    /** Mês com as contagens plausíveis, chegado ao staging na ordem dada (minutos depois de {@code base}). */
    private UUID month(YearMonth month, String table, String status, int order, String extra) throws SQLException {
        UUID id = UUID.randomUUID();
        Instant at = base.plus(Duration.ofMinutes(order));
        try (Connection owner = owner(); PreparedStatement ps = owner.prepareStatement("""
                insert into companyregistry.snapshot (id, reference_month, target_table, status, stats, loaded_rows,
                    created_at, updated_at, discovered_at, staged_at, activated_at, discarded_at)
                values (?, ?, ?, ?, cast(? as jsonb), 100, ?, ?, ?, ?, ?, ?)""")) {
            ps.setObject(1, id);
            ps.setObject(2, month.atDay(1));
            ps.setString(3, table);
            ps.setString(4, status);
            ps.setString(5, COUNTS);
            for (int i = 6; i <= 9; i++) {
                ps.setTimestamp(i, Timestamp.from(at));
            }
            ps.setTimestamp(10, "ACTIVE".equals(status) ? Timestamp.from(at) : null);
            ps.setTimestamp(11, "DISCARDED".equals(status) ? Timestamp.from(at) : null);
            ps.executeUpdate();
        }
        if (extra != null) {
            exec("update companyregistry.snapshot set " + extra + " where id = '" + id + "'");
        }
        return id;
    }

    private UUID request(OperationAction action, UUID snapshot) throws SQLException {
        Instant expected;
        try (Connection owner = owner(); PreparedStatement ps = owner.prepareStatement(
                "select updated_at from companyregistry.snapshot where id = ?")) {
            ps.setObject(1, snapshot);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                expected = rs.getTimestamp(1).toInstant();
            }
        }
        Instant now = Instant.now();
        OperationRequest request = new OperationRequest(UUID.randomUUID(), action, snapshot, expected,
                UUID.randomUUID(), now, now, now.plus(OperationRequest.VALIDITY));
        assertThat(requests.insert(request)).isTrue();
        return request.id();
    }

    private void applyPending() {
        assertThat(refresh.runOnce(Instant.now().plusSeconds(600), RegistryRefreshService.Mode.LIGHT))
                .isEqualTo(RegistryRefreshService.Outcome.PAUSED);
        assertThat(requests.hasPending()).isFalse();
    }

    private String statusOf(UUID snapshot) throws SQLException {
        return query("select status from companyregistry.snapshot where id = '" + snapshot + "'");
    }

    private String query(String sql) throws SQLException {
        try (Connection owner = owner(); Statement st = owner.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private void exec(String sql) throws SQLException {
        try (Connection owner = owner(); Statement st = owner.createStatement()) {
            st.execute(sql);
        }
    }

    private Connection owner() throws SQLException {
        return DriverManager.getConnection(url, "app_owner", ownerPassword());
    }
}
