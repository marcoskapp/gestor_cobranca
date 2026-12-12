package br.com.gestorcobranca.analytics;

import br.com.gestorcobranca.analytics.application.port.in.AnalyticsExportUseCases;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsExportUseCases.ExportFile;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries.CompanyAlertReport;
import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries.CountRow;
import br.com.gestorcobranca.analytics.domain.model.ReportFilter;
import br.com.gestorcobranca.debt.application.port.out.CompanyRegistryAlertQueries;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.domain.Ids;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Indicadores dos alertas da Receita (qualificação do devedor PJ, F2.3b; indicadores.md §11) contra PostgreSQL real,
 * com os critérios de aceite do SEG-20261207-17: escopo por credor no SQL (título em qualquer situação ou coobrigação
 * vigente, alertas distintos, "em aberto" igual ao total da lista de alertas), 403 sem a consulta da qualificação (tela
 * e exportação), contrato das views sem dado do devedor e nenhuma view lendo a base do CNPJ ou as verificações.
 */
class CompanyQualificationIndicatorsIT extends AnalyticsTestSupport {

    @Autowired
    AnalyticsQueries queries;
    @Autowired
    AnalyticsExportUseCases exports;
    @Autowired
    CompanyRegistryAlertQueries alertList;

    private UUID creditorA;
    private UUID creditorB;
    private UUID portfolioB;
    private final Instant now = Instant.now();

    private ReportFilter last60(Set<UUID> creditors) {
        LocalDate today = today();
        return new ReportFilter(today.minusDays(60), today, creditors, null, null, null, null);
    }

    /**
     * D1 (título em A): alerta de situação aberto há 10 dias, outro tratado (sem título em cobrança) e outro do mês
     * descartado. D2 (títulos em A e B): insolvência aberta há 2 dias e conferência de filial aberta. D3 (título baixado
     * em B, coobrigado vigente em A): dispensado. D4 (só título liquidado): aberto que não pede revisão.
     * Devoluções (decisão 1997): três de D1 em A cobertas por alerta de baixada/inapta (uma gravada antes da V0333, só
     * com updated_at); fora da conta as de D3 (alerta dispensado antes), D2 (só filial), D4 (alerta aberto depois) e
     * da pessoa natural.
     */
    private void seed() {
        provisionTenant("cqi");
        run(() -> {
            Facts f = new Facts();
            creditorA = f.creditor("Credor A", "cqi");
            creditorB = f.creditor("Credor B", "cqi");
            UUID pa = f.portfolio(creditorA, "PA");
            UUID pb = f.portfolio(creditorB, "PB");
            portfolioB = pb;
            UUID d1 = company();
            UUID d2 = company();
            UUID d3 = company();
            UUID d4 = company();
            UUID person = f.debtor();
            f.title(creditorA, pa, d1, today().minusDays(90), "OPEN", "100.00");
            f.title(creditorA, pa, d2, today().minusDays(90), "OPEN", "100.00");
            f.title(creditorB, pb, d2, today().minusDays(90), "OPEN", "100.00");
            f.title(creditorB, pb, d3, today().minusDays(90), "SETTLED", "0.00");
            f.title(creditorB, pb, d4, today().minusDays(90), "SETTLED", "0.00");
            coDebtor(creditorB, pb, d4, creditorA, d3);
            returnedTitle(creditorA, pa, d1, days(40), days(12), days(12)); // inapta (30→10): 18 dias
            returnedTitle(creditorA, pa, d1, days(9), days(8), days(8));    // baixada (10→): entrou depois, 1 dia
            returnedTitle(creditorA, pa, d1, days(50), null, days(11));     // antes da V0333: updated_at, 19 dias
            returnedTitle(creditorB, pb, d3, days(40), days(3), days(3));   // alerta dispensado em days(5): fora
            returnedTitle(creditorB, pb, d2, days(40), days(1), days(1));   // só filial (e insolvência): fora
            returnedTitle(creditorB, pb, d4, days(40), days(6), days(6));   // alerta aberto em days(4): fora
            returnedTitle(creditorA, pa, person, days(40), days(2), days(2)); // pessoa natural: fora

            alert(d1, "REGISTRATION", "CLOSED", false, days(10), null, null);
            alert(d1, "REGISTRATION", "UNFIT", false, days(30), days(10), "NO_ACTIVE_TITLES");
            alert(d1, "REGISTRATION", "SUSPENDED", false, days(15), days(14), "MONTH_DISCARDED");
            alert(d2, "INSOLVENCY", "JUDICIAL_RECOVERY", false, days(2), null, null);
            alert(d2, "REGISTRATION", "CLOSED", true, days(3), null, null);
            alert(d3, "REGISTRATION", "UNFIT", false, days(20), days(5), "DISMISSED");
            alert(d4, "REGISTRATION", "CLOSED", false, days(4), null, null);

            UUID c1 = f.collectionCase(d1, creditorA, pa, "OPEN", true, "100.00", "100.00", "QUEUE", null, null,
                    today().minusDays(90));
            UUID c2 = f.collectionCase(d2, creditorA, pa, "OPEN", true, "100.00", "100.00", "QUEUE", null, null,
                    today().minusDays(90));
            UUID cp = f.collectionCase(person, creditorA, pa, "OPEN", true, "100.00", "100.00", "QUEUE", null, null,
                    today().minusDays(90));
            f.title(creditorA, pa, person, today().minusDays(90), "OPEN", "100.00");
            f.interaction(c1, d1, creditorA, pa, "PHONE", false, operatorX, "USER", days(5));   // com alerta
            f.interaction(c1, d1, creditorA, pa, "PHONE", false, operatorX, "USER", days(40));  // antes dos alertas
            f.interaction(c2, d2, creditorA, pa, "WHATSAPP", true, operatorX, "USER", days(1)); // com alerta
            f.interaction(cp, person, creditorA, pa, "PHONE", false, operatorX, "USER", days(1)); // pessoa natural
            f.interaction(cp, person, creditorA, pa, "PHONE", true, operatorX, "USER", days(2));  // PF efetivo: fora
            f.interaction(c2, d2, creditorA, pa, "WHATSAPP", true, operatorX, "USER", days(1), "INBOUND"); // recebido: fora
        });
    }

