package br.com.gestorcobranca.payment;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorActivityPortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.DebtorAnalysis;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.DebtorTimeline;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.TimelineFilter;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.TimelineItem;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.OpenCommand;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.support.JsonContract;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020) contra o PostgreSQL: o mesmo devedor com títulos nos credores A e B e,
 * para cada fonte (títulos, atendimento, contestação, acordo, pagamento, pedido, jurídico), fatos dos dois credores —
 * nada de B aparece para A; âncora de B → o mesmo 404 do inexistente; outra assessoria (RLS) → 404; titular eliminado →
 * 404 sem gastar cota; cotas da pessoa e do credor (com concorrência) e 429 com {@code Retry-After}; passe da abertura
 * (409 sem ele); "Situação do devedor" só para quem enviou; Consulta → 403; títulos devolvidos → indicadores, lista e
 * linha do tempo com o mesmo corte; paginação estável; fonte lenta → orçamento esgotado, 200 com {@code unavailable};
 * contratos sem o devedor interno; nada de dado pessoal no log de acesso nem nos logs.
 */
@ExtendWith(OutputCaptureExtension.class)
class CreditorDebtorAnalysisPortalIT extends PaymentTestSupport {

    private static final String QUOTA_PERSON = "creditor_portal.debtor_analysis_quota";
    private static final String QUOTA_CREDITOR = "creditor_portal.debtor_analysis_creditor_quota";
    private static final BigDecimal B_PAYMENT = new BigDecimal("777.77");

    @Autowired
    CreditorDebtorAnalysisUseCases analysis;
    @Autowired
    CreditorInstructionsPortalUseCases instructionsPortal;
    @Autowired
    CreditorActivityPortalUseCases activity;
    @Autowired
    DisputeUseCases disputes;
    @Autowired
    WebApplicationContext context;
    @Autowired
    tools.jackson.databind.json.JsonMapper json;
    /** Só o teste da fonte lenta muda o comportamento; nos demais o espião chama a implementação real. */
    @MockitoSpyBean
    CreditorDebtorPaymentQueries paymentQueries;

    private UUID tabulation;

