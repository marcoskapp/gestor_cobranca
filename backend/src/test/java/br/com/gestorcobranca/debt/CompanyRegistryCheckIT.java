package br.com.gestorcobranca.debt;

import br.com.gestorcobranca.communication.CommunicationTestSupport;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.QualificationView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RecordVerificationCommand;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RegistryCheckView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.VerificationView;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.jobs.JobDrain;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.security.CreditorScope;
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
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verificação automática pela base aberta do CNPJ (qualificação F2.2; docs/tecnico/desenho/debt.md §17): consulta sob
 * demanda idempotente no mês, "não encontrado" sem situação, escopo por credor, job da carteira ativa com marca d'água,
 * pessoa natural (só situação, manuais pessoais apagadas e registro recusado), volta ao mês anterior e arquivo do
 * titular. A base é montada direto nas tabelas do {@code companyregistry} como dono, com CNPJs fictícios.
 */
class CompanyRegistryCheckIT extends CommunicationTestSupport {

    private static final String JOB = "debt.company-registry-check";

    @Autowired
    CompanyQualificationUseCases qualification;

    @Autowired
    JobQueue jobQueue;

    @Autowired
    CompanyVerificationRepository verificationRepository;

    @Autowired
    DebtorRepository debtorRepository;

    @Autowired
    Clock clock;

    @Value("${spring.datasource.url}")
    String url;

    YearMonth month;
    LocalDate today;

    @BeforeEach
    void setUp() {
        provision("cnpjbase");
        today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        month = YearMonth.from(today);
    }

    private <T> T asCompliance(Supplier<T> action) {
        return as(Ids.newId(), DefaultRoles.COMPLIANCE, CreditorScope.ALL, action);
    }

    private UUID company(String cnpj) {
        return system(() -> ingestion.upsertDebtor(new DebtorRecord(cnpj, "Empresa Fictícia " + cnpj.substring(0, 4),
                null, List.of(new ContactRecord("PHONE", PHONE, "MOBILE", true)))).id());
    }

    /** Linha da base: situação (código da Receita), natureza e pessoa natural. */
    private record Row(String cnpj, int status, int nature, String special) {
    }

