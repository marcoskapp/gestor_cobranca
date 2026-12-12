package br.com.gestorcobranca.collection;

import br.com.gestorcobranca.collection.application.port.in.CaseUseCases.CaseFilter;
import br.com.gestorcobranca.collection.application.port.in.CaseWorkUseCases.AssignCommand;
import br.com.gestorcobranca.collection.application.port.in.QueueUseCases.QueueCommand;
import br.com.gestorcobranca.collection.application.port.in.QueueUseCases.QueueView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases.RegisterProceedingCommand;
import br.com.gestorcobranca.debt.application.service.DebtTestHooks;
import br.com.gestorcobranca.identity.application.port.in.RoleManagementUseCases.RoleCommand;
import br.com.gestorcobranca.identity.application.port.in.UserManagementUseCases.CreateUserCommand;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.events.debt.DebtorQualificationChanged;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.telephony.application.port.in.DialerCampaignUseCases;
import br.com.gestorcobranca.telephony.application.port.in.DialerCampaignUseCases.CreateCampaignCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fila pela situação da empresa (F2.3c-2, parte 1; docs/tecnico/desenho/collection.md §3.1): o critério só vale com a
 * qualificação disponível (base legal registrada e estados reconciliados), o caso acompanha o resumo guardado no debt
 * por evento e a fila restrita fica oculta a quem não tem a permissão de ver a situação da empresa
 * (SEG-20261209-04/-05/-06/-12).
 */
class CompanyQualificationQueueIT extends CollectionTestSupport {

    @Autowired
    CompanyQualificationUseCases qualification;
    @Autowired
    InsolvencyUseCases insolvency;
    @Autowired
    DialerCampaignUseCases dialer;

    UUID company;
    UUID caseId;

    @BeforeEach
    void setUp() {
        provision("qfila");
        company = system(() -> ingestion.upsertDebtor(new DebtorRecord("12.345.678/0001-95", "Empresa Fictícia Ltda",
                null, List.of(new ContactRecord("PHONE", "(11) 91234-5678", "MOBILE", true)))).id());
        load(creditorA, portfolioA, company, "800.00");
        caseId = activeCase(company, portfolioA).id();
    }

