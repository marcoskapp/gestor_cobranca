package br.com.gestorcobranca.analytics;

import br.com.gestorcobranca.analytics.application.port.in.AnalyticsExportUseCases;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries.ConversionRow;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries.PortfolioRow;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries.RecoveryRow;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsRefreshUseCases;
import br.com.gestorcobranca.analytics.domain.model.ReportFilter;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Corte PF/PJ dos painéis de carteira, recuperação e conversão (F2.3b-2; indicadores.md §2–§4) contra PostgreSQL
 * real: o tipo de pessoa chega aos snapshots no refresh, o filtro recorta cada número, o agrupamento mostra a faixa
 * "Não informado", a taxa de recuperação e a produtividade não se aplicam ao recorte e a exportação registra o corte.
 */
class PersonTypeCutIT extends AnalyticsTestSupport {

    @Autowired
    AnalyticsQueries queries;
    @Autowired
    AnalyticsExportUseCases exports;
    @Autowired
    AnalyticsRefreshUseCases refresh;

    private final Instant now = Instant.now();

    /**
     * Pessoa física: título de 1.000, caso, 1 contato efetivo e acordo de 1.000 com 200 recebidos. Empresa: título de
     * 500, caso, 2 contatos efetivos e acordo de 600 com 100 recebidos. Caso antigo sem tipo de pessoa e recebimento
     * avulso de 50 sem devedor: "Não informado".
     */
    private void seed() {
        provisionTenant("ptc");
        run(() -> {
            Facts f = new Facts();
            UUID creditor = f.creditor("Credor PF PJ", "ptc");
            UUID portfolio = f.portfolio(creditor, "PP");
            UUID person = f.debtor();
            UUID company = company();
            UUID unknown = f.debtor();
            f.title(creditor, portfolio, person, today().minusDays(60), "OPEN", "1000.00");
            f.title(creditor, portfolio, company, today().minusDays(60), "OPEN", "500.00");
            UUID personCase = f.collectionCase(person, creditor, portfolio, "OPEN", true, "1000.00", "1000.00", "QUEUE",
                    null, null, today().minusDays(60));
            UUID companyCase = f.collectionCase(company, creditor, portfolio, "OPEN", true, "500.00", "500.00", "QUEUE",
                    null, null, today().minusDays(60));
            f.collectionCase(unknown, creditor, portfolio, "OPEN", true, "0.00", "0.00", "QUEUE", null, null,
                    today().minusDays(60));
            jdbc.update("update collection.collection_case set debtor_person_type = 'INDIVIDUAL' where id = ?", personCase);
            jdbc.update("update collection.collection_case set debtor_person_type = 'COMPANY' where id = ?", companyCase);

            f.interaction(personCase, person, creditor, portfolio, "PHONE", true, operatorX, "USER", days(8));
            f.interaction(companyCase, company, creditor, portfolio, "PHONE", true, operatorX, "USER", days(8));
            f.interaction(companyCase, company, creditor, portfolio, "WHATSAPP", true, operatorX, "USER", days(7));
            UUID personAgreement = f.agreement(creditor, person, portfolio, personCase, "HUMAN", "USER", operatorX,
                    "PHONE", days(6), "1000.00", 5, "IN_PAYMENT", null, null);
            UUID companyAgreement = f.agreement(creditor, company, portfolio, companyCase, "HUMAN", "USER", operatorX,
                    "PHONE", days(6), "600.00", 3, "IN_PAYMENT", null, null);
            f.receipt(creditor, portfolio, personAgreement, "200.00", today().minusDays(5), 30);
            f.receipt(creditor, portfolio, companyAgreement, "100.00", today().minusDays(5), 30);
            f.receipt(creditor, portfolio, null, "50.00", today().minusDays(5), 30);
        });
        as(manager, DefaultRoles.GESTOR, () -> refresh.refreshNow());
    }

    private ReportFilter last30(Set<String> personTypes) {
        return new ReportFilter(today().minusDays(30), today(), null, null, null, null, null, personTypes);
    }

