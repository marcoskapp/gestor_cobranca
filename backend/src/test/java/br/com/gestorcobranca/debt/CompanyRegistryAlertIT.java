package br.com.gestorcobranca.debt;

import br.com.gestorcobranca.communication.CommunicationTestSupport;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.AlertView;
import br.com.gestorcobranca.debt.application.port.in.CompanyRegistryAlertUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases;
import br.com.gestorcobranca.debt.application.service.DebtTestHooks;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.jobs.JobDrain;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.debt.application.port.out.CompanyRegistryAlertQueries;
import br.com.gestorcobranca.support.TestCnpj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Alertas da Receita como pendência prioritária (qualificação F2.2b; docs/tecnico/desenho/debt.md §17.2): abertura pelo
 * job, filial com a matriz ativa só para conferência, escopo por credor na lista e na dispensa (SEG-20261204-51/-52),
 * dispensa lembrada pelo fato, mês descartado e devolução dos títulos fechando o alerta. Base fictícia montada direto
 * nas tabelas do {@code companyregistry} como dono.
 */
class CompanyRegistryAlertIT extends CommunicationTestSupport {

    private static final String JOB = "debt.company-registry-check";

    @Autowired
    CompanyQualificationUseCases qualification;

    @Autowired
    CompanyRegistryAlertUseCases alertUseCases;

    @Autowired
    DebtTitleUseCases titles;

    @Autowired
    JobQueue jobQueue;

    @Autowired
    CompanyRegistryAlertQueries alertQueries;

    @Autowired
    Clock clock;

    @Value("${spring.datasource.url}")
    String url;

    YearMonth month;

