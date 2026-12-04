package br.com.gestorcobranca.sandbox.infrastructure.registry;

import br.com.gestorcobranca.companyregistry.spi.FixtureCompanies;
import br.com.gestorcobranca.sandbox.domain.model.DemoCatalog;
import br.com.gestorcobranca.sandbox.domain.model.DemoPortfolioData;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Situação fictícia na base do CNPJ para os devedores PJ fictícios do sandbox ({@code companyregistry.md} §10): a
 * maioria ativa e, de forma determinística pelo documento, algumas baixadas, inaptas, suspensas, em recuperação
 * judicial, falidas e empresários individuais (MEI). Os documentos são os mesmos gerados pela carga do sandbox.
 */
@Component
@Profile("sandbox")
class SandboxFixtureCompanies implements FixtureCompanies {

    @Override
    public List<FixtureCompany> companies() {
        Set<String> documents = new LinkedHashSet<>();
        for (DemoCatalog.TenantSpec tenant : DemoCatalog.tenants()) {
            DemoPortfolioData data = DemoPortfolioData.generate(tenant, LocalDate.of(2026, 1, 1));
            data.byPortfolio().values().forEach(debts -> debts.stream().map(DemoPortfolioData.Debt::debtor)
                    .filter(DemoPortfolioData.Debtor::company).forEach(d -> documents.add(d.document())));
        }
        List<FixtureCompany> companies = new ArrayList<>();
        for (String document : documents) {
            companies.add(situation(document));
        }
        return companies;
    }

    /** Situação pelo documento (estável entre subidas): 1 em cada 20 em cada situação especial. */
    static FixtureCompany situation(String document) {
        int slot = Math.floorMod(document.hashCode(), 20);
        return switch (slot) {
            case 0 -> new FixtureCompany(document, 8, 2062, null);
            case 1 -> new FixtureCompany(document, 4, 2062, null);
            case 2 -> new FixtureCompany(document, 3, 2062, null);
            case 3 -> new FixtureCompany(document, 2, 2062, "RECUPERACAO JUDICIAL");
            case 4 -> new FixtureCompany(document, 2, 2062, "FALIDO");
            case 5, 6 -> new FixtureCompany(document, 2, 2135, null);
            case 7 -> new FixtureCompany(document, 8, 2135, null);
            default -> new FixtureCompany(document, 2, 2062, null);
        };
    }
}
