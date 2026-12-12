package br.com.gestorcobranca.compliance;

import br.com.gestorcobranca.compliance.application.port.in.ContactGate;
import br.com.gestorcobranca.compliance.application.port.in.ContactGate.ContactDecision;
import br.com.gestorcobranca.compliance.application.port.in.ContactGate.ContactRequest;
import br.com.gestorcobranca.compliance.application.port.in.ContactGate.DenialReason;
import br.com.gestorcobranca.compliance.application.port.in.ContactPolicyUseCases;
import br.com.gestorcobranca.compliance.application.port.in.ContactPolicyUseCases.ChannelRuleInput;
import br.com.gestorcobranca.compliance.application.port.in.ContactPolicyUseCases.PublishPolicyCommand;
import br.com.gestorcobranca.compliance.application.port.in.ContactRestrictionUseCases;
import br.com.gestorcobranca.compliance.application.port.in.ContactRestrictionUseCases.CreateRestrictionCommand;
import br.com.gestorcobranca.compliance.application.port.in.ContactRestrictionUseCases.RestrictionFilter;
import br.com.gestorcobranca.compliance.application.port.in.ContactRestrictionUseCases.RestrictionView;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.CreditorPending;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.NoticeSearch;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.NoticeSummary;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.NoticeView;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.RegisterBatchCommand;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.RegisterNotifiedCommand;
import br.com.gestorcobranca.compliance.application.port.in.CreditorErasureNoticeUseCases.RemittanceView;
import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases;
import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases.OpenRequestCommand;
import br.com.gestorcobranca.compliance.application.port.in.DataSubjectRequestUseCases.RequestView;
import br.com.gestorcobranca.compliance.application.port.in.FileContent;
import br.com.gestorcobranca.compliance.application.port.in.LegalBasisUseCases;
import br.com.gestorcobranca.compliance.application.port.in.LegalBasisUseCases.RegisterLegalBasisCommand;
import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases;
import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases.RetentionRunItemView;
import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases.RetentionRunView;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.TitleRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort.ComponentAmounts;
import br.com.gestorcobranca.debt.application.port.in.DebtLedgerPort.PaymentApplication;
import br.com.gestorcobranca.debt.application.port.in.DebtorUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases.CreditorCommand;
import br.com.gestorcobranca.organization.application.port.in.PortfolioUseCases;
import br.com.gestorcobranca.organization.application.port.in.PortfolioUseCases.CreatePortfolioCommand;
import br.com.gestorcobranca.organization.application.port.in.ServiceContractUseCases;
import br.com.gestorcobranca.organization.application.port.in.ServiceContractUseCases.ContractTermsCommand;
import br.com.gestorcobranca.organization.application.port.in.ServiceContractUseCases.CreateContractCommand;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantAdministration.CreateTenantCommand;
import br.com.gestorcobranca.pendingwork.application.port.in.PendingWorkUseCases;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.events.compliance.ContactRestrictionChanged;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import br.com.gestorcobranca.support.TestCnpj;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Fluxos críticos do módulo compliance contra PostgreSQL real: porteiro de contato com
 * restrições, políticas e concorrência; opt-out do provedor; solicitações de titulares
 * (acesso, oposição, anonimização com títulos em aberto); retenção; escopo por credor e
 * append-only.
 */
@RecordApplicationEvents
class ComplianceModuleIT extends IntegrationTest {

