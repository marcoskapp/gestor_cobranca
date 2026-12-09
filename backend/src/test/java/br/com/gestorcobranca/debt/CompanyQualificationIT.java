package br.com.gestorcobranca.debt;

import br.com.gestorcobranca.communication.CommunicationTestSupport;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.QualificationView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RecordVerificationCommand;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.VerificationView;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases.RegisterProceedingCommand;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.debt.application.service.DebtTestHooks;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.support.TestCnpj;
import br.com.gestorcobranca.shared.security.CreditorScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Qualificação do devedor PJ, fase F1 (docs/negocio/qualificacao-devedor-pj.md): só com base legal registrada, só
 * empresa, escopo por credor, resumo pela regra fixa (com o marcador de insolvência), auditoria sem a observação, acesso
 * registrado e apagamento na anonimização.
 */
class CompanyQualificationIT extends CommunicationTestSupport {

    @Autowired
    CompanyQualificationUseCases qualification;

    @Autowired
    InsolvencyUseCases insolvency;

    @Autowired
    Clock clock;

    UUID company;
    LocalDate today;

    @BeforeEach
    void setUp() {
        provision("qualif");
        company = system(() -> ingestion.upsertDebtor(new DebtorRecord("12.345.678/0001-95", "Empresa Fictícia Ltda",
                null, List.of(new ContactRecord("PHONE", "(11) 91234-5678", "MOBILE", true)))).id());
        loadCase(creditorA, portfolioA, company, "500.00");
        today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
    }

    private <T> T asCompliance(Supplier<T> action) {
        return as(Ids.newId(), DefaultRoles.COMPLIANCE, CreditorScope.ALL, action);
    }

    private RecordVerificationCommand verification(UUID debtorId, String kind, String source, String result) {
        return new RecordVerificationCommand(debtorId, kind, source, result, today, null, null,
                "Comprovante consultado no site da Receita");
    }