    @Test
    void countsDistinctAlertsWithTheListScopeAndTheTreatmentRules() {
        seed();
        CompanyAlertReport all = as(manager, DefaultRoles.GESTOR, () -> queries.companyAlerts(last60(null)));
        var t = all.totals();
        assertThat(t.openNow()).isEqualTo(2);
        assertThat(t.openBranchOnly()).isEqualTo(1);
        // mês descartado não conta como aberto; filial à parte
        assertThat(t.openedInPeriod()).isEqualTo(5);
        assertThat(t.openedBranchOnly()).isEqualTo(1);
        assertThat(t.treated()).isEqualTo(2);
        assertThat(t.dismissed()).isEqualTo(1);
        assertThat(t.dismissRate().value()).isEqualByComparingTo("0.5000");
        assertThat(t.averageDaysToTreat()).isEqualByComparingTo("17.50");
        assertThat(t.medianDaysToTreat()).isEqualByComparingTo("17.50");
        assertThat(t.closedOtherwise()).isEqualTo(1);
        assertThat(all.openByAge()).extracting(CountRow::key, CountRow::count)
                .containsExactly(tuple("UP_TO_7", 1L),
                        tuple("D8_30", 1L), tuple("OVER_30", 0L));
        assertThat(all.closedByReason()).extracting(CountRow::key)
                .containsExactly("DISMISSED", "NO_ACTIVE_TITLES", "MONTH_DISCARDED");
        assertThat(all.openBySituation()).extracting(r -> r.kind() + ":" + r.situation() + "=" + r.open() + "/"
                + r.openBranchOnly()).containsExactly("REGISTRATION:CLOSED=1/1", "INSOLVENCY:JUDICIAL_RECOVERY=1/0");
        // tentativas: só PJ no denominador; com alerta aberto no momento da tentativa
        assertThat(all.attempts().attempts()).isEqualTo(3);
        assertThat(all.attempts().withOpenAlert()).isEqualTo(2);
        // contato efetivo com e sem alerta: 1 de 2 com alerta (D2), 0 de 1 sem alerta (D1 antes dos alertas)
        assertThat(all.attempts().effectiveWithAlert()).isEqualTo(1);
        assertThat(all.attempts().effectiveRateWithAlert().value()).isEqualByComparingTo("0.5000");
        assertThat(all.attempts().effectiveWithoutAlert()).isZero();
        assertThat(all.attempts().effectiveRateWithoutAlert().value()).isEqualByComparingTo("0.0000");
        assertThat(all.attempts().effectiveRateWithoutAlert().denominator()).isEqualByComparingTo("1");
        assertThat(all.meta().peopleRestricted()).isFalse();
        // saída da cobrança: só o alerta de inapta de D1, fechado por falta de título 20 dias depois de aberto
        assertThat(all.exit().companies()).isEqualTo(1);
        assertThat(all.exit().averageDays()).isEqualByComparingTo("20.00");
        assertThat(all.exit().medianDays()).isEqualByComparingTo("20.00");
        // devolução: 18, 1 e 19 dias (início no mais recente entre alerta e entrada do título)
        assertThat(all.returned().titles()).isEqualTo(3);
        assertThat(all.returned().averageDays()).isEqualByComparingTo("12.67");
        assertThat(all.returned().medianDays()).isEqualByComparingTo("18.00");

        // "em aberto agora" (com a conferência de filial) bate com o total da lista de alertas em cada escopo (os
        // alertas de D2 contam uma vez só)
        for (Set<UUID> scope : List.of(Set.of(creditorA), Set.of(creditorB), Set.of(creditorA, creditorB))) {
            var totals = asScoped(manager, DefaultRoles.GESTOR, scope,
                    () -> queries.companyAlerts(last60(null))).totals();
            long fromPanel = totals.openNow() + totals.openBranchOnly();
            long fromList = system(() -> alertList.open(scope, 0, 100).total());
            assertThat(fromPanel).as(scope.toString()).isEqualTo(fromList);
        }
        assertThat(system(() -> alertList.open(null, 0, 100).total())).isEqualTo(t.openNow() + t.openBranchOnly());

        // credor A: coobrigação vigente de D3 e o título de D1 (tratados); credor B: o título baixado de D3
        var onlyA = asScoped(manager, DefaultRoles.GESTOR, Set.of(creditorA), () -> queries.companyAlerts(last60(null)));
        assertThat(onlyA.totals().treated()).isEqualTo(2);
        var onlyB = asScoped(manager, DefaultRoles.GESTOR, Set.of(creditorB), () -> queries.companyAlerts(last60(null)));
        assertThat(onlyB.totals().treated()).isEqualTo(1);
        assertThat(onlyB.totals().openNow()).isEqualTo(1);
        assertThat(onlyB.attempts().attempts()).isZero();
        assertThat(onlyB.attempts().effectiveWithAlert() + onlyB.attempts().effectiveWithoutAlert()).isZero();
        assertThat(onlyB.attempts().effectiveRateWithAlert().unavailableReason()).isEqualTo("no_denominator");
        assertThat(onlyB.exit().companies()).isZero();
        // as devoluções de B (D2, D3, D4) não contam; as de A ficam no escopo de A
        assertThat(onlyB.returned().titles()).isZero();
        assertThat(onlyB.returned().averageDays()).isNull();
        assertThat(onlyA.returned().titles()).isEqualTo(3);
        // pedido fora do escopo: nada
        var outside = asScoped(manager, DefaultRoles.GESTOR, Set.of(creditorB),
                () -> queries.companyAlerts(last60(Set.of(creditorA))));
        assertThat(outside.totals().openedInPeriod()).isZero();
        assertThat(outside.totals().openNow()).isZero();
        // carteira de outro credor pedida com escopo parcial: nada
        var otherPortfolio = asScoped(manager, DefaultRoles.GESTOR, Set.of(creditorA), () -> queries.companyAlerts(
                new ReportFilter(today().minusDays(60), today(), null, Set.of(portfolioB), null, null, null)));
        assertThat(otherPortfolio.totals().openNow() + otherPortfolio.totals().treated()
                + otherPortfolio.totals().openedInPeriod() + otherPortfolio.attempts().attempts()
                + otherPortfolio.returned().titles()).isZero();
    }

