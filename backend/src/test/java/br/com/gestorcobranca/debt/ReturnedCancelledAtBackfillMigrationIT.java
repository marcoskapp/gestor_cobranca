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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V0334 (decisão 2021, SEG-20261208-23) sobre um banco com títulos já devolvidos e cancelados em duas assessorias,
 * gravados pela versão anterior (sem {@code returned_at}/{@code cancelled_at}): o instante vem da auditoria da
 * transição ({@code debt_title.returned}/{@code debt_title.cancelled}), não do {@code updated_at} — título regravado
 * dez dias depois da devolução continua com o dia da devolução; sem o registro, vale o {@code updated_at}. Os checks de
 * implicação ficam validados, e o banco continua aceitando título devolvido sem a data (instância antiga durante a
 * troca), mas nunca a data fora do status final.
 */
class ReturnedCancelledAtBackfillMigrationIT extends MigrationBackfillSupport {

    @Test
    void preencheOInstantePelaAuditoriaEmCadaAssessoria() throws Exception {
        String url = migrateWithout("V0334__");
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            seedTenant(st, tenantA, "A", "11444777000161");
            seedTenant(st, tenantB, "B", "11222333000181");
        }

        migrateAll(url);

        for (UUID tenant : List.of(tenantA, tenantB)) {
            String p = tenant.equals(tenantA) ? "A" : "B";
            assertThat(days(url, tenant)).containsExactly(
                    p + "-CANCELLED-AUDITED:-:20",
                    p + "-OPEN:-:-",
                    p + "-RETURNED-AUDITED:10:-",
                    p + "-RETURNED-UNAUDITED:0:-");
        }
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("""
                    select bool_and(convalidated) from pg_constraint
                     where conname in ('ck_debt_title_returned_at', 'ck_debt_title_cancelled_at')""")) {
                rs.next();
                assertThat(rs.getBoolean(1)).isTrue();
            }
            tenant(st, tenantA);
            UUID[] creditor = creditorOf(st);
            UUID debtor = seedDebtor(st, tenantA);
            // instância antiga durante a troca: devolve sem preencher a data — aceito (a leitura usa updated_at)
            title(st, tenantA, creditor, debtor, "A-OLD-INSTANCE", "'RETURNED'", "now()");
            // a data só existe no status final
            assertThatThrownBy(() -> insert(st, "debt", "debt_title", values("id", q(UUID.randomUUID()),
                    "tenant_id", q(tenantA), "creditor_id", q(creditor[0]), "portfolio_id", q(creditor[1]),
                    "debtor_id", q(debtor), "external_id", "'A-BAD'", "status", "'OPEN'", "principal_amount", "100",
                    "returned_at", "now()")))
                    .isInstanceOf(SQLException.class).hasMessageContaining("ck_debt_title_returned_at");
        }
    }

    /** {@code externalId:dias atrás da devolução:dias atrás do cancelamento} (arredondado), por título. */
    private static List<String> days(String url, UUID tenant) throws SQLException {
        try (Connection c = owner(url); Statement st = c.createStatement()) {
            tenant(st, tenant);
            List<String> rows = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("""
                    select external_id || ':'
                           || coalesce(round(extract(epoch from now() - returned_at) / 86400)::text, '-') || ':'
                           || coalesce(round(extract(epoch from now() - cancelled_at) / 86400)::text, '-')
                      from debt.debt_title order by external_id""")) {
                while (rs.next()) {
                    rows.add(rs.getString(1));
                }
            }
            return rows;
        }
    }

    private static UUID[] creditorOf(Statement st) throws SQLException {
        try (ResultSet rs = st.executeQuery("select creditor_id, portfolio_id from debt.debt_title limit 1")) {
            rs.next();
            return new UUID[]{rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)};
        }
    }

    /**
     * Assessoria com títulos: aberto; devolvido há 10 dias e regravado hoje (auditoria em D-10, {@code updated_at} em
     * D); devolvido sem registro na trilha ({@code updated_at} hoje); cancelado há 20 dias e regravado hoje.
     */
    private static void seedTenant(Statement st, UUID tenant, String prefix, String cnpj) throws SQLException {
        UUID[] creditor = seedTenantWithCreditor(st, tenant, cnpj);
        UUID debtor = seedDebtor(st, tenant);
        title(st, tenant, creditor, debtor, prefix + "-OPEN", "'OPEN'", "now()");
        UUID returned = title(st, tenant, creditor, debtor, prefix + "-RETURNED-AUDITED", "'RETURNED'", "now()");
        audit(st, tenant, returned, "debt_title.returned", 10);
        // registro de outra ação no mesmo título não conta
        audit(st, tenant, returned, "debt_title.updated", 30);
        title(st, tenant, creditor, debtor, prefix + "-RETURNED-UNAUDITED", "'RETURNED'", "now()");
        UUID cancelled = title(st, tenant, creditor, debtor, prefix + "-CANCELLED-AUDITED", "'CANCELLED'", "now()");
        audit(st, tenant, cancelled, "debt_title.cancelled", 20);
    }

    private static UUID title(Statement st, UUID tenant, UUID[] creditor, UUID debtor, String externalId,
                              String status, String updatedAt) throws SQLException {
        UUID id = UUID.randomUUID();
        insert(st, "debt", "debt_title", values("id", q(id), "tenant_id", q(tenant),
                "creditor_id", q(creditor[0]), "portfolio_id", q(creditor[1]), "debtor_id", q(debtor),
                "external_id", "'" + externalId + "'", "status", status, "principal_amount", "100",
                "updated_at", updatedAt));
        return id;
    }

    private static void audit(Statement st, UUID tenant, UUID titleId, String action, int daysAgo)
            throws SQLException {
        // seq é identidade e o hash é calculado pelo gatilho: inserção explícita, só com as colunas do registro
        st.execute("""
                insert into shared.audit_event (id, tenant_id, occurred_at, actor_type, actor_id, action, entity_type,
                                                entity_id)
                values ('%s', '%s', now() - interval '%d days', 'USER', '%s', '%s', 'debt_title', '%s')"""
                .formatted(UUID.randomUUID(), tenant, daysAgo, UUID.randomUUID(), action, titleId));
    }
}