    @BeforeEach
    void setUp() {
        provision("cnpjalert");
        month = YearMonth.from(LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE)));
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
    }

    private <T> T asCompliance(Supplier<T> action) {
        return as(Ids.newId(), DefaultRoles.COMPLIANCE, CreditorScope.ALL, action);
    }

    private UUID company(String cnpj) {
        return system(() -> ingestion.upsertDebtor(new DebtorRecord(cnpj, "Empresa Fictícia " + cnpj.substring(0, 4),
                null, List.of(new ContactRecord("PHONE", PHONE, "MOBILE", true)))).id());
    }

    private record Row(String cnpj, int status, String special) {
    }

    private void activate(YearMonth reference, String table, Row... rows) throws SQLException {
        String target = table.equals("A") ? "companyregistry.establishment_a" : "companyregistry.establishment_b";
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword())) {
            owner.setAutoCommit(false);
            try (Statement st = owner.createStatement()) {
                st.execute("update companyregistry.snapshot set status = 'RETIRED', retired_at = now() where status = 'ACTIVE'");
                st.execute("delete from " + target);
            }
            try (PreparedStatement ps = owner.prepareStatement("""
                    insert into companyregistry.snapshot (id, reference_month, target_table, status, created_at,
                                                          updated_at, discovered_at)
                    values (?, ?, ?, 'LOADED', now(), now(), now())
                    on conflict (reference_month) where status <> 'DISCARDED' do update set target_table = excluded.target_table, status = 'LOADED'
                    """)) {
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, reference.atDay(1));
                ps.setString(3, table);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = owner.prepareStatement("insert into " + target
                    + " (cnpj, registration_status, status_date, special_status, special_status_date, legal_nature)"
                    + " values (?, ?, ?, ?, ?, 2062)")) {
                for (Row r : rows) {
                    ps.setString(1, r.cnpj().replaceAll("\\W", ""));
                    ps.setInt(2, r.status());
                    ps.setObject(3, LocalDate.of(2024, 5, 10));
                    ps.setString(4, r.special());
                    ps.setObject(5, r.special() == null ? null : LocalDate.of(2025, 2, 3));
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            try (Statement st = owner.createStatement()) {
                st.execute("update companyregistry.snapshot set status = 'ACTIVE', activated_at = now() "
                        + "where reference_month = '" + reference.atDay(1) + "' and status <> 'DISCARDED'");
            }
            owner.commit();
        }
    }

    private void runJob() {
        system(() -> jobQueue.enqueue(JOB, Map.of("trigger", "test"), null, JOB));
        JobDrain.drain(applicationContext, jdbcTemplate, JOB);
    }

    /** O agendamento diário (varredura dos alertas, enfileiramento e retenção) para esta assessoria. */
    private void daily() {
        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        JobDrain.drain(applicationContext, jdbcTemplate, JOB);
    }

    /** Filial (ordem 0002) da mesma raiz, com os dígitos verificadores calculados. */
    private static String branchOf(String headquarters) {
        String twelve = headquarters.replaceAll("\\D", "").substring(0, 8) + "0002";
        int first = digit(twelve);
        return twelve + first + digit(twelve + first);
    }

    private static int digit(String base) {
        int sum = 0;
        int weight = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            sum += (base.charAt(i) - '0') * weight;
            weight = weight == 9 ? 2 : weight + 1;
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    private PageResponse<AlertView> list(UUID userId) {
        return asOperator(userId, () -> alertUseCases.open(0, 50));
    }

    private long openAlerts(UUID debtorId) {
        return count("select count(*) from debt.company_registry_alert where debtor_id = ? and status = 'OPEN'",
                debtorId);
    }

    @Test
    void theJobOpensAlertsScopedByCreditorAndABranchWithActiveHeadquartersIsOnlyAReview() throws SQLException {
        String closedCnpj = TestCnpj.next();
        String hqCnpj = TestCnpj.next();
        String branchCnpj = branchOf(hqCnpj);
        UUID closed = company(closedCnpj);
        UUID branch = company(branchCnpj);
        loadCase(creditorA, portfolioA, closed, "500.00");
        loadCase(creditorA, portfolioA, branch, "300.00");
        activate(month, "A", new Row(closedCnpj, 8, null), new Row(branchCnpj, 4, null), new Row(hqCnpj, 2, null));

        runJob();

        assertThat(openAlerts(closed)).isEqualTo(1);
        PageResponse<AlertView> page = list(operatorX);
        assertThat(page.content()).extracting(AlertView::debtorId).contains(closed, branch);
        AlertView branchAlert = page.content().stream().filter(a -> a.debtorId().equals(branch)).findFirst().orElseThrow();
        assertThat(branchAlert.branchOnly()).isTrue();
        assertThat(branchAlert.situation()).isEqualTo("UNFIT");
        // a conferência de filial vem depois dos alertas que sugerem devolução
        assertThat(page.content().getLast().branchOnly()).isTrue();
        assertThat(count("select count(*) from shared.access_log where tenant_id = ? and event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and details ->> 'resource' = 'company_registry_alerts'", tenant)).isGreaterThanOrEqualTo(1);

        // operador só do credor B: não vê, não conta (lista e pendência) e não dispensa (como se não existisse)
        assertThat(list(operatorZ).content()).isEmpty();
        assertThat(list(operatorZ).totalElements()).isZero();
        assertThat(system(() -> alertQueries.pending(Set.of(creditorB))).total()).isZero();
        assertThat(system(() -> alertQueries.pending(Set.of(creditorA))).total()).isEqualTo(2);
        UUID alertId = page.content().getFirst().id();
        assertThatThrownBy(() -> as(operatorZ, DefaultRoles.SUPERVISOR, CreditorScope.of(java.util.Set.of(creditorB)),
                () -> alertUseCases.dismiss(alertId, "Fora do meu escopo"))).isInstanceOf(ResourceNotFoundException.class);

        // ficha: o alerta aparece e o supervisor (todos os credores) pode dispensar
        CompanyQualificationUseCases.QualificationView sheet = asSupervisor(() -> qualification.ofDebtor(closed));
        assertThat(sheet.alerts()).singleElement().satisfies(a -> assertThat(a.situation()).isEqualTo("CLOSED"));
        assertThat(sheet.canDismissAlerts()).isTrue();
    }

    @Test
    void aDismissedFactDoesNotReopenAndPartialScopeCannotDismiss() throws SQLException {
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        loadCase(creditorB, portfolioB, debtorId, "200.00");
        activate(month.minusMonths(1), "A", new Row(cnpj, 8, null));
        runJob();
        UUID alertId = list(operatorX).content().stream().filter(a -> a.debtorId().equals(debtorId)).findFirst()
                .orElseThrow().id();

        // escopo só do credor A não dispensa um devedor que também deve ao credor B (SEG-20261204-52)
        assertThatThrownBy(() -> as(Ids.newId(), DefaultRoles.SUPERVISOR, CreditorScope.of(java.util.Set.of(creditorA)),
                () -> alertUseCases.dismiss(alertId, "Credor A confirmou atividade")))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThat(openAlerts(debtorId)).isEqualTo(1);

        asSupervisor(() -> alertUseCases.dismiss(alertId, "Empresa reativada; comprovante conferido no site da Receita"));
        assertThat(openAlerts(debtorId)).isZero();
        assertThat(count("select count(*) from shared.audit_event where action = 'company_registry_alert.dismissed' "
                + "and entity_id = ? and coalesce(after_state::text, '') not like '%comprovante%'", alertId)).isEqualTo(1);

        // retenção do motivo (SEG-20261207-03, decisão 1902): antes de 12 meses fica; depois sai, e o fato
        // dispensado continua segurando o alerta
        daily();
        assertThat(count("select count(*) from debt.company_registry_alert where id = ? and dismiss_note is not null",
                alertId)).isEqualTo(1);
        system(() -> jdbcTemplate.update("update debt.company_registry_alert set closed_at = now() - interval '13 months' "
                + "where id = ?", alertId));
        daily();
        assertThat(count("select count(*) from debt.company_registry_alert where id = ? and dismiss_note is null "
                + "and dismiss_note_purged_at is not null and closed_reason = 'DISMISSED' and situation = 'CLOSED'",
                alertId)).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where action = "
                + "'company_registry_alert.note_retention_purged' and entity_id = ?", alertId)).isEqualTo(1);

        // o mês seguinte traz o mesmo fato (mesma situação e data): o alerta não volta
        activate(month, "B", new Row(cnpj, 8, null));
        runJob();
        assertThat(openAlerts(debtorId)).isZero();

        // anonimização: alertas (inclusive o motivo da dispensa) apagados com as verificações (SEG-20261207-01)
        publishAndAwait(new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), debtorId),
                "debt.company-qualification-anonymized");
        assertThat(count("select count(*) from debt.company_registry_alert where debtor_id = ?", debtorId)).isZero();
    }

    @Test
    void discardedMonthAndReturnedTitlesCloseTheAlert() throws SQLException {
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        // mês anterior: ativa; mês novo: inapta → alerta
        activate(month.minusMonths(1), "A", new Row(cnpj, 2, null));
        runJob();
        activate(month, "B", new Row(cnpj, 4, null));
        runJob();
        assertThat(openAlerts(debtorId)).isEqualTo(1);

        // o mês novo foi descartado: a base volta ao anterior e a varredura diária fecha o alerta (decisão 1837)
        activate(month.minusMonths(1), "A", new Row(cnpj, 2, null));
        daily();
        assertThat(openAlerts(debtorId)).isZero();
        assertThat(count("select count(*) from debt.company_registry_alert where debtor_id = ? "
                + "and closed_reason = 'MONTH_DISCARDED'", debtorId)).isEqualTo(1);

        // outra empresa inapta no mês novo; títulos devolvidos ao credor: o alerta some da lista na hora e fecha na
        // varredura
        String other = TestCnpj.next();
        UUID returned = company(other);
        loadCase(creditorA, portfolioA, returned, "400.00");
        activate(month, "B", new Row(other, 4, null));
        runJob();
        assertThat(openAlerts(returned)).isEqualTo(1);
        List<UUID> titleIds = asManager(() -> titles.listByDebtor(returned)).stream()
                .map(DebtTitleUseCases.TitleView::id).toList();
        asManager(() -> titles.returnToCreditor(titleIds, "Empresa inapta na Receita; devolvida ao credor"));
        assertThat(list(operatorX).content()).extracting(AlertView::debtorId).doesNotContain(returned);
        daily();
        assertThat(count("select count(*) from debt.company_registry_alert where debtor_id = ? "
                + "and closed_reason = 'NO_ACTIVE_TITLES'", returned)).isEqualTo(1);
    }

    @Test
    void aNewSituationReplacesTheOpenAlertAndADiscardedMonthRestoresTheClosedOne() throws SQLException {
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        // M-2 inapta → alerta; M-1 baixada → o alerta antigo fecha (situação mudou) e abre outro
        activate(month.minusMonths(2), "A", new Row(cnpj, 4, null));
        runJob();
        activate(month.minusMonths(1), "B", new Row(cnpj, 8, null));
        runJob();
        assertThat(count("select count(*) from debt.company_registry_alert where debtor_id = ? and status = 'OPEN' "
                + "and situation = 'CLOSED'", debtorId)).isEqualTo(1);
        assertThat(count("select count(*) from debt.company_registry_alert where debtor_id = ? "
                + "and closed_reason = 'SITUATION_CHANGED' and situation = 'UNFIT'", debtorId)).isEqualTo(1);

        // M ativa fecha o alerta; M é descartado e a base volta a M-1 (baixada): o alerta volta (decisão 1837)
        activate(month, "A", new Row(cnpj, 2, null));
        runJob();
        assertThat(openAlerts(debtorId)).isZero();
        activate(month.minusMonths(1), "B", new Row(cnpj, 8, null));
        daily();
        assertThat(count("select count(*) from debt.company_registry_alert where debtor_id = ? and status = 'OPEN' "
                + "and situation = 'CLOSED'", debtorId)).isEqualTo(1);
    }
}
