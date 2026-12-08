package br.com.gestorcobranca.companyregistry;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.in.DiscardedLoad;
import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;
import br.com.gestorcobranca.companyregistry.spi.FixtureCompanies;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pedidos da plataforma aplicados pelo executor do job contra PostgreSQL real ({@code companyregistry.md} §7; ADR 0019,
 * SEG-20261207-11/-13): pedido velho ou de versão vencida é recusado sem mudar nada; voltar descarta o mês (terminal),
 * reativa o anterior inteiro e a consulta passa a responder pelo anterior; o mesmo manifesto não é carregado de novo.
 */
@TestPropertySource(properties = {
        "app.companyregistry.source.provider=fixture",
        "app.companyregistry.limits.first-load-minimum=1"})
class CompanyRegistryOperationIT extends IntegrationTest {

    static final String COMPANY = CompanyRegistryIT.cnpj("TT000011");

    @TestConfiguration
    static class Companies {
        @Bean
        FixtureCompanies operationCompanies() {
            return () -> List.of(new FixtureCompanies.FixtureCompany(COMPANY, 2, 2062, null));
        }
    }

    @Autowired
    RegistryRefreshService refresh;
    @Autowired
    CompanyRegistryLookup lookup;
    @Autowired
    OperationRequests requests;
    @Autowired
    Clock clock;
    @Value("${spring.datasource.url}")
    String url;

    @Test
    void rollbackDiscardsTheMonthOnlyWithAFreshRequestAndTheSameFilesAreNotLoadedAgain() throws SQLException {
        YearMonth month = YearMonth.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        assertThat(refresh.runOnce(Instant.now().plusSeconds(600))).isEqualTo(RegistryRefreshService.Outcome.ACTIVATED);
        UUID current = lookup.currentSnapshot().orElseThrow().loadId();
        // o anterior, inteiro na outra tabela (a carga real escreve sempre na inativa); lá a empresa está baixada
        UUID previous = retiredPrevious(month.minusMonths(1));
        Instant version = updatedAt(current);

        // versão que a pessoa viu já mudou: recusado, nada muda
        UUID stale = request(OperationAction.ROLLBACK, current, version.minusSeconds(1), Instant.now());
        refresh.runOnce(Instant.now().plusSeconds(600));
        assertThat(requests.find(stale)).hasValueSatisfying(r -> {
            assertThat(r.status()).isEqualTo(OperationRequests.Status.REFUSED);
            assertThat(r.result()).isEqualTo(OperationResult.STALE);
        });
        // pedido mais velho que a validade: recusado
        UUID expired = request(OperationAction.ROLLBACK, current, version,
                Instant.now().minus(OperationRequest.VALIDITY).minusSeconds(60));
        refresh.runOnce(Instant.now().plusSeconds(600));
        assertThat(requests.find(expired)).hasValueSatisfying(r ->
                assertThat(r.result()).isEqualTo(OperationResult.EXPIRED));
        assertThat(lookup.currentSnapshot()).hasValueSatisfying(s -> assertThat(s.loadId()).isEqualTo(current));

        UUID valid = request(OperationAction.ROLLBACK, current, version, Instant.now());
        assertThat(requests.hasPending()).isTrue();
        assertThat(refresh.runOnce(Instant.now().plusSeconds(600))).isEqualTo(RegistryRefreshService.Outcome.UP_TO_DATE);
        assertThat(requests.hasPending()).isFalse();
        assertThat(requests.find(valid)).hasValueSatisfying(r -> {
            assertThat(r.status()).isEqualTo(OperationRequests.Status.APPLIED);
            assertThat(r.result()).isEqualTo(OperationResult.ROLLED_BACK);
            assertThat(r.appliedAt()).isNotNull();
        });
        assertThat(lookup.currentSnapshot()).hasValueSatisfying(s -> {
            assertThat(s.loadId()).isEqualTo(previous);
            assertThat(s.referenceMonth()).isEqualTo(month.minusMonths(1));
        });
        assertThat(lookup.discardedLoads()).extracting(DiscardedLoad::loadId).containsExactly(current);
        CompanyRegistration found = lookup.find(List.of(Document.parse(COMPANY))).get(Document.parse(COMPANY));
        assertThat(found.status()).isEqualTo(CompanyRegistration.Status.CLOSED);
        assertThat(found.loadId()).isEqualTo(previous);
        assertThat(statusOf(current)).isEqualTo("DISCARDED");

        // a Receita não republicou o mês (mesmo manifesto): o descartado não volta
        assertThat(refresh.runOnce(Instant.now().plusSeconds(600))).isEqualTo(RegistryRefreshService.Outcome.UP_TO_DATE);
        assertThat(count("select count(*) from companyregistry.snapshot where reference_month = '"
                + month.atDay(1) + "'")).isEqualTo(1);
    }