    @Test
    void theCaseFollowsTheQualificationOnlyWhileItIsAvailableAndTheQueueStaysHidden() {
        QueueView general = asManager(() -> queues.create(queue("GERAL", 10, creditorA, "PULL", null, Set.of())));
        QueueView alerts = asManager(() -> queues.create(companyQueue("ALERTA", Set.of("ALERT"))));
        assertThat(alerts.companyStatuses()).containsExactly("ALERT");
        drainJobs();
        assertThat(caseRow(general.id(), null, false)).isEqualTo(1);

        // base legal sem a reconciliação diária: ainda indisponível, o caso fica sem o resumo
        assertThat(asManager(() -> queues.companyCriterionAvailability())).isEqualTo("NO_LEGAL_BASIS");
        asCompliance(() -> qualification.registerLegalBasis("CREDIT_PROTECTION", null));
        assertThat(asManager(() -> queues.companyCriterionAvailability())).isEqualTo("PENDING_RECONCILIATION");
        assertThat(caseRow(general.id(), null, false)).isEqualTo(1);

        // a reconciliação diária libera: a varredura copia o resumo (empresa sem registro = não verificada)
        DebtTestHooks.companyRegistryDaily(applicationContext, tenant);
        assertThat(asManager(() -> queues.companyCriterionAvailability())).isEqualTo("AVAILABLE");
        awaitSwept("resumo copiado ao caso", () -> caseRow(general.id(), "NOT_VERIFIED", false) == 1);

        // o resumo muda no debt (insolvência = alerta): o caso vai para a fila restrita
        asSupervisor(() -> insolvency.register(new RegisterProceedingCommand(company, "JUDICIAL_RECOVERY",
                "0001234-03.2026.8.26.0100", null, LocalDate.of(2026, 3, 2), "Edital publicado")));
        awaitTrue("caso na fila restrita", () -> caseRow(alerts.id(), "ALERT", true) == 1);

        // evento repetido ou fora de ordem: o collection relê o resumo atual e não regrava o antigo
        publishAndAwait(new DebtorQualificationChanged(Ids.newId(), tenant, java.time.Instant.now(), company),
                "collection.company-qualification");
        assertThat(caseRow(alerts.id(), "ALERT", true)).isEqualTo(1);

        // quem não tem a permissão não vê a fila nem descobre que o caso está nela
        UUID unqualified = unqualifiedOperator();
        assertThat(withoutQualification(unqualified, () -> queues.list())).extracting(QueueView::id)
                .contains(general.id()).doesNotContain(alerts.id());
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> queues.get(alerts.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> queues.summary(alerts.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> queues.deactivate(alerts.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> queues.update(alerts.id(),
                queue("ALERTA", 1, creditorA, "PULL", null, Set.of())))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> queues.create(
                companyQueue("OUTRA", Set.of("PARTIAL"))))).isInstanceOf(ScopeAccessDeniedException.class);
        assertThat(withoutQualification(unqualified, () -> cases.get(caseId)).queueId()).isNull();
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> cases.search(new CaseFilter(null, null, null,
                null, alerts.id(), null, null, null), PageQuery.of(0, 10))))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(withoutQualification(unqualified, () -> work.nextCase(null))).isEmpty();
        assertThat(asSupervisor(() -> cases.get(caseId)).queueId()).isEqualTo(alerts.id());
        // quem tem a permissão lista os casos da fila restrita: uma entrada no log de acesso por consulta
        assertThat(asSupervisor(() -> cases.search(new CaseFilter(null, null, null, null, alerts.id(), null, null, null),
                PageQuery.of(0, 10))).content()).extracting(c -> c.id()).containsExactly(caseId);
        assertThat(count("select count(*) from shared.access_log where tenant_id = ? and event_type = "
                + "'SENSITIVE_DATA_VIEWED' and details ->> 'resource' = 'restricted_queue_cases' "
                + "and details ->> 'queueId' = ? and not jsonb_exists(details, 'debtorIds')", tenant,
                alerts.id().toString())).isEqualTo(1);

        // assumir pela interação ou pelo "assumir" também não: a interação fica registrada, o caso segue na fila
        withoutQualification(unqualified, () -> interactions.record(caseId, interaction("NO_ANSWER", null, null, null)));
        assertThat(asSupervisor(() -> cases.get(caseId))).satisfies(c -> {
            assertThat(c.assigneeUserId()).isNull();
            assertThat(c.queueId()).isEqualTo(alerts.id());
        });
        assertThatThrownBy(() -> withoutQualification(unqualified, () -> work.takeOver(caseId, "Atendimento")))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("case.assignee_restricted_queue");
        // o discador não atende fila pela situação da empresa (o agente pode não ter a permissão)
        assertThatThrownBy(() -> asManager(() -> dialer.create(new CreateCampaignCommand("DISC-ALERTA", null,
                alerts.id(), null)))).isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("dialer_campaign.restricted_queue");

        // nem por atribuição manual o caso chega a quem não tem a permissão
        assertThatThrownBy(() -> asSupervisor(() -> work.assign(caseId, new AssignCommand(unqualified, null,
                "Atendimento"))))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("case.assignee_restricted_queue");
        assertThat(asSupervisor(() -> work.assign(caseId, new AssignCommand(operatorX, null, "Atendimento")))
                .assigneeUserId()).isEqualTo(operatorX);

        // retirar a base legal apaga o resumo e o caso deixa a fila restrita
        asCompliance(() -> qualification.clearLegalBasis());
        awaitSwept("caso fora da fila restrita", () -> count("select count(*) from collection.collection_case "
                + "where id = ? and debtor_company_status is null and not queue_restricted", caseId) == 1);
        assertThat(count("select count(*) from collection.collection_case where id = ? and queue_id = ?", caseId,
                alerts.id())).isZero();
    }

    /** A fila que ganha o critério marca na hora os casos que já estão nela, sem esperar a varredura. */
    @Test
    void aQueueThatBecomesRestrictedHidesItsCasesAtOnce() {
        QueueView general = asManager(() -> queues.create(queue("GERAL", 10, creditorA, "PULL", null, Set.of())));
        drainJobs();
        assertThat(count("select count(*) from collection.collection_case where id = ? and queue_id = ? "
                + "and not queue_restricted", caseId, general.id())).isEqualTo(1);
        asManager(() -> queues.update(general.id(), new QueueCommand("GERAL", "Fila GERAL", null, 10, creditorA, null,
                null, null, null, null, null, null, "OLDEST_OVERDUE", "PULL", null, Set.of(), null, null, null, null,
                Set.of("NOT_VERIFIED"))));
        assertThat(count("select count(*) from collection.collection_case where id = ? and queue_id = ? "
                + "and queue_restricted", caseId, general.id())).isEqualTo(1);
        assertThat(withoutQualification(unqualifiedOperator(), () -> cases.get(caseId)).queueId()).isNull();
    }

    @Test
    void theStrategyProfileSeesTheCompanyStatus() {
        assertThat(DefaultRoles.forTenant().stream().filter(r -> r.code().equals(DefaultRoles.ESTRATEGIA)).findFirst()
                .orElseThrow().permissions()).contains(Permission.DEBTOR_QUALIFY_VIEW);
    }

    // ------------------------------------------------------------------ apoio

    /** A mudança de disponibilidade chega por evento assíncrono e vira varredura em job: drena até a condição valer. */
    private void awaitSwept(String what, java.util.function.BooleanSupplier condition) {
        awaitTrue(what, () -> {
            drainJobs();
            return condition.getAsBoolean();
        });
    }

    private long caseRow(UUID queueId, String companyStatus, boolean restricted) {
        return count("select count(*) from collection.collection_case where id = ? and queue_id = ? and "
                + "debtor_company_status is not distinct from ? and queue_restricted = ?", caseId, queueId, companyStatus,
                restricted);
    }

    private QueueCommand companyQueue(String code, Set<String> statuses) {
        return new QueueCommand(code, "Fila " + code, null, 1, creditorA, null, null, null, null, null, null, null,
                "OLDEST_OVERDUE", "PULL", null, Set.of(), null, null, "COMPANY", null, statuses);
    }

    private <T> T asCompliance(Supplier<T> action) {
        return as(Ids.newId(), DefaultRoles.COMPLIANCE, CreditorScope.ALL, action);
    }

    /** Perfil de supervisão sem a permissão de ver a situação da empresa. */
    private static Set<Permission> withoutQualificationPermissions() {
        Set<Permission> permissions = EnumSet.copyOf(DefaultRoles.forTenant().stream()
                .filter(r -> r.code().equals(DefaultRoles.SUPERVISOR)).findFirst().orElseThrow().permissions());
        permissions.remove(Permission.DEBTOR_QUALIFY_VIEW);
        return permissions;
    }

    private <T> T withoutQualification(UUID userId, Supplier<T> action) {
        return tenantExecution.callAs(new Actor(Actor.ActorType.USER, userId, tenant, Ids.newId(), "SEM_QUALIFICACAO",
                withoutQualificationPermissions(), CreditorScope.ALL), action);
    }

    /** Usuário ativo com perfil próprio (de supervisão, sem a permissão), para a distribuição e a atribuição. */
    private UUID unqualifiedOperator() {
        UUID roleId = system(() -> roles.create(new RoleCommand("SEM_QUALIFICACAO", "Sem qualificação", null,
                withoutQualificationPermissions().stream().map(Enum::name).collect(Collectors.toSet()))).id());
        UUID id = system(() -> userManagement.create(new CreateUserCommand("Operador W", "w-"
                + UUID.randomUUID().toString().substring(0, 6) + "@teste.com", null, Set.of(roleId), true,
                Set.of())).id());
        system(() -> jdbcTemplate.update("update identity.app_user set status = 'ACTIVE' where id = ?", id));
        return id;
    }
}