    @Test
    void recordingRequiresTheLegalBasisAndFeedsTheSummary() {
        // sem base legal: a ficha mostra o bloco desabilitado e o registro é recusado
        QualificationView before = asOperator(operatorX, () -> qualification.ofDebtor(company));
        assertThat(before.company()).isTrue();
        assertThat(before.enabled()).isFalse();
        assertThat(before.canRecord()).isFalse();
        assertThat(before.summary().status()).isEqualTo("NOT_VERIFIED");
        assertThat(before.checks()).extracting(CompanyQualificationUseCases.CheckView::kind).containsExactly(
                "REGISTRATION_STATUS", "ADDRESS", "PHONE", "COMMERCIAL_PRESENCE", "REPUTATION");
        assertThatThrownBy(() -> asOperator(operatorX, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE"))))
                .isInstanceOf(ConflictException.class).extracting("code").isEqualTo("company_qualification.disabled");

        // legítimo interesse exige a referência da avaliação
        assertThatThrownBy(() -> asCompliance(() -> qualification.registerLegalBasis("LEGITIMATE_INTEREST", " ")))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.legal_basis_reference_required");
        assertThat(asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null)).enabled()).isTrue();

        VerificationView registration = asOperator(operatorX, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE")));
        asOperator(operatorX, () -> qualification.record(
                verification(company, "PHONE", "GOOGLE_BUSINESS_PROFILE", "MATCHES")));
        asOperator(operatorX, () -> qualification.record(new RecordVerificationCommand(company, "REPUTATION",
                "RECLAME_AQUI", "RECORDED", today, new BigDecimal("7.5"), 12, null)));

        QualificationView after = asOperator(operatorX, () -> qualification.ofDebtor(company));
        assertThat(after.canRecord()).isTrue();
        assertThat(after.summary().status()).isEqualTo("VERIFIED");
        assertThat(after.summary().reasons()).containsExactly("REGISTRATION_ACTIVE", "PHONE_MATCHES");
        assertThat(after.history()).hasSize(3);
        assertThat(after.checks().get(4).latest().reputationScore()).isEqualByComparingTo("7.5");

        // auditoria sem a observação; evento de negócio sem texto livre; acesso registrado
        assertThat(count("select count(*) from shared.audit_event where action = 'company_verification.recorded' "
                + "and entity_id = ? and after_state::text not like '%Receita%'", registration.id())).isEqualTo(1);
        assertThat(count("select count(*) from shared.business_event where event_type = 'company.verification_recorded' "
                + "and debtor_id = ? and attributes::text not like '%Comprovante%'", company)).isEqualTo(3);
        assertThat(count("select count(*) from shared.access_log where tenant_id = ? and event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and details ->> 'resource' = 'company_qualification'", tenant)).isGreaterThanOrEqualTo(2);

        // a insolvência registrada no marcador vira alerta, sem registro na qualificação
        asSupervisor(() -> insolvency.register(new RegisterProceedingCommand(company, "JUDICIAL_RECOVERY",
                "0001234-03.2026.8.26.0100", null, LocalDate.of(2026, 3, 2), "Edital publicado")));
        QualificationView alert = asOperator(operatorX, () -> qualification.ofDebtor(company));
        assertThat(alert.summary().status()).isEqualTo("ALERT");
        assertThat(alert.summary().reasons()).containsExactly("INSOLVENCY_ACTIVE");
        assertThat(alert.insolvencyActive()).isTrue();

        // retirar a base legal impede novos registros; o histórico continua visível
        asCompliance(() -> qualification.clearLegalBasis());
        QualificationView disabled = asOperator(operatorX, () -> qualification.ofDebtor(company));
        assertThat(disabled.canRecord()).isFalse();
        assertThat(disabled.history()).hasSize(3);
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? "
                + "and action like 'company_qualification.legal_basis_%'", tenant))
                .isEqualTo(2);
    }

    @Test
    void onlyCompaniesWithinTheCreditorScope() {
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        UUID person = debtor("529.982.247-25");
        loadCase(creditorA, portfolioA, person, "100.00");
        assertThat(asOperator(operatorX, () -> qualification.ofDebtor(person)).company()).isFalse();
        assertThatThrownBy(() -> asOperator(operatorX, () -> qualification.record(
                verification(person, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE"))))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.not_company");
        assertThatThrownBy(() -> asOperator(operatorX, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "GOOGLE_BUSINESS_PROFILE", "ACTIVE"))))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.invalid_combination");

        // operador restrito ao credor B não vê nem registra na empresa cobrada só pelo credor A (nem sabe que existe)
        assertThatThrownBy(() -> asOperator(operatorZ, () -> qualification.ofDebtor(company)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> asOperator(operatorZ, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE"))))
                .isInstanceOf(ResourceNotFoundException.class);

        // o banco também recusa nota de reputação fora da reputação registrada (mesmo sem o número de reclamações)
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("insert into debt.company_verification (id, tenant_id, "
                + "version, created_at, updated_at, debtor_id, kind, source, result, verified_on, reputation_score) "
                + "values (?, ?, 0, now(), now(), ?, 'ADDRESS', 'RECEITA_FEDERAL', 'MATCHES', current_date, 5)",
                Ids.newId(), tenant, company))).hasMessageContaining("ck_company_verification_reputation");
    }

    @Test
    void dailyLimitPerCompany() {
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        for (int i = 0; i < 20; i++) {
            asOperator(operatorX, () -> qualification.record(
                    verification(company, "ADDRESS", "RECEITA_FEDERAL", "MATCHES")));
        }
        assertThatThrownBy(() -> asOperator(operatorX, () -> qualification.record(
                verification(company, "ADDRESS", "RECEITA_FEDERAL", "MATCHES"))))
                .isInstanceOf(ConflictException.class).extracting("code").isEqualTo("company_qualification.daily_limit");
    }

    @Test
    void theSheetReadsTheLatestOfEachKindAndAtMost50() {
        // 60 verificações antigas de endereço (inseridas direto: o teto diário impede pelo serviço) e uma de telefone
        for (int i = 0; i < 60; i++) {
            int daysAgo = 10 + i;
            system(() -> jdbcTemplate.update("insert into debt.company_verification (id, tenant_id, version, created_at, "
                    + "updated_at, debtor_id, kind, source, result, verified_on) values (?, ?, 0, now(), now(), ?, "
                    + "'ADDRESS', 'RECEITA_FEDERAL', 'DIVERGES', current_date - ?)", Ids.newId(), tenant, company, daysAgo));
        }
        system(() -> jdbcTemplate.update("insert into debt.company_verification (id, tenant_id, version, created_at, "
                + "updated_at, debtor_id, kind, source, result, verified_on) values (?, ?, 0, now(), now(), ?, "
                + "'ADDRESS', 'COMPANY_WEBSITE', 'MATCHES', current_date - 1)", Ids.newId(), tenant, company));
        QualificationView view = asOperator(operatorX, () -> qualification.ofDebtor(company));
        assertThat(view.history()).hasSize(50);
        assertThat(view.checks().get(1).latest().result()).isEqualTo("MATCHES");
        assertThat(view.summary().reasons()).containsExactly("ADDRESS_MATCHES");
    }

    /** Estado guardado do devedor (só enums e datas). */
    private long state(UUID debtorId, String status, boolean insolvencyActive) {
        return count("select count(*) from debt.company_qualification_state where debtor_id = ? and status = ? "
                + "and insolvency_active = ?", debtorId, status, insolvencyActive);
    }

    /** O estado guardado tem o mesmo resumo que a ficha calcula na hora (fonte única; SEG-20261207-26/-30). */
    private void sameAsTheRecord(UUID debtorId) {
        String live = asSupervisor(() -> qualification.ofDebtor(debtorId)).summary().status();
        assertThat(count("select count(*) from debt.company_qualification_state where debtor_id = ? and status = ?",
                debtorId, live)).as("estado igual à ficha (%s)", live).isEqualTo(1);
    }

    @Test
    void theStoredStateFollowsRecordsAndTheInsolvencyOfTheWholeCompany() {
        // filial da mesma empresa, sem verificação própria: o marcador vale para a empresa inteira
        UUID branch = system(() -> ingestion.upsertDebtor(new DebtorRecord(
                TestCnpj.branch("12345678000195", 2), "Empresa Fictícia Ltda", null,
                List.of(new ContactRecord("PHONE", "(11) 91234-5678", "MOBILE", true)))).id());
        loadCase(creditorA, portfolioA, branch, "200.00");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        assertThat(count("select count(*) from debt.company_qualification_state where debtor_id in (?, ?)", company,
                branch)).isZero();

        // manual: na mesma transação do registro
        asOperator(operatorX, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE")));
        assertThat(state(company, "PARTIAL", false)).isEqualTo(1);
        asOperator(operatorX, () -> qualification.record(
                verification(company, "PHONE", "GOOGLE_BUSINESS_PROFILE", "MATCHES")));
        assertThat(state(company, "VERIFIED", false)).isEqualTo(1);
        sameAsTheRecord(company);
        // validade: o aviso vale do dia seguinte aos 180 dias da verificação mais antiga usada
        assertThat(count("select count(*) from debt.company_qualification_state where debtor_id = ? and stale_from = ?",
                company, today.plusDays(181))).isEqualTo(1);

        // insolvência registrada: matriz e filial viram alerta; encerrada, voltam
        var proceeding = asSupervisor(() -> insolvency.register(new RegisterProceedingCommand(company,
                "JUDICIAL_RECOVERY", "0001234-03.2026.8.26.0100", null, LocalDate.of(2026, 3, 2), "Edital publicado")));
        assertThat(state(company, "ALERT", true)).isEqualTo(1);
        assertThat(state(branch, "ALERT", true)).isEqualTo(1);
        sameAsTheRecord(company);
        sameAsTheRecord(branch);
        asSupervisor(() -> insolvency.end(proceeding.id(), today, "Processo encerrado"));
        assertThat(state(company, "VERIFIED", false)).isEqualTo(1);
        assertThat(state(branch, "NOT_VERIFIED", false)).isEqualTo(1);
        sameAsTheRecord(branch);

        // histórico só das mudanças, com o gatilho; auditoria sem o documento
        assertThat(system(() -> jdbcTemplate.queryForList(
                "select coalesce(from_status, '-') || '>' || to_status || ':' || trigger"
                        + " from debt.company_qualification_transition where debtor_id = ? order by changed_at, created_at",
                String.class, company))).containsExactly("->PARTIAL:MANUAL_VERIFICATION",
                "PARTIAL>VERIFIED:MANUAL_VERIFICATION", "VERIFIED>ALERT:INSOLVENCY_CHANGED",
                "ALERT>VERIFIED:INSOLVENCY_CHANGED");
        assertThat(count("select count(*) from shared.audit_event where action = 'company_qualification.state_changed' "
                + "and entity_id = ? and coalesce(metadata::text, '') not like '%12345678%'", company)).isEqualTo(4);

        // anonimização apaga estado e histórico
        publishAndAwait(new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), company),
                "debt.company-qualification-anonymized");
        assertThat(count("select count(*) from debt.company_qualification_state where debtor_id = ?", company)).isZero();
        assertThat(count("select count(*) from debt.company_qualification_transition where debtor_id = ?", company))
                .isZero();
    }

    @Test
    void theDailyPassFillsTheStateOfDebtorsVerifiedBeforeIt() {
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        asOperator(operatorX, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "CLOSED")));
        // como os devedores verificados antes da V0335: verificação sem estado
        system(() -> jdbcTemplate.update("delete from debt.company_qualification_transition where debtor_id = ?", company));
        system(() -> jdbcTemplate.update("delete from debt.company_qualification_state where debtor_id = ?", company));

        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(state(company, "ALERT", false)).isEqualTo(1);
        assertThat(count("select count(*) from debt.company_qualification_transition where debtor_id = ? "
                + "and trigger = 'REGISTRY_RECONCILIATION' and from_status is null", company)).isEqualTo(1);
        sameAsTheRecord(company);
        // segunda passada: nada a reconferir, nada novo no histórico
        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(count("select count(*) from debt.company_qualification_transition where debtor_id = ?", company))
                .isEqualTo(1);
    }

    @Test
    void theDailyPassCatchesAnInsolvencyThatChangedWithTheRoot() {
        UUID branch = system(() -> ingestion.upsertDebtor(new DebtorRecord(
                TestCnpj.branch("12345678000195", 2), "Empresa Fictícia Ltda", null,
                List.of(new ContactRecord("PHONE", "(11) 91234-5678", "MOBILE", true)))).id());
        loadCase(creditorA, portfolioA, branch, "200.00");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        asOperator(operatorX, () -> qualification.record(
                verification(branch, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE")));
        asSupervisor(() -> insolvency.register(new RegisterProceedingCommand(company,
                "JUDICIAL_RECOVERY", "0001234-03.2026.8.26.0100", null, LocalDate.of(2026, 3, 2), "Edital publicado")));
        assertThat(state(branch, "ALERT", true)).isEqualTo(1);

        // a filial sai da raiz sem passar pela insolvência (como a raiz atribuída depois ou a unidade anonimizada)
        system(() -> jdbcTemplate.update("update debt.debtor set document_root_hash = null where id = ?", branch));
        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(state(branch, "PARTIAL", false)).isEqualTo(1);
        sameAsTheRecord(branch);
        assertThat(count("select count(*) from shared.audit_event where action = 'company_qualification.state_changed' "
                + "and entity_id = ? and metadata::text like '%REGISTRY_RECONCILIATION%'", branch)).isEqualTo(1);
    }

    @Test
    void withoutTheLegalBasisTheStateIsKeptAndNotRecomputed() {
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        asOperator(operatorX, () -> qualification.record(
                verification(company, "REGISTRATION_STATUS", "RECEITA_FEDERAL", "ACTIVE")));
        assertThat(state(company, "PARTIAL", false)).isEqualTo(1);

        // base retirada (decisão 2052): a insolvência e a conferência não releem as verificações
        asCompliance(() -> qualification.clearLegalBasis());
        asSupervisor(() -> insolvency.register(new RegisterProceedingCommand(company,
                "JUDICIAL_RECOVERY", "0001234-03.2026.8.26.0100", null, LocalDate.of(2026, 3, 2), "Edital publicado")));
        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(state(company, "PARTIAL", false)).isEqualTo(1);
        assertThat(count("select count(*) from debt.company_qualification_transition where debtor_id = ?", company))
                .isEqualTo(1);

        // base registrada de novo: a conferência recalcula o que ficou congelado
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(state(company, "ALERT", true)).isEqualTo(1);
        sameAsTheRecord(company);
        assertThat(count("select count(*) from debt.company_qualification_transition where debtor_id = ? "
                + "and trigger = 'REGISTRY_RECONCILIATION'", company)).isEqualTo(1);
    }

    @Test
    void anonymizationDeletesTheVerifications() {
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        asOperator(operatorX, () -> qualification.record(
                verification(company, "COMMERCIAL_PRESENCE", "COMPANY_WEBSITE", "FOUND")));
        assertThat(count("select count(*) from debt.company_verification where debtor_id = ?", company)).isEqualTo(1);

        publishAndAwait(new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), company),
                "debt.company-qualification-anonymized");
        assertThat(count("select count(*) from debt.company_verification where debtor_id = ?", company)).isZero();
        assertThat(count("select count(*) from shared.audit_event where action = 'company_verification.anonymized' "
                + "and entity_id = ?", company)).isEqualTo(1);

        // titular anonimizado: a ficha fica vazia e o registro é recusado
        system(() -> jdbcTemplate.update("update debt.debtor set status = 'ANONYMIZED', document_encrypted = null, "
                + "document_hash = null, document_root_hash = null, anonymized_at = now() where id = ?", company));
        QualificationView anonymized = asSupervisor(() -> qualification.ofDebtor(company));
        assertThat(anonymized.history()).isEmpty();
        assertThat(anonymized.canRecord()).isFalse();
        assertThatThrownBy(() -> asSupervisor(() -> qualification.record(
                verification(company, "COMMERCIAL_PRESENCE", "COMPANY_WEBSITE", "FOUND"))))
                .isInstanceOf(ConflictException.class).extracting("code")
                .isEqualTo("company_qualification.debtor_anonymized");
    }
}