    /**
     * Bordas dos dias até a devolução (decisão 1997): devolução no instante do fechamento conta; alerta de mês descartado
     * não cobre; com a troca de inapta para baixada a contagem começa no alerta aberto na devolução; devolução antes do
     * período fica fora.
     */
    @Test
    void returnedTitlesCountFromTheAlertOpenAtTheReturn() {
        provisionTenant("cqr");
        run(() -> {
            Facts f = new Facts();
            UUID creditor = f.creditor("Credor R", "cqr");
            UUID portfolio = f.portfolio(creditor, "PR");
            UUID e1 = company();
            UUID e2 = company();
            UUID e3 = company();
            UUID e4 = company();
            alert(e1, "REGISTRATION", "UNFIT", false, days(20), days(10), "NO_ACTIVE_TITLES");
            returnedTitle(creditor, portfolio, e1, days(40), days(10), days(10));  // mesmo instante: 10 dias
            alert(e2, "REGISTRATION", "CLOSED", false, days(20), days(5), "MONTH_DISCARDED");
            returnedTitle(creditor, portfolio, e2, days(40), days(8), days(8));    // mês descartado: fora
            alert(e3, "REGISTRATION", "UNFIT", false, days(30), days(12), "SITUATION_CHANGED");
            alert(e3, "REGISTRATION", "CLOSED", false, days(12), null, null);
            returnedTitle(creditor, portfolio, e3, days(40), days(2), days(2));    // do alerta de baixada: 10 dias
            alert(e4, "REGISTRATION", "CLOSED", false, days(70), null, null);
            returnedTitle(creditor, portfolio, e4, days(80), days(62), days(62));  // antes do período: fora
        });
        var r = as(manager, DefaultRoles.GESTOR, () -> queries.companyAlerts(last60(null))).returned();
        assertThat(r.titles()).isEqualTo(2);
        assertThat(r.averageDays()).isEqualByComparingTo("10.00");
        assertThat(r.medianDays()).isEqualByComparingTo("10.00");
    }

