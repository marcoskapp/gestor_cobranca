package br.com.gestorcobranca.organization;

import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases.CreditorCommand;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases.CreditorView;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.CreateTenantCommand;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;
import br.com.gestorcobranca.support.TestCnpj;

import static org.assertj.core.api.Assertions.assertThat;

/** Busca da lista de credores ("Nome, documento ou código"): parte do nome filtra, documento pelos dígitos. */
class CreditorSearchIT extends IntegrationTest {

    @Autowired
    TenantExecution tenantExecution;
    @Autowired
    TenantAdministration tenantAdministration;
    @Autowired
    CreditorUseCases creditors;

    UUID tenant;

    @BeforeEach
    void setUp() {
        String slug = "busca-" + UUID.randomUUID().toString().substring(0, 8);
        tenant = tenantExecution.callInTenant(Ids.newId(), "test.setup", () -> tenantAdministration
                .createTenant(new CreateTenantCommand(slug, "Busca Ltda", "Busca", TestCnpj.next())).id());
        tenantExecution.callInTenant(tenant, "test", () -> {
            creditors.create(new CreditorCommand("Banco Horizonte S.A.", "Horizonte", "11.222.333/0001-81", "HZN-01", null));
            creditors.create(new CreditorCommand("Estrela Varejo Ltda", "Estrela", "04.252.011/0001-10", "EST-02", null));
            return null;
        });
    }

    private List<String> search(String q) {
        return tenantExecution.callInTenant(tenant, "test", () -> creditors.search(q, null, PageQuery.of(0, 50)))
                .content().stream().map(CreditorView::legalName).toList();
    }

    @Test
    void partOfTheNameFiltersTheOthersOut() {
        assertThat(search("horiz")).containsExactly("Banco Horizonte S.A.");
        assertThat(search("Varejo")).containsExactly("Estrela Varejo Ltda");
        assertThat(search("nenhum credor")).isEmpty();
    }

    @Test
    void documentAndCodeStillFind() {
        assertThat(search("11.222.333")).containsExactly("Banco Horizonte S.A.");
        assertThat(search("04252011")).containsExactly("Estrela Varejo Ltda");
        assertThat(search("est-02")).containsExactly("Estrela Varejo Ltda");
    }

    @Test
    void codeOrNameWithDigitsDoesNotMatchEveryDocument() {
        assertThat(search("HZN-01")).containsExactly("Banco Horizonte S.A.");
        assertThat(search("hzn-0")).containsExactly("Banco Horizonte S.A.");
        assertThat(search("0001")).hasSize(2);
    }
}