    private static final String CPF = "529.982.247-25";
    private static final String PHONE = "(11) 98765-4321";
    private static final List<String> ALL_DAYS = List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY",
            "SATURDAY", "SUNDAY");

    @Autowired
    TenantExecution tenantExecution;
    @Autowired
    TenantAdministration tenantAdministration;
    @Autowired
    CreditorUseCases creditors;
    @Autowired
    ServiceContractUseCases contracts;
    @Autowired
    PortfolioUseCases portfolios;
    @Autowired
    DebtIngestionPort ingestion;
    @Autowired
    DebtLedgerPort ledger;
    @Autowired
    DebtorUseCases debtors;
    @Autowired
    ContactGate gate;
    @Autowired
    ContactRestrictionUseCases restrictions;
    @Autowired
    ContactPolicyUseCases policies;
    @Autowired
    DataSubjectRequestUseCases requests;
    @Autowired
    LegalBasisUseCases legalBases;
    @Autowired
    RetentionUseCases retention;
    @Autowired
    CreditorErasureNoticeUseCases notices;
    @Autowired
    PendingWorkUseCases pendingWork;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    ApplicationEvents applicationEvents;

    UUID tenant;
    UUID creditorA;
    UUID creditorB;
    UUID portfolioA;
    UUID portfolioB;
    UUID debtor;
    UUID titleA;

    @BeforeEach
    void setUp() {
        String slug = "comp-" + UUID.randomUUID().toString().substring(0, 8);
        tenant = tenantExecution.callInTenant(Ids.newId(), "test.setup", () -> tenantAdministration
                .createTenant(new CreateTenantCommand(slug, "Assessoria Ltda", "Assessoria", TestCnpj.next())).id());
        creditorA = system(() -> creditors.create(new CreditorCommand("Banco A S.A.", "Banco A", "11.222.333/0001-81", null, null)).id());
        creditorB = system(() -> creditors.create(new CreditorCommand("Loja B S.A.", "Loja B", "45.997.418/0001-53", null, null)).id());
        portfolioA = portfolio(creditorA, "A-01");
        portfolioB = portfolio(creditorB, "B-01");
        debtor = system(() -> ingestion.upsertDebtor(new DebtorRecord(CPF, "Maria Silva", LocalDate.of(1985, 3, 15),
                List.of(new ContactRecord("PHONE", PHONE, "MOBILE", true),
                        new ContactRecord("EMAIL", "maria@exemplo.com", null, false)), null)).id());
        titleA = title(creditorA, portfolioA, debtor, "A-1", "100.00");
        // janela de dia inteiro em todos os dias: os testes não dependem do horário em que rodam
        publishTenantPolicy(null);
    }

    private UUID portfolio(UUID creditorId, String code) {
        return system(() -> {
            UUID contract = contracts.create(new CreateContractCommand(creditorId, "CT-" + code,
                    new ContractTermsCommand(LocalDate.of(2026, 1, 1), null, null, 10, null))).id();
            return portfolios.create(new CreatePortfolioCommand(creditorId, contract, code, "Carteira " + code, null,
                    LocalDate.of(2026, 1, 1), null)).id();
        });
    }

    private UUID title(UUID creditorId, UUID portfolioId, UUID debtorId, String externalId, String principal) {
        return system(() -> ingestion.upsertTitle(new TitleRecord(creditorId, portfolioId, debtorId, externalId, null, 1,
                LocalDate.of(2026, 3, 10), new BigDecimal(principal), null, null), Ids.newId()).id());
    }

    private void publishTenantPolicy(Integer whatsappPerDay) {
        system(() -> policies.publish(new PublishPolicyCommand(null, null, "teste", List.of(
                new ChannelRuleInput("WHATSAPP", LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, ALL_DAYS, whatsappPerDay, null,
                        null, false),
                new ChannelRuleInput("PHONE", LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, ALL_DAYS, null, null, null, false),
                new ChannelRuleInput("EMAIL", LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, ALL_DAYS, null, null, null, false)))));
    }

    private <T> T system(Supplier<T> action) {
        return tenantExecution.callInTenant(tenant, "test", action);
    }

    private <T> T asUserOf(UUID creditorId, Supplier<T> action) {
        Actor user = new Actor(Actor.ActorType.USER, Ids.newId(), tenant, Ids.newId(), "operador",
                EnumSet.of(Permission.DEBTOR_VIEW, Permission.CASE_WORK, Permission.CONTACT_RESTRICTION_MANAGE,
                        Permission.DATA_SUBJECT_REQUEST_MANAGE),
                CreditorScope.of(List.of(creditorId)));
        return tenantExecution.callAs(user, action);
    }

    private ContactDecision evaluate(UUID creditorId, String channel, String contactValue) {
        return system(() -> gate.evaluate(ContactRequest.of(debtor, creditorId, channel, contactValue, null, "OPERATOR")));
    }

    private CreateRestrictionCommand restriction(UUID creditorId, String channel, String type) {
        return new CreateRestrictionCommand(debtor, creditorId, channel, type, null, null, "Pedido registrado", "OPERATOR",
                null, null);
    }

    private long count(String sql, Object... args) {
        return system(() -> jdbcTemplate.queryForObject(sql, Long.class, args));
    }

    private static String read(FileContent file) {
        try (InputStream in = file.content()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ restrições e porteiro

    @Test
    void restrictionDeniesAndRevocationAllowsAgain() {
        assertThat(evaluate(creditorA, "WHATSAPP", null).allowed()).isTrue();

        RestrictionView created = system(() -> restrictions.create(restriction(null, null, "LEGAL_BLOCK")));
        ContactDecision denied = evaluate(creditorA, "WHATSAPP", null);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.reasons()).containsExactly(DenialReason.RESTRICTED_DEBTOR);
        assertThat(denied.nextAllowedAt()).isNull();

        system(() -> restrictions.revoke(created.id(), "Decisão judicial revogada"));
        assertThat(evaluate(creditorA, "WHATSAPP", null).allowed()).isTrue();

        assertThat(applicationEvents.stream(ContactRestrictionChanged.class)
                .filter(e -> e.restrictionId().equals(created.id())))
                .extracting(ContactRestrictionChanged::restricted).containsExactly(true, false);
        assertThat(count("select count(*) from shared.business_event where event_type = 'contact.restricted' and reference_id = ?",
                created.id())).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where entity_id = ? and action like 'contact_restriction.%'",
                created.id())).isEqualTo(2);
    }

    @Test
    void channelAndCreditorScopedRestrictionsOnlyAffectTheirScope() {
        system(() -> restrictions.create(restriction(creditorA, "EMAIL", "CREDITOR_REQUEST")));
        assertThat(evaluate(creditorA, "EMAIL", null).reasons()).containsExactly(DenialReason.RESTRICTED_CHANNEL);
        assertThat(evaluate(creditorA, "WHATSAPP", null).allowed()).isTrue();
        UUID titleB = title(creditorB, portfolioB, debtor, "B-1", "50.00");
        assertThat(titleB).isNotNull();
        assertThat(evaluate(creditorB, "EMAIL", null).allowed()).isTrue();
    }

    @Test
    void optOutFromProviderBlocksThatNumberAndIsIdempotent() {
        RestrictionView optOut = system(() -> restrictions.registerOptOutFromChannel(null, "WHATSAPP", "+55 11 98765-4321",
                "SAIR"));
        assertThat(optOut.type()).isEqualTo("OPT_OUT");
        assertThat(optOut.contactMasked()).isEqualTo("(11) *****-4321");
        assertThat(optOut.debtorId()).isNull();

        ContactDecision denied = evaluate(creditorA, "WHATSAPP", PHONE);
        assertThat(denied.reasons()).containsExactly(DenialReason.RESTRICTED_CONTACT_VALUE);
        // outro canal com o mesmo número e o mesmo canal sem informar o número continuam permitidos
        assertThat(evaluate(creditorA, "PHONE", PHONE).allowed()).isTrue();
        assertThat(evaluate(creditorA, "WHATSAPP", null).allowed()).isTrue();

        RestrictionView repeated = system(() -> restrictions.registerOptOutFromChannel(debtor, "WHATSAPP", PHONE, "PARAR"));
        assertThat(repeated.id()).isEqualTo(optOut.id());
        assertThat(count("select count(*) from compliance.contact_restriction where type = 'OPT_OUT'")).isEqualTo(1);
        assertThat(count("select count(*) from shared.business_event where event_type = 'contact.opt_out'")).isEqualTo(1);

        // o número nunca é gravado em claro
        String stored = system(() -> jdbcTemplate.queryForObject(
                "select contact_value_hash from compliance.contact_restriction where id = ?", String.class, optOut.id()));
        assertThat(stored).hasSize(64).doesNotContain("98765");
    }

    @Test
    void concurrentAuthorizationsNeverExceedTheDailyLimit() throws Exception {
        publishTenantPolicy(3);
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ContactDecision>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                UUID reference = Ids.newId();
                results.add(pool.submit(() -> {
                    start.await();
                    return system(() -> gate.authorizeAndRecord(new ContactRequest(debtor, creditorA, "WHATSAPP", null,
                            null, "CAMPAIGN", "message", reference)));
                }));
            }
            start.countDown();
            int allowed = 0;
            for (Future<ContactDecision> result : results) {
                ContactDecision decision = result.get(30, TimeUnit.SECONDS);
                if (decision.allowed()) {
                    allowed++;
                    assertThat(decision.attemptId()).isNotNull();
                } else {
                    assertThat(decision.reasons()).containsExactly(DenialReason.DAILY_LIMIT);
                    assertThat(decision.attemptId()).isNull();
                }
            }
            assertThat(allowed).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from compliance.contact_attempt where debtor_id = ?", debtor)).isEqualTo(3);
        assertThat(count("select count(*) from shared.business_event where event_type = 'contact.denied'")).isEqualTo(7);
        // evaluate só consulta: não registra tentativa
        assertThat(evaluate(creditorA, "WHATSAPP", null).reasons()).containsExactly(DenialReason.DAILY_LIMIT);
        assertThat(count("select count(*) from compliance.contact_attempt where debtor_id = ?", debtor)).isEqualTo(3);
    }

    @Test
    void contactAttemptsAreAppendOnly() {
        system(() -> gate.authorizeAndRecord(ContactRequest.of(debtor, creditorA, "PHONE", null, null, "OPERATOR")));
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("update compliance.contact_attempt set origin = 'SYSTEM'")))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("delete from compliance.contact_attempt")))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("update compliance.contact_policy set notes = 'x'")))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void creditorScopeIsEnforced() {
        UUID onlyB = system(() -> {
            UUID id = ingestion.upsertDebtor(new DebtorRecord("11144477735", "João", null, List.of(), null)).id();
            ingestion.upsertTitle(new TitleRecord(creditorB, portfolioB, id, "B-9", null, 1, LocalDate.of(2026, 3, 10),
                    new BigDecimal("10.00"), null, null), Ids.newId());
            return id;
        });
        system(() -> restrictions.create(new CreateRestrictionCommand(onlyB, creditorB, null, "LEGAL_BLOCK", null, null,
                "Ordem judicial", "LEGAL", null, null)));

        // comandos fora do escopo: 403; restrição para todos os credores exige escopo total
        assertThatThrownBy(() -> asUserOf(creditorA, () -> restrictions.create(restriction(creditorB, null, "LEGAL_BLOCK"))))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asUserOf(creditorA, () -> restrictions.create(restriction(null, null, "LEGAL_BLOCK"))))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asUserOf(creditorA, () -> gate.evaluate(ContactRequest.of(debtor, creditorB, "EMAIL", null,
                null, "OPERATOR")))).isInstanceOf(ScopeAccessDeniedException.class);
        // devedor só do credor B é invisível ao usuário do credor A
        assertThatThrownBy(() -> asUserOf(creditorA, () -> restrictions.search(new RestrictionFilter(onlyB, null, null,
                null, null), PageQuery.of(0, 10)))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> asUserOf(creditorA, () -> requests.open(new OpenRequestCommand("ACCESS", "EMAIL", "Maria",
                CPF, null, null, null)))).isInstanceOf(ScopeAccessDeniedException.class);

        RestrictionView own = asUserOf(creditorA, () -> restrictions.create(restriction(creditorA, "PHONE", "CREDITOR_REQUEST")));
        assertThat(asUserOf(creditorA, () -> restrictions.search(new RestrictionFilter(debtor, null, null, null, null),
                PageQuery.of(0, 10)).content())).extracting(RestrictionView::id).containsExactly(own.id());
        assertThat(asUserOf(creditorA, () -> gate.evaluate(ContactRequest.of(debtor, creditorA, "PHONE", null, null,
                "OPERATOR"))).reasons()).containsExactly(DenialReason.RESTRICTED_CHANNEL);
    }

    // ------------------------------------------------------------------ solicitações de titulares

    private RequestView openAndStart(String type) {
        return system(() -> {
            RequestView opened = requests.open(new OpenRequestCommand(type, "EMAIL", "Maria Silva", CPF, "maria@exemplo.com",
                    "Pedido do titular", null));
            requests.verifyIdentity(opened.id(), null);
            return requests.start(opened.id(), null);
        });
    }

    @Test
    void accessRequestGeneratesExportFileAndAccessEvent() {
        RequestView started = openAndStart("ACCESS");
        assertThat(started.debtorId()).isEqualTo(debtor);
        assertThat(started.maskedDocument()).isEqualTo("***.982.247-**");
        assertThat(started.dueAt()).isAfter(started.receivedAt().plusSeconds(14L * 86400));

        RequestView executed = system(() -> requests.execute(started.id()));
        assertThat(executed.hasResultFile()).isTrue();
        assertThat(executed.resultSha256()).hasSize(64);
        String content = system(() -> read(requests.openResult(started.id())));
        assertThat(content).contains("529.982.247-25", "+5511987654321", "maria@exemplo.com", "Banco A S.A.");

        assertThat(count("select count(*) from shared.access_log where event_type = 'DATA_EXPORTED' and details->>'requestId' = ?",
                started.id().toString())).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'FILE_DOWNLOADED'")).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED'")).isEqualTo(3);

        RequestView completed = system(() -> requests.complete(started.id(), "Arquivo entregue ao titular por e-mail", null));
        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(count("select count(*) from shared.business_event where event_type = 'data_subject_request.completed'"))
                .isEqualTo(1);
        // dados do requerente gravados criptografados
        String storedName = system(() -> jdbcTemplate.queryForObject(
                "select requester_name_encrypted from compliance.data_subject_request where id = ?", String.class,
                started.id()));
        assertThat(storedName).startsWith("k1v2:").doesNotContain("Maria");
    }

    @Test
    void exportFileIsDownloadedOnlyWithAccessToAllCreditors() {
        // titular com títulos nos credores A e B: o arquivo traz os dois, sem máscara
        title(creditorB, portfolioB, debtor, "B-7", "50.00");
        RequestView started = openAndStart("ACCESS");
        system(() -> requests.execute(started.id()));

        // usuário que enxerga o titular só pelo credor A não baixa o arquivo (vazaria o credor B)
        assertThat(asUserOf(creditorA, () -> requests.get(started.id())).hasResultFile()).isTrue();
        assertThatThrownBy(() -> asUserOf(creditorA, () -> requests.openResult(started.id())))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThat(count("""
                select count(*) from shared.access_log where event_type = 'SCOPE_DENIED'
                 and details->>'resource' = 'data_subject_request' and details->>'scope' = 'all_creditors'""")).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'FILE_DOWNLOADED'")).isZero();

        // com todos os credores, baixa normalmente
        assertThat(system(() -> read(requests.openResult(started.id())))).contains("Banco A S.A.", "Loja B S.A.");
        assertThat(count("select count(*) from shared.access_log where event_type = 'FILE_DOWNLOADED'")).isEqualTo(1);
    }

    @Test
    void oppositionCreatesDebtorRequestRestriction() {
        RequestView started = openAndStart("OPPOSITION");
        system(() -> requests.execute(started.id()));
        ContactDecision decision = evaluate(creditorA, "EMAIL", null);
        assertThat(decision.reasons()).containsExactly(DenialReason.RESTRICTED_DEBTOR);
        List<RestrictionView> found = system(() -> restrictions.search(new RestrictionFilter(debtor, null, "DEBTOR_REQUEST",
                "ACTIVE", null), PageQuery.of(0, 10)).content());
        assertThat(found).singleElement().satisfies(r -> {
            assertThat(r.originRequestId()).isEqualTo(started.id());
            assertThat(r.source()).isEqualTo("DEBTOR");
            assertThat(r.creditorId()).isNull();
        });
        assertThatThrownBy(() -> system(() -> requests.execute(started.id())))
                .hasFieldOrPropertyWithValue("code", "dsr.already_executed");
    }

    @Test
    void anonymizationRequestIsRejectedWithOpenTitlesAndExecutedAfterSettlement() {
        RequestView first = openAndStart("ANONYMIZATION");
        RequestView rejected = system(() -> requests.execute(first.id()));
        assertThat(rejected.status()).isEqualTo("REJECTED");
        assertThat(rejected.responseSummary()).contains("1 título(s) em cobrança");
        assertThat(system(() -> debtors.get(debtor)).status()).isEqualTo("ACTIVE");
        assertThat(count("select count(*) from shared.audit_event where entity_id = ? and action = 'data_subject_request.rejected'",
                first.id())).isEqualTo(1);

        system(() -> ledger.applyPayment(new PaymentApplication(titleA, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("100.00")), Instant.now())));
        RequestView second = openAndStart("ANONYMIZATION");
        RequestView executed = system(() -> requests.execute(second.id()));
        assertThat(executed.executedAt()).isNotNull();
        assertThat(system(() -> debtors.get(debtor)).status()).isEqualTo("ANONYMIZED");
        assertThat(system(() -> requests.complete(second.id(), "Dados eliminados", null)).status()).isEqualTo("COMPLETED");

        // devedor anonimizado não pode mais ser contatado
        assertThat(evaluate(creditorA, "PHONE", null).reasons()).containsExactly(DenialReason.DEBTOR_ANONYMIZED);
    }

    /** SEG-20261124-D01h (decisões 1478–1481): a anonimização abre um aviso por credor com títulos do titular. */
    @Test
    void anonymizationOpensOneCreditorNoticePerCreditorWithTitlesAndRecordsTheNotice() {
        // título do credor B com o CPF do titular embutido na referência: o aviso nunca o mostra em claro
        UUID titleB = title(creditorB, portfolioB, debtor, "B-52998224725", "30.00");
        system(() -> ledger.applyPayment(new PaymentApplication(titleA, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("100.00")), Instant.now())));
        system(() -> ledger.applyPayment(new PaymentApplication(titleB, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("30.00")), Instant.now())));
        RequestView request = openAndStart("ANONYMIZATION");
        system(() -> requests.execute(request.id()));

        List<NoticeSummary> opened = system(() -> notices.search(new NoticeSearch("PENDING", null, request.id()),
                PageQuery.of(0, 10)).content());
        assertThat(opened).extracting(NoticeSummary::creditorId, NoticeSummary::creditorName, NoticeSummary::origin)
                .containsExactlyInAnyOrder(tuple(creditorA, "Banco A", "DATA_SUBJECT_REQUEST"),
                        tuple(creditorB, "Loja B", "DATA_SUBJECT_REQUEST"));
        UUID noticeB = opened.stream().filter(n -> n.creditorId().equals(creditorB)).findFirst().orElseThrow().id();
        NoticeView view = system(() -> notices.get(noticeB));
        assertThat(view.items()).singleElement().satisfies(i -> {
            assertThat(i.reference()).startsWith("B-").contains("*").doesNotContain("52998224725");
            assertThat(i.portfolioName()).isEqualTo("Carteira B-01");
            assertThat(i.installmentNumber()).isEqualTo(1);
        });
        assertThat(view.message()).contains("Loja B", "Carteira B-01", view.items().getFirst().reference(),
                        "art. 18, § 6º")
                .doesNotContain("Maria", "52998224725", "529.982.247-25", "maria@exemplo.com", "98765");
        // a trilha e o evento de negócio não carregam a referência
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_erasure_notice.opened' "
                + "and tenant_id = ?", tenant)).isEqualTo(2);
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? and action like "
                + "'creditor_erasure_notice.%' and cast(after_state as text) || cast(metadata as text) like '%98224%'",
                tenant)).isZero();
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_erasure_notice.opened' "
                + "and tenant_id = ?", tenant)).isEqualTo(2);

        // só quem atende titulares, com todos os credores
        assertThatThrownBy(() -> asUserOf(creditorA, () -> notices.get(noticeB)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asUserOf(creditorA, () -> notices.search(new NoticeSearch(null, null, null),
                PageQuery.of(0, 10)))).isInstanceOf(ScopeAccessDeniedException.class);

        // registro do aviso: data futura ou anterior à anonimização recusada; uma vez só
        assertThatThrownBy(() -> system(() -> notices.registerNotified(noticeB, new RegisterNotifiedCommand(
                Instant.now().plusSeconds(3600), "EMAIL"))))
                .hasFieldOrPropertyWithValue("code", "creditor_erasure_notice.notified_at_future");
        assertThatThrownBy(() -> system(() -> notices.registerNotified(noticeB, new RegisterNotifiedCommand(
                view.erasedAt().minusSeconds(60), "EMAIL"))))
                .hasFieldOrPropertyWithValue("code", "creditor_erasure_notice.notified_at_before_erasure");
        assertThatThrownBy(() -> system(() -> notices.registerNotified(noticeB, new RegisterNotifiedCommand(
                Instant.now(), "FAX")))).hasFieldOrPropertyWithValue("code", "creditor_erasure_notice.channel_invalid");
        NoticeView notified = system(() -> notices.registerNotified(noticeB, new RegisterNotifiedCommand(Instant.now(),
                "EMAIL")));
        assertThat(notified.status()).isEqualTo("NOTIFIED");
        assertThat(notified.notifiedChannel()).isEqualTo("EMAIL");
        assertThat(notified.registeredAt()).isNotNull();
        assertThatThrownBy(() -> system(() -> notices.registerNotified(noticeB, new RegisterNotifiedCommand(
                Instant.now(), "PHONE")))).hasFieldOrPropertyWithValue("code", "creditor_erasure_notice.already_notified");
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_erasure_notice.notified' "
                + "and entity_id = ?", noticeB)).isEqualTo(1);
        assertThat(system(() -> notices.search(new NoticeSearch("PENDING", null, null), PageQuery.of(0, 10)).content()))
                .extracting(NoticeSummary::creditorId).containsExactly(creditorA);

        // itens append-only; o aviso não se apaga nem troca de titular
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update(
                "update compliance.creditor_erasure_notice_item set reference = 'x'"))).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("delete from compliance.creditor_erasure_notice")))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update(
                "update compliance.creditor_erasure_notice set debtor_id = debtor_id"))).isInstanceOf(DataAccessException.class);

        // outra assessoria não vê nem grava nada do aviso (RLS do aviso e política própria do item)
        UUID otherTenant = tenantExecution.callInTenant(Ids.newId(), "test.setup", () -> tenantAdministration
                .createTenant(new CreateTenantCommand("comp-x" + UUID.randomUUID().toString().substring(0, 6),
                        "Outra Ltda", "Outra", TestCnpj.next())).id());
        assertThatThrownBy(() -> tenantExecution.callInTenant(otherTenant, "test", () -> notices.get(noticeB)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(tenantExecution.callInTenant(otherTenant, "test", () -> notices.search(new NoticeSearch(null, null,
                null), PageQuery.of(0, 10)).content())).isEmpty();
        assertThat(tenantExecution.callInTenant(otherTenant, "test", () -> jdbcTemplate.queryForObject(
                "select count(*) from compliance.creditor_erasure_notice_item", Long.class))).isZero();
        assertThatThrownBy(() -> tenantExecution.callInTenant(otherTenant, "test", () -> jdbcTemplate.update(
                "insert into compliance.creditor_erasure_notice_item (notice_id, position, portfolio_id, reference) "
                        + "values (?, 9, ?, 'x')", noticeB, portfolioB))).isInstanceOf(DataAccessException.class);
    }

    @Test
    void creditorNoticesRequireDataSubjectPermissionAndValidFilters() {
        Actor withoutPermission = new Actor(Actor.ActorType.USER, Ids.newId(), tenant, Ids.newId(), "operador",
                EnumSet.of(Permission.DEBTOR_VIEW, Permission.CASE_WORK), CreditorScope.ALL);
        assertThatThrownBy(() -> tenantExecution.callAs(withoutPermission, () -> notices.search(
                new NoticeSearch(null, null, null), PageQuery.of(0, 10)))).isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> tenantExecution.callAs(withoutPermission, () -> notices.registerNotified(Ids.newId(),
                new RegisterNotifiedCommand(Instant.now(), "EMAIL")))).isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> system(() -> notices.search(new NoticeSearch("SENT", null, null), PageQuery.of(0, 10))))
                .hasFieldOrPropertyWithValue("code", "creditor_erasure_notice.status_invalid");
        assertThatThrownBy(() -> system(() -> notices.get(Ids.newId()))).isInstanceOf(ResourceNotFoundException.class);
    }

    /** Decisão 1481: aviso que não pode ser aberto desfaz a anonimização (nada fica pela metade). */
    @Test
    void failingToOpenTheCreditorNoticeUndoesTheAnonymization() {
        system(() -> ledger.applyPayment(new PaymentApplication(titleA, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("100.00")), Instant.now())));
        // aviso conflitante do mesmo par devedor × credor (uk): o portão falha depois de anonimizar no debt
        system(() -> jdbcTemplate.update("insert into compliance.creditor_erasure_notice (id, tenant_id, version, "
                + "created_at, updated_at, debtor_id, creditor_id, origin, origin_id, erased_at, status) "
                + "values (?, ?, 0, now(), now(), ?, ?, 'RETENTION', ?, now(), 'PENDING')", Ids.newId(), tenant, debtor,
                creditorA, Ids.newId()));
        RequestView request = openAndStart("ANONYMIZATION");
        assertThatThrownBy(() -> system(() -> requests.execute(request.id()))).isInstanceOf(DataAccessException.class);
        assertThat(system(() -> debtors.get(debtor)).status()).isEqualTo("ACTIVE");
        assertThat(count("select count(*) from shared.audit_event where entity_id = ? and action = 'debtor.anonymized'",
                debtor)).isZero();
        assertThat(system(() -> requests.get(request.id())).executedAt()).isNull();
    }

    /** Decisão 1484: remessa por credor, registro em lote e pendência da equipe de atendimento a titulares. */
    @Test
    void remittanceGroupsPendingNoticesOfACreditorAndRegistersThemAtOnce() {
        UUID joao = system(() -> ingestion.upsertDebtor(new DebtorRecord("11144477735", "João", null, List.of(), null)).id());
        UUID titleJ = title(creditorA, portfolioA, joao, "A-2", "40.00");
        UUID titleB = title(creditorB, portfolioB, debtor, "B-9", "30.00");
        for (UUID t : List.of(titleA, titleJ, titleB)) {
            BigDecimal amount = t.equals(titleA) ? new BigDecimal("100.00") : t.equals(titleJ) ? new BigDecimal("40.00")
                    : new BigDecimal("30.00");
            system(() -> ledger.applyPayment(new PaymentApplication(t, Ids.newId(), ComponentAmounts.principalOnly(amount),
                    Instant.now())));
        }
        // duas execuções: as eliminações ficam em instantes diferentes (para o registro falhar no meio do lote)
        ageDebtor(joao, "40 months");
        system(() -> retention.configure("DEBTOR_INACTIVE", 24, true));
        assertThat(system(() -> retention.run("DEBTOR_INACTIVE", false)).processedCount()).isEqualTo(1);
        ageDebtor(debtor, "40 months");
        assertThat(system(() -> retention.run("DEBTOR_INACTIVE", false)).processedCount()).isEqualTo(1);

        assertThat(system(() -> notices.pendingByCreditor()))
                .extracting(CreditorPending::creditorId, CreditorPending::creditorName, CreditorPending::pending)
                .containsExactlyInAnyOrder(tuple(creditorA, "Banco A", 2L), tuple(creditorB, "Loja B", 1L));
        RemittanceView remittance = system(() -> notices.remittance(creditorA));
        assertThat(remittance.noticeIds()).hasSize(2);
        assertThat(remittance.titles()).isEqualTo(2);
        assertThat(remittance.pendingTotal()).isEqualTo(2);
        assertThat(remittance.message()).contains("Banco A", "2 titulares", "Titular 1", "Titular 2", "A-1", "A-2")
                .doesNotContain("Maria", "João", "B-9");

        // só quem atende titulares com todos os credores; outra assessoria não vê nem grava nada
        assertThatThrownBy(() -> asUserOf(creditorA, () -> notices.remittance(creditorA)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asUserOf(creditorA, () -> notices.pendingByCreditor()))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asUserOf(creditorA, () -> notices.registerNotifiedBatch(new RegisterBatchCommand(
                remittance.noticeIds(), Instant.now(), "EMAIL")))).isInstanceOf(ScopeAccessDeniedException.class);
        UUID otherTenant = tenantExecution.callInTenant(Ids.newId(), "test.setup", () -> tenantAdministration
                .createTenant(new CreateTenantCommand("comp-y" + UUID.randomUUID().toString().substring(0, 6),
                        "Outra Ltda", "Outra", TestCnpj.next())).id());
        assertThat(tenantExecution.callInTenant(otherTenant, "test", () -> notices.pendingByCreditor())).isEmpty();
        assertThatThrownBy(() -> tenantExecution.callInTenant(otherTenant, "test", () -> notices.remittance(creditorA)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> tenantExecution.callInTenant(otherTenant, "test", () -> notices.registerNotifiedBatch(
                new RegisterBatchCommand(remittance.noticeIds(), Instant.now(), "EMAIL"))))
                .isInstanceOf(ResourceNotFoundException.class);

        // remessa é de um credor só; nada é gravado se misturar
        UUID noticeB = system(() -> notices.search(new NoticeSearch("PENDING", creditorB, null), PageQuery.of(0, 10))
                .content()).getFirst().id();
        List<UUID> mixed = new ArrayList<>(remittance.noticeIds());
        mixed.add(noticeB);
        assertThatThrownBy(() -> system(() -> notices.registerNotifiedBatch(new RegisterBatchCommand(mixed,
                Instant.now(), "EMAIL")))).hasFieldOrPropertyWithValue("code",
                "creditor_erasure_notice.batch_mixed_creditors");
        assertThat(count("select count(*) from compliance.creditor_erasure_notice where status = 'NOTIFIED' "
                + "and tenant_id = ?", tenant)).isZero();

        // falha no meio do lote (aviso anterior à eliminação mais recente): nada é gravado
        List<Instant> erased = remittance.noticeIds().stream().map(id -> system(() -> notices.get(id)).erasedAt())
                .sorted().toList();
        assertThat(erased.getFirst()).isBefore(erased.getLast());
        Instant between = erased.getFirst().plusNanos(java.time.Duration.between(erased.getFirst(), erased.getLast())
                .toNanos() / 2);
        assertThatThrownBy(() -> system(() -> notices.registerNotifiedBatch(new RegisterBatchCommand(
                remittance.noticeIds(), between, "EMAIL")))).hasFieldOrPropertyWithValue("code",
                "creditor_erasure_notice.notified_at_before_erasure");
        assertThat(count("select count(*) from compliance.creditor_erasure_notice where status = 'NOTIFIED' "
                + "and tenant_id = ?", tenant)).isZero();
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_erasure_notice.notified' "
                + "and tenant_id = ?", tenant)).isZero();

        assertThat(system(() -> notices.registerNotifiedBatch(new RegisterBatchCommand(remittance.noticeIds(),
                Instant.now(), "EMAIL")))).hasSize(2).allSatisfy(n -> assertThat(n.status()).isEqualTo("NOTIFIED"));
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_erasure_notice.notified' "
                + "and tenant_id = ? and metadata->>'batch' = '2'", tenant)).isEqualTo(2);
        assertThatThrownBy(() -> system(() -> notices.registerNotifiedBatch(new RegisterBatchCommand(
                remittance.noticeIds(), Instant.now(), "EMAIL")))).hasFieldOrPropertyWithValue("code",
                "creditor_erasure_notice.already_notified");
        RemittanceView empty = system(() -> notices.remittance(creditorA));
        assertThat(empty.noticeIds()).isEmpty();
        assertThat(empty.message()).isNull();

        // pendência: só o aviso do credor B continua, para quem atende titulares com todos os credores
        Actor attendant = new Actor(Actor.ActorType.USER, Ids.newId(), tenant, Ids.newId(), "atendente",
                EnumSet.of(Permission.DATA_SUBJECT_REQUEST_MANAGE), CreditorScope.ALL);
        assertThat(tenantExecution.callAs(attendant, () -> pendingWork.mine()).items())
                .filteredOn(i -> i.type().equals("compliance.creditor_erasure_notices")).singleElement()
                .satisfies(i -> {
                    assertThat(i.count()).isEqualTo(1);
                    assertThat(i.route()).isEqualTo("/compliance/avisos-credores/" + noticeB);
                });
        assertThat(asUserOf(creditorA, () -> pendingWork.mine()).items())
                .noneSatisfy(i -> assertThat(i.type()).isEqualTo("compliance.creditor_erasure_notices"));
    }

    @Test
    void retentionAnonymizationAlsoOpensTheCreditorNotice() {
        system(() -> ledger.applyPayment(new PaymentApplication(titleA, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("100.00")), Instant.now())));
        ageDebtor(debtor, "40 months");
        system(() -> retention.configure("DEBTOR_INACTIVE", 24, true));
        RetentionRunView run = system(() -> retention.run("DEBTOR_INACTIVE", false));
        assertThat(run.processedCount()).isEqualTo(1);
        assertThat(system(() -> notices.search(new NoticeSearch(null, null, run.id()), PageQuery.of(0, 10)).content()))
                .singleElement().satisfies(n -> {
                    assertThat(n.creditorId()).isEqualTo(creditorA);
                    assertThat(n.origin()).isEqualTo("RETENTION");
                    assertThat(n.debtorId()).isEqualTo(debtor);
                });
    }

    @Test
    void identityMustMatchTheRequesterDocument() {
        UUID other = system(() -> ingestion.upsertDebtor(new DebtorRecord("11144477735", "João", null, List.of(), null)).id());
        RequestView opened = system(() -> requests.open(new OpenRequestCommand("ACCESS", "PORTAL", "Maria", CPF, null, null,
                null)));
        assertThatThrownBy(() -> system(() -> requests.verifyIdentity(opened.id(), other)))
                .hasFieldOrPropertyWithValue("code", "dsr.document_mismatch");
        assertThatThrownBy(() -> system(() -> requests.start(opened.id(), null)))
                .hasFieldOrPropertyWithValue("code", "dsr.invalid_transition");
    }

    // ------------------------------------------------------------------ retenção

    private void ageDebtor(UUID debtorId, String interval) {
        system(() -> {
            jdbcTemplate.update("update debt.debtor set created_at = now() - cast(? as interval) where id = ?", interval,
                    debtorId);
            return jdbcTemplate.update("update debt.debt_title set updated_at = now() - cast(? as interval) where debtor_id = ?",
                    interval, debtorId);
        });
    }

    @Test
    void retentionDryRunReportsAndRealRunAnonymizesRespectingLegalBasis() {
        // devedor com título em aberto: nunca é candidato
        ageDebtor(debtor, "40 months");
        // inativo sem títulos há 3 anos
        UUID inactive = system(() -> ingestion.upsertDebtor(new DebtorRecord("11144477735", "João", null, List.of(), null)).id());
        ageDebtor(inactive, "36 months");
        // inativo com título quitado do credor B, cuja base legal exige 10 anos
        UUID retained = system(() -> ingestion.upsertDebtor(new DebtorRecord("39053344705", "Ana", null, List.of(), null)).id());
        UUID titleB = title(creditorB, portfolioB, retained, "B-2", "20.00");
        system(() -> ledger.applyPayment(new PaymentApplication(titleB, Ids.newId(),
                ComponentAmounts.principalOnly(new BigDecimal("20.00")), Instant.now())));
        ageDebtor(retained, "30 months");
        system(() -> legalBases.register(new RegisterLegalBasisCommand(creditorB, null, "EXERCICIO_REGULAR_DIREITOS", null,
                "Contrato 2026/01", LocalDate.of(2020, 1, 1), null, "Dra. Jurídica", 120, null)));

        // sem política, todas as categorias aparecem para configurar (a tela não fica sem ponto de partida): as
        // antigas (em meses) sem prazo e sem descarte; as do portal e do scoring (em dias) com o padrão do sistema, ativas
        List<RetentionUseCases.RetentionPolicyView> initial = system(() -> retention.listPolicies());
        assertThat(initial).allSatisfy(p -> {
            assertThat(p.configured()).isFalse();
            assertThat(p.retentionAmount()).isNull();
        }).extracting(RetentionUseCases.RetentionPolicyView::category)
                .containsExactly("DEBTOR_INACTIVE", "IMPORT_FILES", "MESSAGE_CONTENT", "CALL_RECORDINGS",
                        "PORTAL_ACCESS_CHALLENGES", "PORTAL_ACCESS_THROTTLES", "PORTAL_SESSION_CLIENT_DATA",
                        "SCORING_CASE_FACTS", "SCORING_FEATURE_SNAPSHOTS", "SCORING_CONTACT_FACTS",
                        "CREDITOR_REQUESTS");
        assertThat(initial).filteredOn(p -> p.unit().equals("MONTHS")).hasSize(4).allSatisfy(p -> {
            assertThat(p.defaultAmount()).isNull();
            assertThat(p.enabled()).isFalse();
        });
        assertThat(initial).filteredOn(p -> p.unit().equals("DAYS"))
                .extracting(RetentionUseCases.RetentionPolicyView::category,
                        RetentionUseCases.RetentionPolicyView::defaultAmount,
                        RetentionUseCases.RetentionPolicyView::minAmount,
                        RetentionUseCases.RetentionPolicyView::enabled)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("PORTAL_ACCESS_CHALLENGES", 30, 1, true),
                        org.assertj.core.groups.Tuple.tuple("PORTAL_ACCESS_THROTTLES", 30, 7, true),
                        org.assertj.core.groups.Tuple.tuple("PORTAL_SESSION_CLIENT_DATA", 365, 30, true),
                        org.assertj.core.groups.Tuple.tuple("SCORING_CASE_FACTS", 1095, 730, true),
                        org.assertj.core.groups.Tuple.tuple("SCORING_FEATURE_SNAPSHOTS", 730, 365, true),
                        org.assertj.core.groups.Tuple.tuple("SCORING_CONTACT_FACTS", 1095, 730, true),
                        org.assertj.core.groups.Tuple.tuple("CREDITOR_REQUESTS", 1825, 365, true));
        // categoria sem padrão e sem política habilitada: nada a descartar
        assertThat(system(() -> retention.retentionFor("IMPORT_FILES"))).isEmpty();
        system(() -> retention.configure("DEBTOR_INACTIVE", 24, false));
        assertThat(system(() -> retention.listPolicies())).filteredOn(p -> p.category().equals("DEBTOR_INACTIVE"))
                .singleElement().satisfies(p -> {
                    assertThat(p.configured()).isTrue();
                    assertThat(p.retentionAmount()).isEqualTo(24);
                    assertThat(p.unit()).isEqualTo("MONTHS");
                });
        assertThat(system(() -> retention.retentionFor("DEBTOR_INACTIVE"))).isEmpty();
        assertThat(count("select count(*) from compliance.retention_policy where category = 'DEBTOR_INACTIVE' "
                + "and retention_months = 24 and retention_days is null")).isEqualTo(1);
        assertThatThrownBy(() -> system(() -> retention.run("DEBTOR_INACTIVE", false)))
                .hasFieldOrPropertyWithValue("code", "retention.policy_disabled");

        RetentionRunView dryRun = system(() -> retention.run("DEBTOR_INACTIVE", true));
        assertThat(dryRun.status()).isEqualTo("COMPLETED");
        assertThat(dryRun.candidateCount()).isEqualTo(2);
        assertThat(dryRun.eligibleCount()).isEqualTo(1);
        assertThat(dryRun.retainedCount()).isEqualTo(1);
        assertThat(dryRun.processedCount()).isZero();
        assertThat(system(() -> retention.runItems(dryRun.id(), PageQuery.of(0, 10)).content()))
                .extracting(RetentionRunItemView::debtorId, RetentionRunItemView::outcome)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(inactive, "ELIGIBLE"),
                        org.assertj.core.groups.Tuple.tuple(retained, "RETAINED"));
        assertThat(system(() -> debtors.get(inactive)).status()).isEqualTo("ACTIVE");

        system(() -> retention.configure("DEBTOR_INACTIVE", 24, true));
        RetentionRunView real = system(() -> retention.run("DEBTOR_INACTIVE", false));
        assertThat(real.processedCount()).isEqualTo(1);
        assertThat(real.failedCount()).isZero();
        assertThat(system(() -> debtors.get(inactive)).status()).isEqualTo("ANONYMIZED");
        assertThat(system(() -> debtors.get(retained)).status()).isEqualTo("ACTIVE");
        // sem título conservado não há credor a avisar
        assertThat(count("select count(*) from compliance.creditor_erasure_notice where debtor_id = ?", inactive))
                .isZero();
        assertThat(system(() -> debtors.get(debtor)).status()).isEqualTo("ACTIVE");
        assertThat(count("select count(*) from shared.business_event where event_type = 'retention.run_completed'"))
                .isEqualTo(2);
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("delete from compliance.retention_run_item")))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void retentionPeriodCheckRejectsNullAmountInTheCategoryUnit() {
        // lógica de três valores: sem o "is not null" explícito, "null > 0" é desconhecido e o check deixaria passar
        String insert = "insert into compliance.retention_policy (id, tenant_id, version, created_at, updated_at, "
                + "category, retention_months, retention_days, action, enabled) values (?, ?, 0, now(), now(), ?, ?, ?, ?, true)";
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update(insert, Ids.newId(), tenant, "IMPORT_FILES", null, null,
                "DELETE_FILE"))).isInstanceOf(DataAccessException.class).hasMessageContaining("ck_retention_policy_period");
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update(insert, Ids.newId(), tenant, "SCORING_CASE_FACTS", null,
                null, "DELETE_RECORD"))).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_retention_policy_period");
        assertThat(system(() -> jdbcTemplate.update(insert, Ids.newId(), tenant, "IMPORT_FILES", 6, null, "DELETE_FILE")))
                .isEqualTo(1);
    }

    @Test
    void resetToDefaultDeletesTenantPolicyAndAuditsEffectivePeriod() {
        // categoria sem padrão do sistema: não há para onde voltar
        system(() -> retention.configure("IMPORT_FILES", 6, true));
        assertThatThrownBy(() -> system(() -> retention.resetToDefault("IMPORT_FILES")))
                .hasFieldOrPropertyWithValue("code", "retention.no_system_default");
        // sem política da assessoria: nada muda (nem trilha)
        assertThat(system(() -> retention.resetToDefault("SCORING_FEATURE_SNAPSHOTS")).configured()).isFalse();
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? "
                + "and action = 'retention_policy.reset_to_default'", tenant)).isZero();

        system(() -> retention.configure("SCORING_FEATURE_SNAPSHOTS", 400, true));
        assertThat(system(() -> retention.retentionFor("SCORING_FEATURE_SNAPSHOTS")).orElseThrow().source())
                .isEqualTo("TENANT");
        // escopo: só quem alcança todos os credores
        assertThatThrownBy(() -> asUserOf(creditorA, () -> retention.resetToDefault("SCORING_FEATURE_SNAPSHOTS")))
                .isInstanceOf(ScopeAccessDeniedException.class);

        RetentionUseCases.RetentionPolicyView reset = system(() -> retention.resetToDefault("SCORING_FEATURE_SNAPSHOTS"));
        assertThat(reset.configured()).isFalse();
        assertThat(reset.retentionAmount()).isNull();
        assertThat(reset.defaultAmount()).isEqualTo(730);
        assertThat(reset.enabled()).isTrue();
        assertThat(count("select count(*) from compliance.retention_policy where category = 'SCORING_FEATURE_SNAPSHOTS'"))
                .isZero();
        assertThat(system(() -> retention.retentionFor("SCORING_FEATURE_SNAPSHOTS")).orElseThrow())
                .satisfies(r -> {
                    assertThat(r.amount()).isEqualTo(730);
                    assertThat(r.source()).isEqualTo("SYSTEM_DEFAULT");
                });
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? "
                + "and action = 'retention_policy.reset_to_default' "
                + "and before_state->>'effectiveRetentionAmount' = '400' "
                + "and after_state->>'effectiveRetentionAmount' = '730' "
                + "and after_state->>'source' = 'SYSTEM_DEFAULT'", tenant)).isEqualTo(1);
    }

    @Test
    void legalBasisPeriodsDoNotOverlap() {
        system(() -> legalBases.register(new RegisterLegalBasisCommand(creditorA, null, "PROTECAO_CREDITO", "OPERADOR",
                "Contrato A", LocalDate.of(2026, 1, 1), null, "Jurídico A", 60, null)));
        assertThatThrownBy(() -> system(() -> legalBases.register(new RegisterLegalBasisCommand(creditorA, null,
                "LEGITIMO_INTERESSE", null, "Aditivo", LocalDate.of(2026, 6, 1), null, "Jurídico A", 60, null))))
                .hasFieldOrPropertyWithValue("code", "legal_basis.overlap");
        // carteira específica prevalece sobre o registro geral do credor
        system(() -> legalBases.register(new RegisterLegalBasisCommand(creditorA, portfolioA, "EXECUCAO_CONTRATO",
                "CONTROLADOR", "Cessão", LocalDate.of(2026, 1, 1), null, "Jurídico A", 72, null)));
        assertThat(system(() -> legalBases.findEffective(creditorA, portfolioA, LocalDate.of(2026, 7, 1))).orElseThrow()
                .legalBasis()).isEqualTo("EXECUCAO_CONTRATO");
        assertThat(system(() -> legalBases.findEffective(creditorA, null, null)).orElseThrow().processingRole())
                .isEqualTo("OPERADOR");
    }
}