    @Test
    void cutsPortfolioRecoveryAndConversionByPersonType() {
        seed();
        // carteira
        var portfolio = as(manager, DefaultRoles.GESTOR, () -> queries.portfolio(last30(null)));
        assertThat(portfolio.byPersonType()).extracting(PortfolioRow::key, PortfolioRow::label,
                        r -> r.portfolioAmount().toPlainString(), PortfolioRow::openCases)
                .containsExactly(tuple("INDIVIDUAL", "Pessoa física (CPF)", "1000.00", 1L),
                        tuple("COMPANY", "Pessoa jurídica (CNPJ, inclui MEI)", "500.00", 1L),
                        tuple("-", "Não informado", "0", 1L));
        var companies = as(manager, DefaultRoles.GESTOR, () -> queries.portfolio(last30(Set.of("COMPANY"))));
        assertThat(companies.totals().portfolioAmount()).isEqualByComparingTo("500.00");
        assertThat(companies.totals().openCases()).isEqualTo(1);
        assertThat(companies.meta().personTypes()).containsExactly("COMPANY");
        assertThat(companies.meta().notApplicableFilters()).doesNotContain("personTypes");
        // o corte só restringe: escopo de outro credor não soma nada do credor da carteira
        var otherScope = asScoped(manager, DefaultRoles.GESTOR, Set.of(UUID.randomUUID()),
                () -> queries.portfolio(last30(Set.of("COMPANY"))));
        assertThat(otherScope.totals().portfolioAmount()).isEqualByComparingTo("0");
        assertThat(otherScope.totals().openCases()).isZero();

        // recuperação: o recebimento avulso fica em "Não informado"; a taxa não se aplica ao recorte
        var recovery = as(manager, DefaultRoles.GESTOR, () -> queries.recovery(last30(null), "PERSON_TYPE"));
        assertThat(recovery.rows()).extracting(RecoveryRow::key, RecoveryRow::label, r -> r.recoveredNet().toPlainString())
                .containsExactlyInAnyOrder(tuple("INDIVIDUAL", "Pessoa física (CPF)", "200.00"),
                        tuple("COMPANY", "Pessoa jurídica (CNPJ, inclui MEI)", "100.00"),
                        tuple("-", "Não informado", "50.00"));
        assertThat(recovery.rows()).allSatisfy(r -> assertThat(r.recoveryRate().unavailableReason())
                .isEqualTo("not_segmentable"));
        var recoveryPj = as(manager, DefaultRoles.GESTOR, () -> queries.recovery(last30(Set.of("COMPANY")), null));
        assertThat(recoveryPj.totals().recoveredNet()).isEqualByComparingTo("100.00");
        assertThat(recoveryPj.totals().recoveryRate().unavailableReason()).isEqualTo("not_segmentable");
        assertThat(recoveryPj.cost().commissionPerReal().unavailableReason()).isIn("not_segmentable", "no_full_month");

        // conversão: funil, safra e quebra recortados; sem tipo de pessoa, os dois
        var conversionPj = as(manager, DefaultRoles.GESTOR, () -> queries.conversion(last30(Set.of("COMPANY")), null));
        assertThat(conversionPj.funnel().effectiveContacts()).isEqualTo(2);
        assertThat(conversionPj.funnel().proposals()).isEqualTo(1);
        assertThat(conversionPj.quality().agreements()).isEqualTo(1);
        assertThat(conversionPj.quality().agreedAmount()).isEqualByComparingTo("600.00");
        assertThat(conversionPj.quality().paidAmount()).isEqualByComparingTo("100.00");
        var conversionBy = as(manager, DefaultRoles.GESTOR, () -> queries.conversion(last30(null), "PERSON_TYPE"));
        assertThat(conversionBy.rows()).extracting(ConversionRow::key, ConversionRow::effectiveContacts,
                        ConversionRow::proposals, ConversionRow::agreements)
                .containsExactlyInAnyOrder(tuple("INDIVIDUAL", 1L, 1L, 1L), tuple("COMPANY", 2L, 1L, 1L));
        var both = as(manager, DefaultRoles.GESTOR, () -> queries.conversion(last30(Set.of("COMPANY", "INDIVIDUAL")),
                null));
        assertThat(both.quality().agreedAmount()).isEqualByComparingTo(new BigDecimal("1600.00"));
    }

    @Test
    void otherReportsMarkTheCutAsNotApplicableAndTheExportRecordsIt() throws java.io.IOException {
        seed();
        var productivity = as(manager, DefaultRoles.GESTOR, () -> queries.productivity(last30(Set.of("COMPANY")),
                "OPERATOR"));
        assertThat(productivity.meta().notApplicableFilters()).contains("personTypes");
        assertThat(productivity.meta().personTypes()).isEmpty();
        // o recorte não muda a produtividade (o acordo da empresa e o da pessoa física contam), nem o tempo logado
        assertThat(productivity.total().agreements()).isEqualTo(2);
        assertThat(productivity.meta().notApplicableFilters()).noneMatch(f -> f.startsWith("loggedTime"));
        var uncut = as(manager, DefaultRoles.GESTOR, () -> queries.productivity(last30(null), "OPERATOR"));
        assertThat(productivity.total().loggedHours()).isEqualTo(uncut.total().loggedHours());
        var reliability = as(manager, DefaultRoles.GESTOR, () -> queries.reliability(last30(Set.of("INDIVIDUAL"))));
        assertThat(reliability.meta().notApplicableFilters()).contains("personTypes");

        String csv = as(manager, DefaultRoles.GESTOR, () -> {
            try {
                return new String(exports.export("recovery", last30(Set.of("COMPANY")), "PERSON_TYPE", "CSV").content()
                        .readAllBytes(), StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(csv).contains("tipo_pessoa").contains("Pessoa jurídica (CNPJ, inclui MEI)");
        assertThat(count("""
                select count(*) from shared.access_log
                 where event_type = 'DATA_EXPORTED' and details ->> 'report' = 'recovery'
                   and details ->> 'personTypes' = 'COMPANY'
                """)).isEqualTo(1);

        assertThatThrownBy(() -> last30(Set.of("MEI"))).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void theDebtorJoinIsDroppedWhenTheQueryDoesNotUseThePersonType() {
        provisionTenant("ptj");
        // premissa de desempenho do contrato (R__analytics_contract.sql): left join pela chave, descartado sem a coluna
        for (String view : new String[]{"src_title", "src_interaction", "src_proposal", "src_agreement", "src_receipt"}) {
            String plan = system(() -> jdbc.queryForObject("explain (format json) select count(*) from analytics." + view,
                    String.class));
            assertThat(plan).as(view).doesNotContain("\"debtor\"");
            String used = system(() -> jdbc.queryForObject("explain (format json) select count(*) from analytics." + view
                    + " where debtor_person_type = 'COMPANY'", String.class));
            assertThat(used).as(view).contains("\"debtor\"");
        }
    }

    // ------------------------------------------------------------------ apoio

    private Instant days(int ago) {
        return now.minus(Duration.ofDays(ago));
    }

    private UUID company() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into debt.debtor (id, tenant_id, version, created_at, updated_at, person_type, name,
                    document_encrypted, document_hash, status)
                values (?, ?, 0, ?, ?, 'COMPANY', 'Empresa teste', 'cifrado', ?, 'ACTIVE')""",
                id, tenant, ts(now), ts(now), id.toString().replace("-", ""));
        return id;
    }
}
