package br.com.gestorcobranca.payment;

import br.com.gestorcobranca.support.MigrationBackfillSupport;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V0816 sobre um banco com informes do portal já gravados em duas assessorias (decisão 1920; AQ-N1/SEG-20261207-62): o
 * preenchimento de {@code payment.creditor_report_title} roda sob a RLS forçada como {@code app_owner}, assessoria por
 * assessoria, e liga cada informe do portal aos títulos do <b>mesmo credor</b> cujos números ele cita — o mesmo número
 * em outro credor da mesma assessoria não liga, título cujo número foi trocado na anonimização do titular
 * ({@code anon:}) não liga, e pagamento que não veio do portal é ignorado. O bloco da migration reexecutado recria as
 * mesmas ligações; a aplicação ({@code app_runtime}) não altera nem apaga ligações (42501).
 */
class CreditorReportTitleBackfillMigrationIT extends MigrationBackfillSupport {

    private static final String MIGRATION = "payment/V0816__payment_creditor_report_title.sql";

    @Test
    void ligaOsInformesDoPortalAosTitulosDoMesmoCredorEmCadaAssessoria() throws Exception {
        String url = migrateWithout("V0816__");
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        Seed a;
        Seed b;
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            a = seedTenant(st, tenantA, "11444777000161");
            b = seedTenant(st, tenantB, "11222333000181");
        }

        migrateAll(url);

        List<String> expectedA = List.of(a.portalReport + ":" + a.t1, a.portalReport + ":" + a.t2);
        List<String> expectedB = List.of(b.portalReport + ":" + b.t1, b.portalReport + ":" + b.t2);
        assertThat(links(url, tenantA)).containsExactlyInAnyOrderElementsOf(expectedA)
                .doesNotContain(a.portalReport + ":" + a.otherCreditorT1, a.anonymizedReport + ":" + a.anonymizedTitle)
                .noneMatch(l -> l.startsWith(a.otherChannelReport.toString()));
        assertThat(links(url, tenantB)).containsExactlyInAnyOrderElementsOf(expectedB);