    @Test
    void fichaDoDevedorSoComFatosDoProprioCredorComCotaPasseEIsolamento(CapturedOutput output) throws Exception {
        provision("crdev");
        reset(paymentQueries);
        UUID managerA = creditorUser(creditorA, "GESTOR");
        UUID financeA = creditorUser(creditorA, "FINANCEIRO");
        UUID readerA = creditorUser(creditorA, "LEITURA");
        UUID managerB = creditorUser(creditorB, "GESTOR");
        UUID caseA = caseOf(creditorA);
        UUID caseB = caseOf(creditorB);
        tabulation = tabulation();

        // ------------------------------------------------------------ fatos dos dois credores, do mesmo devedor
        interaction(caseA, creditorA, portfolioA, today.minusDays(2));
        interaction(caseB, creditorB, portfolioB, today.minusDays(7));
        asManager(() -> disputes.open(caseA, new OpenDisputeCommand(Set.of(title30), "NOT_RECOGNIZED", "OPERATOR",
                "Relato que o credor não vê", true, null, null)));
        asManager(() -> disputes.open(caseB, new OpenDisputeCommand(Set.of(titleB), "NOT_RECOGNIZED", "OPERATOR",
                "Relato que o credor não vê", true, null, null)));
        formalizeAgreement(3);
        UUID paidToTitle = payment(creditorA, new BigDecimal("150.00"), today.minusDays(1));
        allocateToTitles(paidToTitle, portfolioA, title30);
        allocate(paidToTitle, portfolioA, "REFUND", title60); // a devolução não desfaz o título único
        UUID splitPayment = payment(creditorA, new BigDecimal("95.00"), today.minusDays(1));
        allocateToTitles(splitPayment, portfolioA, title30, title60);
        UUID agreementPayment = payment(creditorA, new BigDecimal("77.00"), today.minusDays(1));
        allocateToAgreement(agreementPayment, portfolioA);
        payment(creditorA, new BigDecimal("66.00"), today.minusDays(1)); // sem alocação
        payment(creditorB, B_PAYMENT, today.minusDays(1));
        legalMatter(caseA, creditorA, portfolioA, title60);
        legalMatter(caseB, creditorB, portfolioB, titleB);
        UUID infoA = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> instructionsPortal.open(
                new OpenCommand("INFORMATION", "TITLE", title60, null, "O devedor nos procurou."), List.of(),
                "chave-dev-info-0001")).item().id();
        UUID situationA = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> instructionsPortal.open(
                new OpenCommand("DEBTOR_SITUATION", "TITLE", title60, null, "Situação delicada."), List.of(),
                "chave-dev-sit-00001")).item().id();
        UUID infoB = asCreditor(managerB, creditorB, CreditorRole.GESTOR, () -> instructionsPortal.open(
                new OpenCommand("INFORMATION", "TITLE", titleB, null, "Outro credor."), List.of(),
                "chave-dev-info-b001")).item().id();

        // ------------------------------------------------------------ abertura
        DebtorAnalysis opened = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        assertThat(opened.anchorTitleId()).isEqualTo(title60);
        assertThat(opened.documentMasked()).isEqualTo("***.982.247-**");
        assertThat(opened.company()).isFalse();
        assertThat(opened.canShowDebtorName()).isTrue();
        assertThat(opened.visibleUntil()).isNull();
        assertThat(opened.unavailable()).isEmpty();
        assertThat(opened.viewToken()).isNotBlank();
        assertThat(opened.indicators().titlesTotal()).isEqualTo(2);
        assertThat(opened.indicators().lastAttendedOn()).isEqualTo(today.minusDays(2));
        assertThat(opened.indicators().activeAgreement()).isNotNull()
                .satisfies(a -> assertThat(a.installmentCount()).isEqualTo(3));
        assertThat(opened.titles().items()).extracting(t -> t.titleId()).containsExactlyInAnyOrder(title60, title30);
        JsonContract.assertMatches(json.valueToTree(opened), "creditor-portal/debtor-analysis.txt");
        assertThat(quotaUsed(managerA)).isEqualTo(1);
        assertThat(creditorQuotaUsed(creditorA)).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and actor_id = ? and details ->> 'resource' = 'debtor_analysis' and details ->> 'resourceId' = ? "
                + "and details ->> 'creditorId' = ? and details ->> 'origin' = 'creditor_portal'", managerA,
                title60.toString(), creditorA.toString())).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where actor_id = ? and (details::text like ? "
                + "or details::text like ?)", managerA, "%" + debtor + "%", "%Maria%")).isZero();
        // a página de títulos com o passe, sem gastar a cota
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR,
                () -> analysis.titles(title60, opened.viewToken(), null)).items()).hasSize(2);
        assertThat(quotaUsed(managerA)).isEqualTo(1);

        // ------------------------------------------------------------ linha do tempo: só fatos de A
        DebtorTimeline all = timeline(managerA, CreditorRole.GESTOR, opened.viewToken(), null, "ALL");
        assertThat(all.unavailable()).isEmpty();
        assertThat(all.items()).extracting(TimelineItem::type)
                .contains("TITLES", "ATTENDANCE", "DISPUTES", "AGREEMENTS", "PAYMENTS", "REQUESTS", "LEGAL");
        assertThat(all.items()).noneMatch(i -> titleB.equals(i.titleId()));
        assertThat(all.items()).noneMatch(i -> B_PAYMENT.compareTo(i.amount() == null ? BigDecimal.ZERO
                : i.amount()) == 0);
        assertThat(all.items()).filteredOn(i -> "ATTENDANCE".equals(i.type())).extracting(TimelineItem::occurredOn)
                .containsExactly(today.minusDays(2));
        assertThat(all.items()).filteredOn(i -> "LEGAL".equals(i.type())).extracting(TimelineItem::titleId)
                .containsOnly(title60);
        assertThat(all.items()).filteredOn(i -> "DISPUTES".equals(i.type())).singleElement().satisfies(d -> {
            assertThat(d.titleId()).isEqualTo(title30);
            assertThat(d.disputeId()).as("contestação sem pedido ao credor não leva link").isNull();
        });
        assertThat(all.items()).filteredOn(i -> "REQUESTS".equals(i.type())).extracting(TimelineItem::requestId)
                .containsExactlyInAnyOrder(infoA, situationA).doesNotContain(infoB);
        assertThat(all.items()).filteredOn(i -> "REQUESTS".equals(i.type())).allMatch(TimelineItem::byYou);
        // pagamento para um título só leva ao título; dividido entre títulos, não
        assertThat(all.items()).filteredOn(i -> "PAYMENTS".equals(i.type())
                && new BigDecimal("150.00").compareTo(i.amount()) == 0).singleElement()
                .satisfies(p -> assertThat(p.titleId()).isEqualTo(title30));
        assertThat(all.items()).filteredOn(i -> "PAYMENTS".equals(i.type())
                && new BigDecimal("95.00").compareTo(i.amount()) == 0).singleElement()
                .satisfies(p -> assertThat(p.titleId()).isNull());
        // pagamento de acordo (linhas de parcela) e pagamento sem alocação: sem título (decisão 2026)
        assertThat(all.items()).filteredOn(i -> "PAYMENTS".equals(i.type()) && i.amount() != null
                && (new BigDecimal("77.00").compareTo(i.amount()) == 0 || new BigDecimal("66.00").compareTo(i.amount()) == 0))
                .hasSize(2).allSatisfy(p -> assertThat(p.titleId()).isNull());
        assertThat(all.items()).filteredOn(i -> i.titleId() != null).allSatisfy(i ->
                assertThat(i.reference()).isNotBlank());
        JsonContract.assertMatches(json.valueToTree(all), "creditor-portal/debtor-timeline.txt");
        // filtro de tipo e de carteira (os pedidos filtram pelos títulos da carteira)
        assertThat(timeline(managerA, CreditorRole.GESTOR, opened.viewToken(), Set.of("PAYMENTS"), "ALL").items())
                .extracting(TimelineItem::type).containsOnly("PAYMENTS");
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                opened.viewToken(), new TimelineFilter(Set.of("REQUESTS"), "ALL", null, null, portfolioB), null))
                .items()).isEmpty();

        // "Situação do devedor" de outra pessoa do mesmo credor: não aparece (decisão 1938)
        DebtorAnalysis financeOpened = asCreditor(financeA, creditorA, CreditorRole.FINANCEIRO,
                () -> analysis.open(title60));
        assertThat(timeline(financeA, CreditorRole.FINANCEIRO, financeOpened.viewToken(), Set.of("REQUESTS"), "ALL")
                .items()).extracting(TimelineItem::requestId).containsExactly(infoA)
                .allSatisfy(id -> assertThat(id).isNotEqualTo(situationA));

        // passe: de outra pessoa, de outro título ou ausente → 409 (abrir de novo)
        assertThatThrownBy(() -> asCreditor(financeA, creditorA, CreditorRole.FINANCEIRO,
                () -> analysis.titles(title60, opened.viewToken(), null))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR,
                () -> analysis.timeline(title30, opened.viewToken(), null, null)))
                .isInstanceOf(ConflictException.class);

        // ------------------------------------------------------------ isolamento
        long deniedBefore = count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED' "
                + "and actor_id = ?", managerA);
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(titleB)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR,
                () -> analysis.open(Ids.newId()))).isInstanceOf(ResourceNotFoundException.class);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED' and actor_id = ?",
                managerA)).isGreaterThan(deniedBefore);
        assertThat(quotaUsed(managerA)).as("âncora recusada não gasta cota").isEqualTo(1);
        // Consulta: sem a permissão
        assertThatThrownBy(() -> asCreditor(readerA, creditorA, CreditorRole.LEITURA, () -> analysis.open(title60)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        // titular com dados eliminados: o mesmo 404, sem gastar cota
        UUID[] anon = debtorWithTitle(creditorA, portfolioA, 11, "Joana Ficticia", "ANON-9", "300.00");
        system(() -> jdbcTemplate.update("update debt.debtor set status = 'ANONYMIZED', document_encrypted = null, "
                + "document_hash = null, document_root_hash = null, anonymized_at = now() where id = ?", anon[0]));
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(anon[1])))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(quotaUsed(managerA)).isEqualTo(1);
        assertThat(creditorQuotaUsed(creditorA)).isEqualTo(2);

        // "Minha atividade" do time: a abertura com a referência ao título (nunca o devedor)
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> activity.activity(true, null, 50))
                .items()).anySatisfy(a -> {
                    assertThat(a.action()).isEqualTo("DEBTOR_ANALYSIS_VIEWED");
                    assertThat(a.referenceType()).isEqualTo("TITLE");
                    assertThat(a.referenceId()).isEqualTo(title60);
                });

        // ------------------------------------------------------------ HTTP
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ActorAuthentication manager = auth(managerA, creditorA, CreditorRole.GESTOR);
        MvcResult ok = mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor").with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.viewToken").isNotEmpty()).andReturn();
        String body = ok.getResponse().getContentAsString();
        assertThat(body).doesNotContain(debtor.toString()).doesNotContain("Maria").doesNotContain("debtorId");
        String token = json.readTree(body).get("viewToken").asString();
        mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor/timeline").with(authentication(manager)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("creditor_portal.debtor_view_expired"));
        String timelineBody = mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor/timeline")
                        .param("period", "ALL").header("X-Debtor-View", token).with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(timelineBody).doesNotContain(debtor.toString()).doesNotContain(caseA.toString())
                .doesNotContain("Relato").doesNotContain("Situação delicada");
        JsonContract.assertMatches(json.readTree(mvc.perform(get("/api/creditor/v1/titles/" + title60
                        + "/debtor/titles").header("X-Debtor-View", token).with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString()), "creditor-portal/debtor-titles.txt");
        mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor/timeline").param("types", "CONTACTS")
                .header("X-Debtor-View", token).with(authentication(manager))).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor/timeline").param("cursor", "nada")
                .header("X-Debtor-View", token).with(authentication(manager))).andExpect(status().isUnprocessableEntity());
        // o mesmo 404 para o título de outro credor e o inexistente
        String otherCreditor = mvc.perform(get("/api/creditor/v1/titles/" + titleB + "/debtor")
                .with(authentication(manager))).andExpect(status().isNotFound()).andReturn().getResponse()
                .getContentAsString();
        String missing = mvc.perform(get("/api/creditor/v1/titles/" + Ids.newId() + "/debtor")
                .with(authentication(manager))).andExpect(status().isNotFound()).andReturn().getResponse()
                .getContentAsString();
        assertThat(json.readTree(otherCreditor).get("code")).isEqualTo(json.readTree(missing).get("code"));
        mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor")
                .with(authentication(auth(readerA, creditorA, CreditorRole.LEITURA)))).andExpect(status().isForbidden());

        // ------------------------------------------------------------ cotas
        // a da pessoa esgotada: 429 com Retry-After e nada contado no credor
        setQuota(managerA, 50);
        long creditorBefore = creditorQuotaUsed(creditorA);
        mvc.perform(get("/api/creditor/v1/titles/" + title60 + "/debtor").with(authentication(manager)))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value(QUOTA_PERSON));
        assertThat(creditorQuotaUsed(creditorA)).isEqualTo(creditorBefore);
        assertThat(quotaUsed(managerA)).isEqualTo(50);
        assertThat(count("select count(*) from shared.access_log where event_type = 'RATE_LIMITED' and actor_id = ? "
                + "and details ->> 'scope' = 'creditor_quota' and details ->> 'operation' = 'debtor_analysis'",
                managerA)).isEqualTo(1);
        // a do credor esgotada: outra pessoa recebe 429 do time e a cota dela não é gasta
        UUID compliance = creditorUser(creditorA, "COMPLIANCE");
        setCreditorQuota(creditorA, 300);
        assertThatThrownBy(() -> asCreditor(compliance, creditorA, CreditorRole.COMPLIANCE,
                () -> analysis.open(title60))).isInstanceOf(LimitExceededException.class)
                .hasFieldOrPropertyWithValue("code", QUOTA_CREDITOR);
        assertThat(quotaUsed(compliance)).isZero();
        assertThat(count("select count(*) from shared.access_log where event_type = 'RATE_LIMITED' and actor_id = ? "
                + "and details ->> 'scope' = 'creditor_quota_shared'", compliance)).isEqualTo(1);
        // concorrência na última vaga do credor: duas pessoas ao mesmo tempo → só uma passa
        setCreditorQuota(creditorA, 299);
        UUID p1 = creditorUser(creditorA, "JURIDICO");
        UUID p2 = creditorUser(creditorA, "JURIDICO");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (UUID p : List.of(p1, p2)) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    return asCreditor(p, creditorA, CreditorRole.JURIDICO, () -> analysis.open(title60))
                            .anchorTitleId().toString();
                } catch (LimitExceededException e) {
                    return e.code();
                }
            }));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> f : results) {
            outcomes.add(f.get());
        }
        pool.shutdown();
        assertThat(outcomes).containsExactlyInAnyOrder(title60.toString(), QUOTA_CREDITOR);
        assertThat(creditorQuotaUsed(creditorA)).isEqualTo(300);
        assertThat(quotaUsed(p1) + quotaUsed(p2)).as("a recusa pelo credor desfaz a vaga da pessoa").isEqualTo(1);

        // nada de dado pessoal nos logs
        assertThat(output.getAll()).doesNotContain("Maria Devedora").doesNotContain("Situação delicada");
        // o devedor interno (pseudônimo dos eventos de negócio de outros módulos) não vai nas linhas desta ficha
        assertThat(output.getAll().lines().filter(l -> l.contains("debtor_analysis") || l.contains("ficha do devedor")))
                .isNotEmpty().noneMatch(l -> l.contains(debtor.toString()));

        // ------------------------------------------------------------ outra assessoria (RLS)
        UUID otherTitle = title60;
        provision("crdev2");
        UUID person = creditorUser(creditorA, "GESTOR");
        assertThatThrownBy(() -> asCreditor(person, creditorA, CreditorRole.GESTOR, () -> analysis.open(otherTitle)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(quotaUsed(person)).isZero();
    }

    /**
     * Títulos todos devolvidos ao credor: os fatos param no dia da última devolução — linha do tempo, indicadores
     * (último atendimento e acordo em vigor) e a lista de títulos com o mesmo corte (nada posterior aparece).
     */
    @Test
    void tituloDevolvidoCortaIndicadoresListaELinhaDoTempoNoDiaDaDevolucao() {
        provision("crdevret");
        reset(paymentQueries);
        UUID managerA = creditorUser(creditorA, "GESTOR");
        UUID caseA = caseOf(creditorA);
        tabulation = tabulation();
        LocalDate returnedOn = today.minusDays(5);
        interaction(caseA, creditorA, portfolioA, today.minusDays(10));
        interaction(caseA, creditorA, portfolioA, today.minusDays(1));
        payment(creditorA, new BigDecimal("80.00"), today.minusDays(2));
        UUID agreement = formalizeAgreement(3).id();
        // títulos recebidos há um mês, acordo formalizado depois da devolução
        system(() -> jdbcTemplate.update("update debt.debt_title set created_at = ? where id in (?, ?)",
                ts(today.minusDays(30)), title60, title30));
        system(() -> jdbcTemplate.update("update negotiation.agreement set formalized_at = ? where id = ?",
                ts(today.minusDays(1)), agreement));
        DebtorAnalysis before = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        assertThat(before.visibleUntil()).isNull();
        assertThat(before.indicators().activeAgreement()).isNotNull();
        assertThat(before.indicators().lastAttendedOn()).isEqualTo(today.minusDays(1));

        system(() -> jdbcTemplate.update("update debt.debt_title set status = 'RETURNED', returned_at = ?, "
                + "updated_at = ? where id in (?, ?)", ts(returnedOn), ts(returnedOn), title60, title30));
        DebtorAnalysis opened = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        assertThat(opened.visibleUntil()).isEqualTo(returnedOn);
        // regravar o título depois da devolução (anonimização, correção de cadastro, carga) não move o corte (decisão
        // 2021): o corte vem de returned_at, gravado só pela transição
        system(() -> jdbcTemplate.update("update debt.debt_title set updated_at = ? where id in (?, ?)",
                ts(today), title60, title30));
        DebtorAnalysis rewritten = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        assertThat(rewritten.visibleUntil()).isEqualTo(returnedOn);
        assertThat(rewritten.indicators().lastAttendedOn()).isEqualTo(today.minusDays(10));
        assertThat(opened.indicators().lastAttendedOn()).isEqualTo(today.minusDays(10));
        assertThat(opened.indicators().activeAgreement()).as("acordo formalizado depois da devolução").isNull();
        assertThat(opened.indicators().titlesInCollection()).isZero();
        assertThat(opened.indicators().openBalance()).isZero();
        assertThat(opened.titles().items()).allSatisfy(t -> {
            assertThat(t.situation().code()).isEqualTo("RETURNED");
            assertThat(t.underAgreement()).isFalse();
        });

        DebtorTimeline timeline = timeline(managerA, CreditorRole.GESTOR, opened.viewToken(), null, "ALL");
        assertThat(timeline.until()).isEqualTo(returnedOn);
        assertThat(timeline.items()).isNotEmpty().allSatisfy(i -> assertThat(i.occurredOn()).isBeforeOrEqualTo(returnedOn));
        assertThat(timeline.items()).extracting(TimelineItem::kind)
                .contains("TITLE_RECEIVED", "TITLE_RETURNED", "ATTENDED")
                .doesNotContain("AGREEMENT_FORMALIZED", "PAYMENT_RECEIVED");
        // período personalizado até hoje: o fim continua limitado à devolução
        DebtorTimeline custom = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                opened.viewToken(), new TimelineFilter(null, "CUSTOM", today.minusDays(60), today, null), null));
        assertThat(custom.until()).isEqualTo(returnedOn);

        // um acordo formalizado antes e encerrado depois da devolução estava em vigor no corte
        system(() -> jdbcTemplate.update("update negotiation.agreement set formalized_at = ?, status = 'CANCELLED', "
                + "ended_at = ? where id = ?", ts(today.minusDays(8)), ts(today.minusDays(1)), agreement));
        DebtorAnalysis again = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        assertThat(again.indicators().activeAgreement()).isNotNull()
                .satisfies(a -> assertThat(a.paidCount()).isZero());

        // instância da versão anterior durante a troca (expand da V0333): devolve sem gravar returned_at — o banco
        // aceita e a ficha usa o updated_at como dia da devolução (coalesce), no corte e no fato TITLE_RETURNED
        LocalDate oldInstanceOn = today.minusDays(3);
        system(() -> jdbcTemplate.update("update debt.debt_title set returned_at = null, updated_at = ? "
                + "where id in (?, ?)", ts(oldInstanceOn), title60, title30));
        DebtorAnalysis legacy = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        assertThat(legacy.visibleUntil()).isEqualTo(oldInstanceOn);
        DebtorTimeline legacyTimeline = timeline(managerA, CreditorRole.GESTOR, legacy.viewToken(), null, "ALL");
        assertThat(legacyTimeline.until()).isEqualTo(oldInstanceOn);
        assertThat(legacyTimeline.items()).filteredOn(i -> "TITLE_RETURNED".equals(i.kind()))
                .isNotEmpty().allSatisfy(i -> assertThat(i.occurredOn()).isEqualTo(oldInstanceOn));
    }

    /** Paginação estável (mais itens que uma página, tudo no mesmo tipo) e fonte lenta (orçamento esgotado). */
    @Test
    void paginacaoEstavelEFonteLentaEsgotaOOrcamentoSemDerrubarAFicha() throws Exception {
        provision("crdevpage");
        reset(paymentQueries);
        UUID managerA = creditorUser(creditorA, "GESTOR");
        UUID caseA = caseOf(creditorA);
        tabulation = tabulation();
        for (int d = 1; d <= 40; d++) {
            interaction(caseA, creditorA, portfolioA, today.minusDays(d));
            // dois contatos no mesmo dia viram um só "atendido"
            interaction(caseA, creditorA, portfolioA, today.minusDays(d));
        }
        DebtorAnalysis opened = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title60));
        List<LocalDate> days = new ArrayList<>();
        Set<LocalDate> seen = new HashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            String c = cursor;
            DebtorTimeline page = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                    opened.viewToken(), new TimelineFilter(Set.of("ATTENDANCE"), null, null, null, null), c));
            assertThat(page.unavailable()).isEmpty();
            page.items().forEach(i -> assertThat(seen.add(i.occurredOn())).as("repetido").isTrue());
            page.items().forEach(i -> days.add(i.occurredOn()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null && pages < 10);
        assertThat(pages).isEqualTo(2);
        assertThat(days).hasSize(40).isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(days.getFirst()).isEqualTo(today.minusDays(1));

        // cursor opaco (SEG-20261208-21): cifrado, sem dia, tipo nem id legíveis; amarrado ao título âncora e à pessoa
        DebtorTimeline first = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                opened.viewToken(), new TimelineFilter(Set.of("ATTENDANCE"), null, null, null, null), null));
        String sealed = first.nextCursor();
        String decoded = new String(java.util.Base64.getUrlDecoder().decode(sealed), StandardCharsets.UTF_8);
        assertThat(decoded).doesNotContainPattern("[0-9a-f]{8}-[0-9a-f]{4}-").doesNotContain("v1|")
                .doesNotContain(today.minusDays(30).toString());
        DebtorAnalysis other = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.open(title30));
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title30,
                other.viewToken(), new TimelineFilter(Set.of("ATTENDANCE"), null, null, null, null), sealed)))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.cursor_invalid");
        String tampered = sealed.substring(0, sealed.length() - 2) + (sealed.endsWith("AA") ? "BB" : "AA");
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                opened.viewToken(), new TimelineFilter(Set.of("ATTENDANCE"), null, null, null, null), tampered)))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.cursor_invalid");
        UUID otherPerson = creditorUser(creditorA, "GESTOR");
        DebtorAnalysis otherOpened = asCreditor(otherPerson, creditorA, CreditorRole.GESTOR,
                () -> analysis.open(title60));
        assertThatThrownBy(() -> asCreditor(otherPerson, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                otherOpened.viewToken(), new TimelineFilter(Set.of("ATTENDANCE"), null, null, null, null), sealed)))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.cursor_invalid");

        // orçamento real (decisão 2022): a fonte de pagamentos começa com 3 s já gastos e a consulta fica presa numa
        // trava da tabela; o statement_timeout vira o que resta do orçamento (~1 s, não os 2 s da fonte) e a página
        // inteira termina perto dos 4 s, com as fontes seguintes indisponíveis e sem cursor
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService holder = Executors.newSingleThreadExecutor();
        Future<?> lock = holder.submit(() -> system(() -> {
            jdbcTemplate.execute("lock table payment.payment in access exclusive mode");
            locked.countDown();
            try {
                release.await(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        doAnswer(inv -> {
            Thread.sleep(3_000);
            return inv.callRealMethod();
        }).when(paymentQueries).timeline(any(), any());
        try {
            assertThat(locked.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            long started = System.nanoTime();
            DebtorTimeline slow = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> analysis.timeline(title60,
                    opened.viewToken(), null, null));
            long tookMs = (System.nanoTime() - started) / 1_000_000;
            // teto de sanidade, não medida de desempenho: sem o ReadDeadline a página levaria 3 s + 2 s do tempo limite da
            // fonte travada (>= 5 s); o orçamento é de 4 s, e a folga cobre a máquina de CI lenta sem aceitar a soma
            assertThat(tookMs).as("página dentro do orçamento (4 s), sem somar o tempo limite da fonte")
                    .isLessThan(5_000);
            assertThat(slow.unavailable()).contains("PAYMENTS", "REQUESTS", "LEGAL")
                    .doesNotContain("ATTENDANCE", "TITLES");
            assertThat(slow.nextCursor()).isNull();
            assertThat(slow.items()).isNotEmpty();
            assertThat(meterRegistry.get("creditor_portal.debtor_timeline.budget_exhausted").counter().count())
                    .isGreaterThanOrEqualTo(1.0);
        } finally {
            release.countDown();
            lock.get(20, java.util.concurrent.TimeUnit.SECONDS);
            holder.shutdown();
            reset(paymentQueries);
        }
    }

    // ------------------------------------------------------------------ apoio

    private DebtorTimeline timeline(UUID person, CreditorRole role, String token, Set<String> types, String period) {
        return asCreditor(person, creditorA, role, () -> analysis.timeline(title60, token,
                new TimelineFilter(types, period, null, null, null), null));
    }

    private UUID caseOf(UUID creditorId) {
        return system(() -> jdbcTemplate.queryForObject("select id from collection.collection_case "
                + "where debtor_id = ? and creditor_id = ?", UUID.class, debtor, creditorId));
    }

    private UUID tabulation() {
        UUID id = Ids.newId();
        Timestamp now = Timestamp.from(Instant.now());
        system(() -> jdbcTemplate.update("""
                insert into collection.tabulation (id, tenant_id, version, created_at, updated_at, code, name,
                    effective_contact, promise, callback, requires_note, display_order, active, follow_up)
                values (?, ?, 0, ?, ?, 'CPC_DEVEDOR', 'Contato efetivo', true, false, false, false, 99, true, 'NONE')""",
                id, tenant, now, now));
        return id;
    }

    private void interaction(UUID caseId, UUID creditorId, UUID portfolioId, LocalDate day) {
        Timestamp now = Timestamp.from(Instant.now());
        system(() -> jdbcTemplate.update("""
                insert into collection.interaction (id, tenant_id, version, created_at, updated_at, case_id, debtor_id,
                    creditor_id, portfolio_id, channel, direction, tabulation_id, outcome_code, effective_contact,
                    started_at, operator_id, actor_type, source, follow_up)
                values (?, ?, 0, ?, ?, ?, ?, ?, ?, 'PHONE', 'OUTBOUND', ?, 'CPC_DEVEDOR', true, ?, ?, 'USER', 'MANUAL',
                        'NONE')""",
                Ids.newId(), tenant, now, now, caseId, debtor, creditorId, portfolioId, tabulation, ts(day), operator));
    }

    private UUID payment(UUID creditorId, BigDecimal amount, LocalDate day) {
        Timestamp now = Timestamp.from(Instant.now());
        UUID id = Ids.newId();
        system(() -> jdbcTemplate.update("""
                insert into payment.payment (id, tenant_id, version, created_at, updated_at, source, method, status,
                    creditor_id, debtor_id, amount, paid_at, review_required, review_mode, confirmed_at,
                    allocated_amount)
                values (?, ?, 0, ?, ?, 'PROVIDER', 'PIX', 'CONFIRMED', ?, ?, ?, ?, false, 'PROVIDER', ?, 0)""",
                id, tenant, now, now, creditorId, debtor, amount, ts(day), ts(day)));
        return id;
    }

    /** Alocação do pagamento num acordo (linha de parcela, sem título; valores fictícios). */
    private void allocateToAgreement(UUID paymentId, UUID portfolioId) {
        Timestamp now = Timestamp.from(Instant.now());
        UUID allocation = Ids.newId();
        system(() -> {
            jdbcTemplate.update("""
                    insert into payment.payment_allocation (id, tenant_id, version, created_at, updated_at, payment_id,
                        kind, origin, status, agreement_id, portfolio_id, amount, released_amount, compensated_amount,
                        outcome)
                    values (?, ?, 0, ?, ?, ?, 'AGREEMENT', 'INITIAL', 'ACTIVE', ?, ?, 10, 0, 0, 'APPLIED')""",
                    allocation, tenant, now, now, paymentId, Ids.newId(), portfolioId);
            jdbcTemplate.update("insert into payment.payment_allocation_line (allocation_id, line_order, installment_id, "
                    + "amount) values (?, 1, ?, 5)", allocation, Ids.newId());
            return null;
        });
    }

    /** Alocação do pagamento em títulos (uma linha por título, valores fictícios). */
    private void allocateToTitles(UUID paymentId, UUID portfolioId, UUID... titleIds) {
        allocate(paymentId, portfolioId, "TITLES", titleIds);
    }

    private void allocate(UUID paymentId, UUID portfolioId, String kind, UUID... titleIds) {
        Timestamp now = Timestamp.from(Instant.now());
        UUID allocation = Ids.newId();
        system(() -> {
            jdbcTemplate.update("""
                    insert into payment.payment_allocation (id, tenant_id, version, created_at, updated_at, payment_id,
                        kind, origin, status, portfolio_id, amount, released_amount, compensated_amount, outcome)
                    values (?, ?, 0, ?, ?, ?, ?, 'INITIAL', 'ACTIVE', ?, 10, 0, 0, 'APPLIED')""",
                    allocation, tenant, now, now, paymentId, kind, portfolioId);
            for (int i = 0; i < titleIds.length; i++) {
                jdbcTemplate.update("insert into payment.payment_allocation_line (allocation_id, line_order, title_id, "
                        + "amount) values (?, ?, ?, 5)", allocation, i + 1, titleIds[i]);
            }
            return null;
        });
    }

    private void legalMatter(UUID caseId, UUID creditorId, UUID portfolioId, UUID titleId) {
        UUID matter = Ids.newId();
        Timestamp at = ts(today.minusDays(3));
        system(() -> {
            UUID firm = jdbcTemplate.query("select id from legal.law_firm limit 1", (rs, i) -> rs.getObject(1,
                    UUID.class)).stream().findFirst().orElseGet(() -> {
                        UUID id = Ids.newId();
                        jdbcTemplate.update("""
                                insert into legal.law_firm (id, tenant_id, version, created_at, updated_at, name, cnpj,
                                    active)
                                values (?, ?, 0, ?, ?, 'Escritório Fictício', '11222333000181', true)""",
                                id, tenant, at, at);
                        return id;
                    });
            jdbcTemplate.update("""
                    insert into legal.legal_matter (id, tenant_id, version, created_at, updated_at, collection_case_id,
                        debtor_id, creditor_id, portfolio_id, origin, stage, stage_changed_at, responsible_type,
                        law_firm_id, debt_amount, expenses_total, recovered_amount, collection_hold, referred_at)
                    values (?, ?, 0, ?, ?, ?, ?, ?, ?, 'MANUAL', 'EXTRAJUDICIAL', ?, 'LAW_FIRM', ?, 100, 0, 0, false,
                            ?)""", matter, tenant, at, at, caseId, debtor, creditorId, portfolioId, at, firm, at);
            jdbcTemplate.update("insert into legal.legal_matter_title (matter_id, title_id) values (?, ?)", matter,
                    titleId);
            jdbcTemplate.update("""
                    insert into legal.matter_stage_history (id, tenant_id, version, created_at, updated_at, matter_id,
                        from_stage, to_stage, cause, occurred_at)
                    values (?, ?, 0, ?, ?, ?, 'UNDER_REVIEW', 'EXTRAJUDICIAL', 'MANUAL', ?)""",
                    Ids.newId(), tenant, at, at, matter, at);
            return null;
        });
    }

    /** Meio-dia do dia de negócio (longe da virada do fuso). */
    private static Timestamp ts(LocalDate day) {
        return Timestamp.from(day.atTime(12, 0).atZone(TimeConfig.BUSINESS_ZONE).toInstant());
    }

    private int quotaUsed(UUID person) {
        Integer used = system(() -> jdbcTemplate.query("select used from creditorportal.usage_quota "
                        + "where creditor_user_id = ? and quota = 'DEBTOR_ANALYSIS' and business_day = ?",
                (rs, i) -> rs.getInt(1), person, LocalDate.now(TimeConfig.BUSINESS_ZONE)).stream().findFirst()
                .orElse(0));
        return used == null ? 0 : used;
    }

    private int creditorQuotaUsed(UUID creditorId) {
        return system(() -> jdbcTemplate.query("select used from creditorportal.creditor_usage_quota "
                        + "where creditor_id = ? and quota = 'DEBTOR_ANALYSIS' and business_day = ?",
                (rs, i) -> rs.getInt(1), creditorId, LocalDate.now(TimeConfig.BUSINESS_ZONE)).stream().findFirst()
                .orElse(0));
    }

    private void setQuota(UUID person, int used) {
        system(() -> jdbcTemplate.update("update creditorportal.usage_quota set used = ? where creditor_user_id = ? "
                + "and quota = 'DEBTOR_ANALYSIS'", used, person));
    }

    private void setCreditorQuota(UUID creditorId, int used) {
        system(() -> jdbcTemplate.update("update creditorportal.creditor_usage_quota set used = ? "
                + "where creditor_id = ? and quota = 'DEBTOR_ANALYSIS'", used, creditorId));
    }

    private UUID creditorUser(UUID creditorId, String role) {
        UUID id = Ids.newId();
        Timestamp now = Timestamp.from(Instant.now());
        system(() -> jdbcTemplate.update("""
                insert into identity.creditor_user (id, tenant_id, version, created_at, updated_at, creditor_id, name,
                    email, role, status, invited_by, invited_at)
                values (?, ?, 0, ?, ?, ?, ?, ?, ?, 'INVITED', ?, ?)""",
                id, tenant, now, now, creditorId, "Pessoa " + role, role.toLowerCase() + "-" + id + "@credor.test",
                role, Ids.newId(), now));
        return id;
    }

    private ActorAuthentication auth(UUID person, UUID creditorId, CreditorRole role) {
        return ActorAuthentication.of(Actor.creditor(tenant, person, Ids.newId(), creditorId, role.permissions()));
    }

    /** Como na requisição do portal: o ator na sessão, sem transação aberta (cada porta abre a sua). */
    private <T> T asCreditor(UUID person, UUID creditorId, CreditorRole role, Supplier<T> action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth(person, creditorId, role));
        SecurityContextHolder.setContext(ctx);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }
}