    /**
     * Ativa {@code reference} com as linhas na tabela indicada (como dono, fora da carga real): aposenta a ativa,
     * esvazia o alvo inativo, grava e ativa.
     */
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
                    + " (cnpj, registration_status, status_date, special_status, special_status_date, legal_nature,"
                    + " opened_on, main_cnae) values (?, ?, ?, ?, ?, ?, ?, ?)")) {
                for (Row r : rows) {
                    boolean natural = r.nature() == 2135;
                    ps.setString(1, r.cnpj().replaceAll("\\D", ""));
                    ps.setInt(2, r.status());
                    ps.setObject(3, LocalDate.of(2024, 5, 10));
                    ps.setString(4, r.special());
                    ps.setObject(5, r.special() == null ? null : LocalDate.of(2025, 2, 3));
                    ps.setInt(6, r.nature());
                    ps.setObject(7, natural ? null : LocalDate.of(2010, 3, 1));
                    ps.setObject(8, natural ? null : 4711302);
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

    private long automatic(UUID debtorId) {
        return count("select count(*) from debt.company_verification where debtor_id = ? and origin = 'AUTOMATIC'",
                debtorId);
    }

    @Test
    void onDemandCheckIsIdempotentInTheMonthAndScopedByCreditor() throws SQLException {
        String closedCnpj = TestCnpj.next();
        UUID closed = company(closedCnpj);
        String absentCnpj = TestCnpj.next();
        UUID absent = company(absentCnpj);
        loadCase(creditorA, portfolioA, closed, "500.00");
        loadCase(creditorA, portfolioA, absent, "300.00");
        activate(month, "A", new Row(closedCnpj, 8, 2062, null));
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));

        QualificationView before = asOperator(operatorX, () -> qualification.ofDebtor(closed));
        assertThat(before.canCheckRegistry()).isTrue();
        assertThat(before.registryMonth()).isEqualTo(month.toString());
        assertThat(before.registryCheck()).isNull();

        RegistryCheckView found = asOperator(operatorX, () -> qualification.checkRegistry(closed));
        assertThat(found.outcome()).isEqualTo("FOUND");
        assertThat(found.verification().result()).isEqualTo("CLOSED");
        assertThat(found.verification().registry().legalNature()).isEqualTo(2062);
        assertThat(found.verification().registry().openedOn()).isEqualTo(LocalDate.of(2010, 3, 1));
        assertThat(asOperator(operatorX, () -> qualification.checkRegistry(closed)).outcome())
                .isEqualTo("ALREADY_VERIFIED");
        assertThat(automatic(closed)).isEqualTo(1);

        QualificationView after = asOperator(operatorX, () -> qualification.ofDebtor(closed));
        assertThat(after.summary().status()).isEqualTo("ALERT");
        assertThat(after.summary().reasons()).containsExactly("REGISTRATION_CLOSED");
        assertThat(after.registryCheck().origin()).isEqualTo("AUTOMATIC");

        // não encontrado: nada gravado, consulta auditada sem o CNPJ
        assertThat(asOperator(operatorX, () -> qualification.checkRegistry(absent)).outcome()).isEqualTo("NOT_FOUND");
        assertThat(automatic(absent)).isZero();
        assertThat(count("select count(*) from shared.audit_event where action = 'company_verification.registry_checked' "
                + "and entity_id = ? and coalesce(metadata::text, '') not like ?", absent, "%" + absentCnpj.replaceAll("\\D", "") + "%"))
                .isEqualTo(1);

        // fora do escopo do credor (operador Z atende só o credor B): como se não existisse
        assertThatThrownBy(() -> asOperator(operatorZ, () -> qualification.checkRegistry(closed)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theJobVerifiesTheActivePortfolioOnceAndHandlesNaturalPersons() throws SQLException {
        String activeCnpj = TestCnpj.next();
        String meiCnpj = TestCnpj.next();
        String idleCnpj = TestCnpj.next();
        UUID active = company(activeCnpj);
        UUID mei = company(meiCnpj);
        UUID idle = company(idleCnpj); // sem título em cobrança: fora da carteira ativa
        loadCase(creditorA, portfolioA, active, "500.00");
        loadCase(creditorA, portfolioA, mei, "150.00");
        activate(month, "A", new Row(activeCnpj, 2, 2062, "JUDICIAL_RECOVERY"), new Row(meiCnpj, 2, 2135, null),
                new Row(idleCnpj, 8, 2062, null));
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        // manual de endereço registrada antes de a Receita revelar pessoa natural
        asOperator(operatorX, () -> qualification.record(new RecordVerificationCommand(mei, "ADDRESS",
                "COMPANY_WEBSITE", "MATCHES", today, null, null, null)));

        runJob();

        assertThat(automatic(active)).isEqualTo(1);
        assertThat(automatic(mei)).isEqualTo(1);
        assertThat(automatic(idle)).isZero();
        assertThat(count("select count(*) from debt.company_verification where debtor_id = ? and kind = 'ADDRESS'", mei))
                .isZero();
        assertThat(count("select count(*) from shared.audit_event where action = 'company_verification.natural_person_erased' "
                + "and entity_id = ?", mei)).isEqualTo(1);
        assertThat(count("select count(*) from debt.company_registry_watermark where reference_month = ?",
                month.atDay(1))).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? "
                + "and action = 'company_verification.requalification_run'", tenant)).isEqualTo(1);

        QualificationView natural = asOperator(operatorX, () -> qualification.ofDebtor(mei));
        assertThat(natural.summary().naturalPerson()).isTrue();
        assertThat(natural.summary().status()).isEqualTo("PARTIAL");
        assertThat(natural.checks()).extracting(CompanyQualificationUseCases.CheckView::kind)
                .containsExactly("REGISTRATION_STATUS");
        assertThat(natural.registryCheck().registry().openedOn()).isNull();
        assertThatThrownBy(() -> asOperator(operatorX, () -> qualification.record(new RecordVerificationCommand(mei,
                "PHONE", "COMPANY_WEBSITE", "MATCHES", today, null, null, null))))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.natural_person");

        // situação especial informativa no detalhe; idempotente na segunda execução
        assertThat(asOperator(operatorX, () -> qualification.ofDebtor(active)).registryCheck().registry().specialStatus())
                .isEqualTo("JUDICIAL_RECOVERY");
        runJob();
        assertThat(automatic(active)).isEqualTo(1);
        assertThat(automatic(mei)).isEqualTo(1);

        // arquivo do titular inclui as verificações (decisão 1767g)
        List<VerificationView> export = asCompliance(() -> qualification.forDataSubject(mei));
        assertThat(export).extracting(VerificationView::origin).containsExactly("AUTOMATIC");
        // e o resumo guardado com as mudanças (F2.3c-1; de MEI, dado pessoal)
        var stored = asCompliance(() -> qualification.storedStateForDataSubject(mei)).orElseThrow();
        assertThat(stored.status()).isEqualTo("PARTIAL");
        assertThat(stored.registrationResult()).isEqualTo("ACTIVE");
        assertThat(stored.changes()).extracting(CompanyQualificationUseCases.StateChangeView::trigger)
                .containsExactly("MANUAL_VERIFICATION", "AUTOMATIC_VERIFICATION");
    }

    @Test
    void whenTheBaseGoesBackTheDiscardedMonthStopsCounting() throws SQLException {
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        YearMonth previous = month.minusMonths(1);
        activate(month, "A", new Row(cnpj, 4, 2062, null));
        runJob();
        assertThat(asOperator(operatorX, () -> qualification.ofDebtor(debtorId)).summary().reasons())
                .containsExactly("REGISTRATION_UNFIT");

        // o mês novo foi descartado: a base volta ao anterior, onde a empresa está ativa
        activate(previous, "B", new Row(cnpj, 2, 2062, null));
        runJob();
        QualificationView back = asOperator(operatorX, () -> qualification.ofDebtor(debtorId));
        assertThat(back.registryMonth()).isEqualTo(previous.toString());
        assertThat(back.summary().status()).isEqualTo("PARTIAL");
        assertThat(back.summary().reasons()).containsExactly("REGISTRATION_ACTIVE");
        assertThat(back.history()).anySatisfy(h -> {
            assertThat(h.registry().referenceMonth()).isEqualTo(month.toString());
            assertThat(h.registry().discarded()).isTrue();
        });
    }

    /** Resumo e situação cadastral guardados do devedor. */
    private String storedState(UUID debtorId) {
        return system(() -> jdbcTemplate.queryForObject("select status || ':' || coalesce(registration_result, '-') "
                + "from debt.company_qualification_state where debtor_id = ?", String.class, debtorId));
    }

    @Test
    void theStoredStateFollowsTheBaseAndTheDailyPassCatchesADiscardedLoad() throws SQLException {
        // estado guardado (F2.3c-1, ADR 0021): a automática grava na mesma transação; mês descartado só a conferência vê
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        YearMonth previous = month.minusMonths(1);
        activate(previous, "B", new Row(cnpj, 2, 2062, null));
        runJob();
        assertThat(storedState(debtorId)).isEqualTo("PARTIAL:ACTIVE");
        activate(month, "A", new Row(cnpj, 4, 2062, null));
        runJob();
        assertThat(storedState(debtorId)).isEqualTo("ALERT:UNFIT");
        assertThat(count("select count(*) from debt.company_qualification_state where debtor_id = ? "
                + "and registry_snapshot = ? and stale_from = ?", debtorId, month.atDay(1),
                month.atDay(1).plusDays(181))).isEqualTo(1);

        // a plataforma descarta o mês: o estado só muda na conferência diária, que volta ao mês anterior
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword());
             Statement st = owner.createStatement()) {
            st.execute("update companyregistry.snapshot set status = 'DISCARDED', discarded_at = now() "
                    + "where reference_month = '" + month.atDay(1) + "' and status = 'ACTIVE'");
            st.execute("update companyregistry.snapshot set status = 'ACTIVE', retired_at = null "
                    + "where reference_month = '" + previous.atDay(1) + "'");
        }
        assertThat(storedState(debtorId)).isEqualTo("ALERT:UNFIT");
        br.com.gestorcobranca.debt.application.service.DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(storedState(debtorId)).isEqualTo("PARTIAL:ACTIVE");
        assertThat(count("select count(*) from debt.company_qualification_state where debtor_id = ? "
                + "and registry_snapshot = ? and stale_from = ?", debtorId, previous.atDay(1),
                previous.atDay(1).plusDays(181))).isEqualTo(1);
        assertThat(asOperator(operatorX, () -> qualification.ofDebtor(debtorId)).summary().status())
                .isEqualTo("PARTIAL");
        assertThat(system(() -> jdbcTemplate.queryForList("select trigger from debt.company_qualification_transition "
                + "where debtor_id = ? order by changed_at, created_at", String.class, debtorId)))
                .containsExactly("AUTOMATIC_VERIFICATION", "AUTOMATIC_VERIFICATION", "REGISTRY_RECONCILIATION");
    }

    @Test
    void aRepublishedMonthIsANewLoadAndTheDiscardedLoadNeverCountsAgain() throws SQLException {
        // decisão 1967 (SEG-20261207-12): o mês descartado pela plataforma volta como carga nova se a Receita o
        // republicar; o que veio da carga descartada não vale mais, nem com o mesmo mês ativo de novo
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        YearMonth previous = month.minusMonths(1);
        activate(previous, "B", new Row(cnpj, 2, 2062, null));
        runJob();
        activate(month, "A", new Row(cnpj, 4, 2062, null));
        runJob();
        assertThat(asOperator(operatorX, () -> qualification.ofDebtor(debtorId)).summary().reasons())
                .containsExactly("REGISTRATION_UNFIT");

        // a plataforma voltou ao mês anterior (o executor do job faz o mesmo sob as travas)
        try (Connection owner = DriverManager.getConnection(url, "app_owner", ownerPassword());
             Statement st = owner.createStatement()) {
            st.execute("update companyregistry.snapshot set status = 'DISCARDED', discarded_at = now() "
                    + "where reference_month = '" + month.atDay(1) + "' and status = 'ACTIVE'");
            st.execute("update companyregistry.snapshot set status = 'ACTIVE', retired_at = null "
                    + "where reference_month = '" + previous.atDay(1) + "'");
        }
        QualificationView back = asOperator(operatorX, () -> qualification.ofDebtor(debtorId));
        assertThat(back.summary().reasons()).containsExactly("REGISTRATION_ACTIVE");

        // a Receita republicou o mês: carga nova, empresa ativa; a verificação da carga descartada não volta a valer
        activate(month, "A", new Row(cnpj, 2, 2062, null));
        runJob();
        assertThat(automatic(debtorId)).isEqualTo(3);
        QualificationView republished = asOperator(operatorX, () -> qualification.ofDebtor(debtorId));
        assertThat(republished.registryMonth()).isEqualTo(month.toString());
        assertThat(republished.summary().reasons()).containsExactly("REGISTRATION_ACTIVE");
        assertThat(republished.registryCheck()).isNotNull();
        assertThat(republished.history()).filteredOn(h -> h.registry() != null
                        && h.registry().referenceMonth().equals(month.toString()))
                .extracting(h -> h.registry().discarded()).containsExactlyInAnyOrder(true, false);
        assertThat(republished.alerts()).isEmpty();
    }

    @Test
    void withoutTheLegalBasisTheJobDoesNothingAndRegisteringItVerifiesThePortfolioRightAway() throws SQLException {
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        activate(month, "A", new Row(cnpj, 2, 2062, null));
        runJob();
        assertThat(automatic(debtorId)).isZero();
        assertThat(count("select count(*) from debt.company_registry_watermark")).isZero();

        // F2.3: registrar a base legal enfileira o job da carteira (sem esperar o agendamento do dia seguinte)
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        JobDrain.drain(applicationContext, jdbcTemplate, JOB);
        assertThat(automatic(debtorId)).isEqualTo(1);
    }

    @Test
    void retentionKeepsChangesAndTheLastTwoMonths() throws SQLException {
        String cnpj = TestCnpj.next();
        UUID debtorId = company(cnpj);
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        // M-3 ativa, M-2 ativa (repetida), M-1 ativa (repetida, mas mês anterior ao ativo), M ativa
        String[] tables = {"A", "B", "A", "B"};
        for (int i = 3; i >= 0; i--) {
            activate(month.minusMonths(i), tables[3 - i], new Row(cnpj, 2, 2062, null));
            runJob();
        }
        assertThat(automatic(debtorId)).isEqualTo(4);

        int purged = system(() -> verificationRepository.deleteRepeatedAutomaticBefore(month.minusMonths(1).atDay(1),
                java.util.List.of()));
        assertThat(purged).isEqualTo(1);
        assertThat(count("select count(*) from debt.company_verification where debtor_id = ? and origin = 'AUTOMATIC' "
                + "and source_snapshot = ?", debtorId, month.minusMonths(2).atDay(1))).isZero();
        assertThat(count("select count(*) from debt.company_verification where debtor_id = ? and origin = 'AUTOMATIC' "
                + "and source_snapshot = ?", debtorId, month.minusMonths(3).atDay(1))).isEqualTo(1);
    }

    @Test
    void theRegistryCheckLimitIsCountedInTheDatabaseAndARefusalDoesNotCount() throws SQLException {
        UUID debtorId = company(TestCnpj.next());
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        activate(month, "A", new Row(TestCnpj.next(), 2, 2062, null));
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        // a pessoa já fez 300 consultas hoje (limite diário por pessoa, SEG-20261204-54)
        system(() -> jdbcTemplate.update("insert into debt.company_registry_check_usage (tenant_id, actor_id, day, "
                + "day_count, minute_start, minute_count) values (?, ?, ?, 300, date_trunc('minute', now()) "
                + "- interval '1 hour', 1)", tenant, operatorX, today));

        assertThatThrownBy(() -> asOperator(operatorX, () -> qualification.checkRegistry(debtorId)))
                .isInstanceOf(ConflictException.class).extracting("code")
                .isEqualTo("company_qualification.registry_check_limit");
        assertThat(count("select day_count from debt.company_registry_check_usage where actor_id = ? and day = ?",
                operatorX, today)).isEqualTo(300);
        // outra pessoa da assessoria ainda consulta
        assertThat(asOperator(operatorY, () -> qualification.checkRegistry(debtorId)).outcome()).isEqualTo("NOT_FOUND");
    }

    @Test
    void theJobLockBlocksTheAnonymizationWhileTheBatchIsOpen() {
        UUID debtorId = company(TestCnpj.next());
        loadCase(creditorA, portfolioA, debtorId, "500.00");
        // SEG-20261204-53 / RC-05: a releitura do lote segura a linha do devedor (for share) até o fim da transação
        system(() -> {
            assertThat(debtorRepository.lockRegistryDocuments(List.of(debtorId))).hasSize(1);
            try (Connection other = DriverManager.getConnection(url, "app_owner", ownerPassword());
                 Statement st = other.createStatement()) {
                // a RLS é forçada também para o dono: a outra conexão precisa da mesma assessoria para ver a linha
                st.execute("select set_config('app.tenant_id', '" + tenant + "', false)");
                assertThatThrownBy(() -> st.execute("select id from debt.debtor where id = '" + debtorId
                        + "' for update nowait")).isInstanceOf(SQLException.class).extracting("SQLState")
                        .isEqualTo("55P03");
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
            return null;
        });
    }
}
