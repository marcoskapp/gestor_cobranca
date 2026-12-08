package br.com.gestorcobranca.identity.domain.model.creditor;

import br.com.gestorcobranca.shared.security.Permission;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Perfis fixos do credor: a ficha "Devedor" (ADR 0020) é parte do portal e exige também a visão geral. */
class CreditorRoleTest {

    @Test
    void everyRoleWithTheDebtorSheetAlsoHasThePortalOverview() {
        for (CreditorRole role : CreditorRole.values()) {
            if (role.permissions().contains(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW)) {
                assertThat(role.permissions()).as(role.name()).contains(Permission.CREDITOR_PORTAL_OVERVIEW);
            }
        }
    }

    @Test
    void debtorSheetForManagementFinanceLegalAndComplianceOnly() {
        assertThat(CreditorRole.values()).filteredOn(r -> r.permissions().contains(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW))
                .extracting(Enum::name)
                .containsExactlyInAnyOrder("GESTOR", "FINANCEIRO", "JURIDICO", "COMPLIANCE");
    }
}