        // o bloco da própria migration, reexecutado como app_owner depois de apagar as ligações, recria as mesmas
        String sql = migrationSql(MIGRATION);
        String block = sql.substring(sql.indexOf("do $$"), sql.lastIndexOf("$$;") + 3);
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            for (UUID tenant : List.of(tenantA, tenantB)) {
                tenant(st, tenant);
                st.executeUpdate("delete from payment.creditor_report_title");
            }
            st.execute("select set_config('app.tenant_id', '', false)");
            st.execute(block);
        }
        assertThat(links(url, tenantA)).containsExactlyInAnyOrderElementsOf(expectedA);
        assertThat(links(url, tenantB)).containsExactlyInAnyOrderElementsOf(expectedB);

        // a aplicação só inclui: alterar ou apagar a ligação é recusado pelo banco
        try (Connection c = DriverManager.getConnection(url, "app_runtime_login", runtimePassword());
             Statement st = c.createStatement()) {
            tenant(st, tenantA);
            assertThatThrownBy(() -> st.executeUpdate("update payment.creditor_report_title set version = 1"))
                    .isInstanceOf(SQLException.class).hasFieldOrPropertyWithValue("SQLState", "42501");
            assertThatThrownBy(() -> st.executeUpdate("delete from payment.creditor_report_title"))
                    .isInstanceOf(SQLException.class).hasFieldOrPropertyWithValue("SQLState", "42501");
        }
        assertThat(links(url, tenantA)).hasSize(2);
    }

    /** Ligações {@code informe:título} visíveis na assessoria. */
    private static List<String> links(String url, UUID tenant) throws SQLException {
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            tenant(st, tenant);
            List<String> rows = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("""
                    select payment_id || ':' || title_id from payment.creditor_report_title
                     where tenant_id = shared.current_tenant_id()""")) {
                while (rs.next()) {
                    rows.add(rs.getString(1));
                }
            }
            return rows;
        }
    }

    private record Seed(UUID t1, UUID t2, UUID otherCreditorT1, UUID anonymizedTitle, UUID portalReport,
                        UUID anonymizedReport, UUID otherChannelReport) {
    }

    /**
     * Assessoria com dois credores: o primeiro com T-1, T-2 e T-3 e um título de titular anonimizado (número com CPF
     * trocado por {@code anon:}); o segundo com o mesmo número T-1. Informes: do portal citando "T-1,T-2", do portal
     * citando o número do titular anonimizado e um pagamento fora do portal citando T-3.
     */
    private static Seed seedTenant(Statement st, UUID tenant, String cnpj) throws SQLException {
        UUID[] first = seedTenantWithCreditor(st, tenant, cnpj);
        UUID[] second = seedCreditor(st, tenant);
        UUID debtor = seedDebtor(st, tenant);
        UUID t1 = title(st, tenant, first, debtor, "T-1");
        UUID t2 = title(st, tenant, first, debtor, "T-2");
        title(st, tenant, first, debtor, "T-3");
        UUID otherT1 = title(st, tenant, second, debtor, "T-1");
        // titular anonimizado depois do informe: o número com CPF (fictício) vira anon:<hmac>
        UUID anonDebtor = seedDebtor(st, tenant);
        UUID anonTitle = title(st, tenant, first, anonDebtor, "52998224725-1");
        st.executeUpdate("update debt.debtor set status = 'ANONYMIZED', document_encrypted = null, document_hash = null, "
                + "anonymized_at = now() where id = " + q(anonDebtor));
        st.executeUpdate("update debt.debt_title set external_id = 'anon:" + "ab".repeat(32) + "', "
                + "external_id_display = '***.982.247-**-1' where id = " + q(anonTitle));
        UUID portal = payment(st, tenant, first[0], debtor, "'CREDITOR_PORTAL'", "T-1,T-2");
        UUID anonymized = payment(st, tenant, first[0], anonDebtor, "'CREDITOR_PORTAL'", "52998224725-1");
        UUID otherChannel = payment(st, tenant, first[0], debtor, "null", "T-3");
        return new Seed(t1, t2, otherT1, anonTitle, portal, anonymized, otherChannel);
    }

    private static UUID title(Statement st, UUID tenant, UUID[] creditor, UUID debtor, String externalId)
            throws SQLException {
        UUID id = UUID.randomUUID();
        insert(st, "debt", "debt_title", values("id", q(id), "tenant_id", q(tenant), "creditor_id", q(creditor[0]),
                "portfolio_id", q(creditor[1]), "debtor_id", q(debtor), "external_id", "'" + externalId + "'",
                "status", "'OPEN'", "principal_amount", "100"));
        return id;
    }

    /** Informe recebido pelo credor ({@code CREDITOR_DIRECT}), em análise; {@code channel} nulo = fora do portal. */
    private static UUID payment(Statement st, UUID tenant, UUID creditor, UUID debtor, String channel, String numbers)
            throws SQLException {
        UUID id = UUID.randomUUID();
        boolean portal = !"null".equals(channel);
        insert(st, "payment", "payment", values("id", q(id), "tenant_id", q(tenant), "source", "'EXTERNAL'",
                "method", "'PIX'", "status", "'INFORMED'", "creditor_id", q(creditor), "debtor_id", q(debtor),
                "amount", "10", "allocated_amount", "0", "paid_at", "now()", "informed_at", "now()",
                "informed_by", q(UUID.randomUUID()), "external_origin", "'CREDITOR_DIRECT'",
                "review_required", "true", "review_mode", "'DUAL_CONTROL'",
                "review_reason", portal ? "'CREDITOR_PORTAL'" : "null",
                "evidence_sha256", "'" + "0".repeat(64) + "'", "informed_channel", channel,
                "creditor_title_numbers", "'" + numbers + "'",
                "evidence_scan_verdict", portal ? "'CLEAN'" : "null",
                "evidence_scanned_at", portal ? "now()" : "null"));
        return id;
    }
}