    private UUID request(OperationAction action, UUID snapshot, Instant expected, Instant at) {
        OperationRequest request = new OperationRequest(UUID.randomUUID(), action, snapshot, expected,
                UUID.randomUUID(), at, at, at.plus(OperationRequest.VALIDITY));
        assertThat(requests.insert(request)).isTrue();
        return request.id();
    }

    /** Mês anterior aposentado, com a empresa na tabela que não está ativa (como dono, fora da carga real). */
    private UUID retiredPrevious(YearMonth previous) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword())) {
            owner.setAutoCommit(false);
            String table;
            try (Statement st = owner.createStatement();
                 ResultSet rs = st.executeQuery("select target_table from companyregistry.snapshot where status = 'ACTIVE'")) {
                rs.next();
                table = rs.getString(1).equals("A") ? "B" : "A";
            }
            String target = table.equals("A") ? "companyregistry.establishment_a" : "companyregistry.establishment_b";
            try (Statement st = owner.createStatement()) {
                st.execute("delete from " + target);
            }
            try (PreparedStatement ps = owner.prepareStatement("insert into " + target
                    + " (cnpj, registration_status, status_date, legal_nature, opened_on, main_cnae)"
                    + " values (?, 8, ?, 2062, ?, 4711302)")) {
                ps.setString(1, COMPANY);
                ps.setObject(2, LocalDate.of(2024, 5, 10));
                ps.setObject(3, LocalDate.of(2010, 3, 1));
                ps.executeUpdate();
            }
            Instant before = Instant.now().minus(Duration.ofDays(30));
            try (PreparedStatement ps = owner.prepareStatement("""
                    insert into companyregistry.snapshot (id, reference_month, target_table, status, loaded_rows,
                        created_at, updated_at, discovered_at, staged_at, activated_at, retired_at)
                    values (?, ?, ?, 'RETIRED', 1, ?, ?, ?, ?, ?, ?)""")) {
                ps.setObject(1, id);
                ps.setObject(2, previous.atDay(1));
                ps.setString(3, table);
                for (int i = 4; i <= 8; i++) {
                    ps.setTimestamp(i, java.sql.Timestamp.from(before));
                }
                ps.setTimestamp(9, java.sql.Timestamp.from(Instant.now().minusSeconds(60)));
                ps.executeUpdate();
            }
            owner.commit();
        }
        return id;
    }

    private Instant updatedAt(UUID snapshot) throws SQLException {
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword());
             PreparedStatement ps = owner.prepareStatement("select updated_at from companyregistry.snapshot where id = ?")) {
            ps.setObject(1, snapshot);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getTimestamp(1).toInstant();
            }
        }
    }

    private String statusOf(UUID snapshot) throws SQLException {
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword());
             PreparedStatement ps = owner.prepareStatement("select status from companyregistry.snapshot where id = ?")) {
            ps.setObject(1, snapshot);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private long count(String sql) throws SQLException {
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword());
             Statement st = owner.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
