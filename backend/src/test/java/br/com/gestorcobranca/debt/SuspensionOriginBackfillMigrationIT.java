package br.com.gestorcobranca.debt;

import br.com.gestorcobranca.support.MigrationBackfillSupport;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V0329 sobre um banco com títulos já suspensos em duas assessorias: o preenchimento de {@code suspension_origin} roda
 * sob a RLS forçada como {@code app_owner} (percorre as assessorias com o tenant da transação, decisão 849) — com o
 * motivo codificado da carga vira {@code CREDITOR_IMPORT}, sem ele {@code AGENCY}, e título fora de SUSPENDED fica sem
 * origem. Antes, o update não enxergava nenhuma linha e todos os títulos ficavam sem origem.
 */
class SuspensionOriginBackfillMigrationIT extends MigrationBackfillSupport {

    @Test
    void preencheAOrigemDosTitulosSuspensosEmCadaAssessoria() throws Exception {
        String url = migrateWithout("V0329__");
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            seedTenant(st, tenantA, "A", "11444777000161");
            seedTenant(st, tenantB, "B", "11222333000181");
        }

        migrateAll(url);

        assertThat(origins(url, tenantA)).containsExactly(
                "A-OPEN:-", "A-SUSPENDED-CODED:CREDITOR_IMPORT", "A-SUSPENDED-UNCODED:AGENCY");
        assertThat(origins(url, tenantB)).containsExactly(
                "B-OPEN:-", "B-SUSPENDED-CODED:CREDITOR_IMPORT", "B-SUSPENDED-UNCODED:AGENCY");
    }

    private static List<String> origins(String url, UUID tenant) throws SQLException {
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            tenant(st, tenant);
            List<String> rows = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("""
                    select external_id || ':' || coalesce(suspension_origin, '-')
                      from debt.debt_title order by external_id""")) {
                while (rs.next()) {
                    rows.add(rs.getString(1));
                }
            }
            return rows;
        }
    }

    /** Assessoria com credor, carteira, devedor e três títulos: aberto, suspenso com e sem motivo codificado. */
    private static void seedTenant(Statement st, UUID tenant, String prefix, String cnpj) throws SQLException {
        UUID[] creditor = seedTenantWithCreditor(st, tenant, cnpj);
        UUID debtor = seedDebtor(st, tenant);
        title(st, tenant, creditor, debtor, prefix + "-OPEN", "'OPEN'", "null");
        title(st, tenant, creditor, debtor, prefix + "-SUSPENDED-CODED", "'SUSPENDED'", "'CREDITOR_REPORTED_PAID'");
        title(st, tenant, creditor, debtor, prefix + "-SUSPENDED-UNCODED", "'SUSPENDED'", "null");
    }

    private static void title(Statement st, UUID tenant, UUID[] creditor, UUID debtor, String externalId,
                              String status, String reasonCode) throws SQLException {
        boolean coded = !"null".equals(reasonCode);
        insert(st, "debt", "debt_title", values("id", q(UUID.randomUUID()), "tenant_id", q(tenant),
                "creditor_id", q(creditor[0]), "portfolio_id", q(creditor[1]), "debtor_id", q(debtor),
                "external_id", "'" + externalId + "'", "status", status, "principal_amount", "100",
                "suspension_reason_code", reasonCode,
                "suspension_import_batch_id", coded ? q(UUID.randomUUID()) : "null",
                "suspended_at", coded ? "now()" : "null"));
    }
}