    @Test
    void requiresTheQualificationViewOnTheScreenAndOnTheExport() throws java.io.IOException {
        seed();
        // painéis e exportação sem a consulta da qualificação (perfil Estratégia sem a permissão, que o padrão concede
        // desde a decisão 2061)
        Set<Permission> panelsOnly = EnumSet.copyOf(DefaultRoles.forTenant().stream()
                .filter(r -> r.code().equals(DefaultRoles.ESTRATEGIA)).findFirst().orElseThrow().permissions());
        panelsOnly.remove(Permission.DEBTOR_QUALIFY_VIEW);
        assertThatThrownBy(() -> asWith(manager, panelsOnly, null, () -> queries.companyAlerts(last60(null))))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asWith(manager, panelsOnly, null,
                () -> exports.export("company-alerts", last60(null), null, "CSV")))
                .isInstanceOf(ScopeAccessDeniedException.class);
        // operador tem a consulta da qualificação, mas não os painéis
        assertThatThrownBy(() -> as(operatorX, DefaultRoles.OPERADOR, () -> queries.companyAlerts(last60(null))))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asWith(manager, EnumSet.of(Permission.DEBTOR_QUALIFY_VIEW, Permission.REPORT_EXPORT),
                null, () -> exports.export("company-alerts", last60(null), null, "CSV")))
                .isInstanceOf(ScopeAccessDeniedException.class);

        ExportFile file = as(manager, DefaultRoles.GESTOR, () -> exports.export("company-alerts", last60(null), null,
                "CSV"));
        String csv = new String(file.content().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("tratados_no_periodo").contains("com_alerta_aberto").doesNotContain("Empresa teste");
        assertThat(csv).contains("tentativas_pj;ALL;Total;contatos_efetivos_com_alerta;1;")
                .contains("tentativas_pj;ALL;Total;taxa_contato_efetivo_com_alerta;0.5000;")
                .contains("tentativas_pj;ALL;Total;contatos_efetivos_sem_alerta;0;")
                .contains("tentativas_pj;ALL;Total;taxa_contato_efetivo_sem_alerta;0.0000;")
                .contains("devolucao_ao_credor;ALL;Total;titulos_devolvidos_com_alerta;3;")
                .contains("devolucao_ao_credor;ALL;Total;mediana_dias_ate_devolucao;18.00;");
        assertThat(count("""
                select count(*) from shared.access_log
                 where event_type = 'SENSITIVE_DATA_VIEWED' and details ->> 'resource' = 'analytics_company_qualification'
                """)).isPositive();
    }

    @Test
    void viewsExposeOnlyTheContractAndNeverReadTheCompanyRegistry() {
        assertThat(jdbc.queryForList("""
                select column_name from information_schema.columns
                 where table_schema = 'analytics' and table_name = 'src_company_registry_alert' order by ordinal_position""",
                String.class)).containsExactly("tenant_id", "alert_id", "creditor_id", "portfolio_id", "kind", "situation",
                "branch_only", "status", "closed_reason", "created_at", "closed_at", "reviewable");
        assertThat(jdbc.queryForList("""
                select column_name from information_schema.columns
                 where table_schema = 'analytics' and table_name = 'src_company_attempt' order by ordinal_position""",
                String.class)).containsExactly("tenant_id", "interaction_id", "creditor_id", "portfolio_id", "started_at",
                "alert_open", "effective_contact");
        assertThat(jdbc.queryForList("""
                select column_name from information_schema.columns
                 where table_schema = 'analytics' and table_name = 'src_company_returned_title' order by ordinal_position""",
                String.class)).containsExactly("tenant_id", "title_id", "creditor_id", "portfolio_id", "received_at",
                "returned_at", "alert_opened_at");
        // nenhuma view do analytics depende da base do CNPJ nem das verificações (SEG-20261207-26; ADR 0014 §3)
        List<String> forbidden = jdbc.queryForList("""
                select distinct v.relname || ' -> ' || sn.nspname || '.' || s.relname
                  from pg_depend dep
                  join pg_rewrite r on r.oid = dep.objid
                  join pg_class v on v.oid = r.ev_class
                  join pg_namespace vn on vn.oid = v.relnamespace
                  join pg_class s on s.oid = dep.refobjid
                  join pg_namespace sn on sn.oid = s.relnamespace
                 where vn.nspname = 'analytics' and v.relkind = 'v' and s.oid <> v.oid
                   and (sn.nspname = 'companyregistry' or (sn.nspname = 'debt' and s.relname = 'company_verification'))
                """, String.class);
        assertThat(forbidden).isEmpty();
        // funções do analytics também não (o pg_depend não enxerga o corpo de função)
        assertThat(jdbc.queryForList("""
                select p.proname from pg_proc p join pg_namespace n on n.oid = p.pronamespace
                 where n.nspname = 'analytics' and p.prosrc ~* 'companyregistry[.]|company_verification'
                """, String.class)).isEmpty();
    }

    // ------------------------------------------------------------------ apoio

    private Instant days(int ago) {
        return now.minus(Duration.ofDays(ago));
    }

    private UUID company() {
        UUID id = Ids.newId();
        jdbc.update("""
                insert into debt.debtor (id, tenant_id, version, created_at, updated_at, person_type, name,
                    document_encrypted, document_hash, status)
                values (?, ?, 0, ?, ?, 'COMPANY', 'Empresa teste', 'cifrado', ?, 'ACTIVE')""",
                id, tenant, ts(now), ts(now), id.toString().replace("-", ""));
        return id;
    }

    /** Título devolvido; {@code returnedAt} nulo = gravado antes da V0333 (a leitura usa o {@code updated_at}). */
    private void returnedTitle(UUID creditor, UUID portfolio, UUID debtor, Instant receivedAt, Instant returnedAt,
                               Instant updatedAt) {
        jdbc.update("""
                insert into debt.debt_title (id, tenant_id, version, created_at, updated_at, creditor_id, portfolio_id,
                    debtor_id, external_id, due_date, principal_amount, creditor_principal, status, dispute_blocked,
                    open_balance, paid_total, returned_at)
                values (?, ?, 0, ?, ?, ?, ?, ?, ?, ?, 100.00, 100.00, 'RETURNED', false, 100.00, 0, ?)""",
                Ids.newId(), tenant, ts(receivedAt), ts(updatedAt), creditor, portfolio, debtor, "T-" + UUID.randomUUID(),
                today().minusDays(90), ts(returnedAt));
    }

    /** Contrato de origem de {@code primary} no credor dele, com {@code coDebtor} coobrigado vigente em {@code coCreditor}. */
    private void coDebtor(UUID creditor, UUID portfolio, UUID primary, UUID coCreditor, UUID coDebtor) {
        UUID contract = Ids.newId();
        jdbc.update("""
                insert into debt.origin_contract (id, tenant_id, version, created_at, updated_at, creditor_id,
                    portfolio_id, debtor_id, external_id, instrument_type, executive_title)
                values (?, ?, 0, ?, ?, ?, ?, ?, ?, 'CONTRACT', false)""", contract, tenant, ts(now), ts(now), creditor, portfolio, primary,
                "C-" + contract);
        jdbc.update("""
                insert into debt.obligation_party (id, tenant_id, version, created_at, updated_at, creditor_id,
                    origin_contract_id, debtor_id, role)
                values (?, ?, 0, ?, ?, ?, ?, ?, 'CO_DEBTOR')""", Ids.newId(), tenant, ts(now), ts(now), coCreditor,
                contract, coDebtor);
    }

    private void alert(UUID debtor, String kind, String situation, boolean branchOnly, Instant createdAt,
                       Instant closedAt, String reason) {
        boolean dismissed = "DISMISSED".equals(reason);
        jdbc.update("""
                insert into debt.company_registry_alert (id, tenant_id, version, created_at, updated_at, debtor_id, kind,
                    situation, branch_only, source_snapshot, source_load_id, status, closed_reason, closed_at, closed_by,
                    dismiss_note)
                values (?, ?, 0, ?, ?, ?, ?, ?, ?, date '2026-01-01', ?, ?, ?, ?, ?, ?)""",
                Ids.newId(), tenant, ts(createdAt), ts(createdAt), debtor, kind, situation, branchOnly, Ids.newId(),
                reason == null ? "OPEN" : "CLOSED", reason, ts(closedAt), dismissed ? manager : null,
                dismissed ? "Conferido com o credor" : null);
    }
}
