package br.com.gestorcobranca.payment;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorActivityPortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleDetail;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleList;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleListItem;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleSearchQuery;
import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.support.JsonContract;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Consulta de títulos no portal do credor (Portal 2, corte mínimo; ADR 0017): busca exata só dos próprios títulos
 * (outro credor e outra assessoria → lista vazia; ficha → 404 com {@code SCOPE_DENIED}); situação na lista fechada
 * (vulnerável continua "Em cobrança", conformidade sem motivo, contestação sem pedido sem link); "Mostrar nome" com
 * permissão, registro e cota diária atômica no banco (duas chamadas no limite: só uma passa; titular anonimizado não
 * gasta); termo da busca fora do log de acesso e dos logs; busca do título no informe de pagamento por POST
 * (SEG-20261205-67); contratos por snapshot.
 */
@ExtendWith(OutputCaptureExtension.class)
class CreditorTitlesPortalIT extends PaymentTestSupport {

    /** Termo que não existe em lugar nenhum: não pode aparecer em log nem no log de acesso. */
    private static final String SECRET_TERM = "ZQX-55821-NADA";

    @Autowired
    CreditorTitlesUseCases portal;
    @Autowired
    CreditorActivityPortalUseCases activity;
    @Autowired
    DisputeUseCases disputes;
    @Autowired
    WebApplicationContext context;
    @Autowired
    tools.jackson.databind.json.JsonMapper json;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    UsageQuotas quotas;
    /** Só o teste da devolução troca a leitura do nome; nos demais o espião chama a implementação real. */
    @MockitoSpyBean
    CreditorTitleQueries titleQueries;

    private UUID managerA;
    private UUID readerA;
    private UUID managerB;

    @Test
    void consultaDeTitulosDoProprioCredorComSituacaoNomeComCotaEIsolamento(CapturedOutput output) throws Exception {
        provision("crtit");
        managerA = creditorUser(creditorA, "GESTOR");
        readerA = creditorUser(creditorA, "LEITURA");
        managerB = creditorUser(creditorB, "GESTOR");
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        // ---------------------------------------------------------------- busca exata, só do próprio credor
        TitleList found = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.search(query("T-60")));
        assertThat(found.unavailable()).isEmpty();
        TitleListItem item = found.items().getFirst();
        assertThat(found.items()).hasSize(1);
        assertThat(item.titleId()).isEqualTo(title60);
        assertThat(item.reference()).isEqualTo("T-60/1");
        assertThat(item.masked()).isFalse();
        assertThat(item.documentMasked()).isEqualTo("***.982.247-**");
        assertThat(item.portfolio().name()).isEqualTo("Carteira A-01");
        assertThat(item.situation().code()).isEqualTo("IN_COLLECTION");
        assertThat(item.underAgreement()).isFalse();
        JsonContract.assertMatches(json.valueToTree(found), "creditor-portal/title-search.txt");
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.search(query("B-1"))).items())
                .isEmpty();
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.search(query("T-6"))).items())
                .isEmpty();
        assertThat(asCreditor(managerB, creditorB, CreditorRole.GESTOR, () -> portal.search(query("T-60"))).items())
                .isEmpty();
        // filtro de situação sobre a página
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR,
                () -> portal.search(new TitleSearchQuery("T-60", null, "SETTLED", null))).items()).isEmpty();

        // ficha de título de outro credor: 404 com SCOPE_DENIED (sem revelar a existência)
        long deniedBefore = count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED' "
                + "and actor_id = ?", managerA);
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.title(titleB)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.debtorName(titleB)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED' and actor_id = ?",
                managerA)).isGreaterThan(deniedBefore);

        // ---------------------------------------------------------------- situação
        // devedor vulnerável em cobrança: continua "Em cobrança" (o marcador muda a fila, não a situação ao credor)
        system(() -> jdbcTemplate.update("update collection.collection_case set vulnerable = true "
                + "where debtor_id = ? and creditor_id = ?", debtor, creditorA));
        assertThat(situationOf("T-60")).isEqualTo("IN_COLLECTION");
        // conformidade (restrição de contato): sem o motivo
        system(() -> jdbcTemplate.update("update collection.collection_case set eligible = false, "
                + "eligibility_reasons = 'CONTACT_RESTRICTED' where debtor_id = ? and creditor_id = ?", debtor, creditorA));
        assertThat(situationOf("T-60")).isEqualTo("CONFORMITY");
        // carteira fora da vigência: "Sem cobrança em andamento", sem o motivo (decisão 1922)
        system(() -> jdbcTemplate.update("update collection.collection_case set eligible = false, "
                + "eligibility_reasons = 'PORTFOLIO_NOT_OPERABLE' where debtor_id = ? and creditor_id = ?", debtor, creditorA));
        assertThat(situationOf("T-60")).isEqualTo("NOT_IN_COLLECTION");
        system(() -> jdbcTemplate.update("update collection.collection_case set eligible = true, eligibility_reasons = null, "
                + "vulnerable = false where debtor_id = ? and creditor_id = ?", debtor, creditorA));

        // contestação do devedor sem pedido ao credor: aparece na ficha, sem link para a contestação
        UUID caseB = system(() -> jdbcTemplate.queryForObject("select id from collection.collection_case "
                + "where debtor_id = ? and creditor_id = ?", UUID.class, debtor, creditorB));
        asManager(() -> disputes.open(caseB, new OpenDisputeCommand(Set.of(titleB), "NOT_RECOGNIZED", "OPERATOR",
                "Não reconhece a compra", true, null, null)));
        TitleDetail disputed = asCreditor(managerB, creditorB, CreditorRole.GESTOR, () -> portal.title(titleB));
        assertThat(disputed.situation().code()).isEqualTo("DISPUTED");
        assertThat(disputed.disputes()).singleElement().satisfies(d -> {
            assertThat(d.situation()).isEqualTo("IN_PROGRESS");
            assertThat(d.disputeId()).isNull();
        });
        assertThat(disputed.unavailable()).isEmpty();

        // ---------------------------------------------------------------- ficha
        TitleDetail detail = asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.title(title60));
        assertThat(detail.reference()).isEqualTo("T-60/1");
        assertThat(detail.canShowDebtorName()).isTrue();
        assertThat(detail.paymentReport()).isNotNull();
        assertThat(detail.paymentReport().number()).isEqualTo("T-60");
        assertThat(detail.unavailable()).isEmpty();
        JsonContract.assertMatches(json.valueToTree(withSampleLists(detail)), "creditor-portal/title-detail.txt");
        TitleDetail readOnly = asCreditor(readerA, creditorA, CreditorRole.LEITURA, () -> portal.title(title60));
        assertThat(readOnly.canShowDebtorName()).isFalse();
        assertThat(readOnly.paymentReport()).isNull();

        // ---------------------------------------------------------------- "Mostrar nome": registro e cota
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.debtorName(title60)).name())
                .isEqualTo("Maria Devedora");
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and actor_id = ? and details ->> 'resource' = 'debtor_name' and details ->> 'resourceId' = ? "
                + "and details ->> 'creditorId' = ?", managerA, title60.toString(), creditorA.toString())).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where actor_id = ? and details::text like ?",
                managerA, "%Maria%")).isZero();
        assertThat(quotaUsed(managerA)).isEqualTo(1);
        JsonContract.assertMatches(json.valueToTree(new CreditorTitlesUseCases.DebtorName("x")),
                "creditor-portal/debtor-name.txt");

        // duas chamadas ao mesmo tempo no limite: só uma passa
        system(() -> jdbcTemplate.update("update creditorportal.usage_quota set used = 99 where creditor_user_id = ?",
                managerA));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    return asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.debtorName(title60)).name();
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
        assertThat(outcomes).containsExactlyInAnyOrder("Maria Devedora", "creditor_portal.debtor_name_quota");
        assertThat(quotaUsed(managerA)).isEqualTo(100);
        assertThat(count("select count(*) from shared.access_log where event_type = 'RATE_LIMITED' and actor_id = ? "
                + "and details ->> 'scope' = 'creditor_quota'", managerA)).isEqualTo(1);

        // titular com dados eliminados: sem nome e sem gastar a cota (já esgotada: não dá 429)
        UUID[] anon = debtorWithTitle(creditorA, portfolioA, 7, "Joana Ficticia", "ANON-1", "300.00");
        system(() -> jdbcTemplate.update("update debt.debtor set status = 'ANONYMIZED', document_encrypted = null, "
                + "document_hash = null, document_root_hash = null, anonymized_at = now() where id = ?", anon[0]));
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.debtorName(anon[1])).name()).isNull();
        assertThat(quotaUsed(managerA)).isEqualTo(100);
        // busca não encontra o título do titular anonimizado
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.search(query("ANON-1"))).items())
                .isEmpty();

        // "Minha atividade" do time: a consulta do nome, com a referência ao título (nunca o nome)
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> activity.activity(true, null, 50)).items())
                .anySatisfy(a -> {
                    assertThat(a.action()).isEqualTo("DEBTOR_NAME_VIEWED");
                    assertThat(a.referenceType()).isEqualTo("TITLE");
                    assertThat(a.referenceId()).isEqualTo(title60);
                });
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> activity.activity(false, null, 50)).items())
                .noneMatch(a -> "DEBTOR_NAME_VIEWED".equals(a.action()));

        // ---------------------------------------------------------------- HTTP
        ActorAuthentication manager = auth(managerA, creditorA, CreditorRole.GESTOR);
        ActorAuthentication reader = auth(readerA, creditorA, CreditorRole.LEITURA);
        mvc.perform(post("/api/creditor/v1/titles/search").contentType("application/json")
                        .content("{\"term\":\"" + SECRET_TERM + "\"}").with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(post("/api/creditor/v1/titles/search").contentType("application/json")
                .content("{\"term\":\"\"}").with(authentication(manager))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/creditor/v1/titles/search").contentType("application/json")
                        .content("{\"term\":\"" + "9".repeat(81) + "\"}").with(authentication(manager)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/creditor/v1/titles/" + titleB).with(authentication(manager)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/creditor/v1/titles/" + title60).with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/api/creditor/v1/titles/" + title60 + "/debtor-name").with(authentication(reader)))
                .andExpect(status().isForbidden());
        // cota esgotada: 429 com Retry-After até a meia-noite e o código estável
        mvc.perform(post("/api/creditor/v1/titles/" + title60 + "/debtor-name").with(authentication(manager)))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("creditor_portal.debtor_name_quota"));
        // informe de pagamento: o número vai no corpo; o GET com o número na URL não existe mais (SEG-20261205-67)
        mvc.perform(post("/api/creditor/v1/payments/titles/search").contentType("application/json")
                        .content("{\"number\":\"T-60\"}").with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].number").value("T-60"));
        mvc.perform(get("/api/creditor/v1/payments/titles").param("number", "T-60").with(authentication(manager)))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isBetween(400, 499));
        // o termo nunca vai para o log de acesso (rota) nem para os logs
        assertThat(count("select count(*) from shared.access_log where route like ? or details::text like ?",
                "%ZQX%", "%ZQX%")).isZero();
        assertThat(count("select count(*) from shared.access_log where route like ?", "%T-60%")).isZero();
        assertThat(output.getAll()).doesNotContain(SECRET_TERM).doesNotContain("Maria Devedora");

        // ---------------------------------------------------------------- outra assessoria (RLS)
        UUID otherTitle = title60;
        provision("crtit2");
        UUID person = Ids.newId();
        TitleList other = asCreditor(person, creditorA, CreditorRole.GESTOR, () -> portal.search(query("T-60")));
        assertThat(other.items()).singleElement().satisfies(t -> assertThat(t.titleId()).isEqualTo(title60)
                .isNotEqualTo(otherTitle));
        assertThatThrownBy(() -> asCreditor(person, creditorA, CreditorRole.GESTOR, () -> portal.title(otherTitle)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    /**
     * SEG-20261207-61: a linha da cota presa por outra conexão (rajada ou trava longa) não prende a requisição — 429
     * {@code creditor_portal.busy} com {@code Retry-After: 3} em menos de 4 s, sem ler o nome nem gastar a cota.
     */
    @Test
    void linhaDaCotaPresaPorOutraConexaoRecusaComBusyEmPoucosSegundos() throws Exception {
        provision("crtitbusy");
        managerA = creditorUser(creditorA, "GESTOR");
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ActorAuthentication manager = auth(managerA, creditorA, CreditorRole.GESTOR);
        // pré-condição: a linha do dia existe (a primeira consulta a cria)
        mvc.perform(post("/api/creditor/v1/titles/" + title60 + "/debtor-name").with(authentication(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Maria Devedora"));
        assertThat(quotaUsed(managerA)).isEqualTo(1);
        long viewedBefore = count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and actor_id = ?", managerA);

        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            Future<?> holder = pool.submit(() -> system(() -> new TransactionTemplate(transactionManager).execute(s -> {
                assertThat(jdbcTemplate.queryForList("select used from creditorportal.usage_quota "
                        + "where creditor_user_id = ? for update", managerA)).hasSize(1);
                locked.countDown();
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            })));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            long started = System.nanoTime();
            mvc.perform(post("/api/creditor/v1/titles/" + title60 + "/debtor-name").with(authentication(manager)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().string("Retry-After", "3"))
                    .andExpect(jsonPath("$.code").value("creditor_portal.busy"));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4));
            release.countDown();
            holder.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(quotaUsed(managerA)).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and actor_id = ?", managerA)).isEqualTo(viewedBefore);
        assertThat(meterRegistry.get("creditor_portal.quota.busy").tag("quota", "debtor_name").counter().count())
                .isGreaterThanOrEqualTo(1.0);
    }

    /**
     * Decisão 1924 contra o PostgreSQL: titular anonimizado entre a primeira leitura e a do nome (a leitura do nome
     * devolve "anonimizado") → sem nome, a cota volta ao valor de antes e nenhum {@code SENSITIVE_DATA_VIEWED}; a
     * devolução com {@code used = 0} não deixa o contador negativo.
     */
    @Test
    void titularAnonimizadoEntreAsLeiturasDevolveACotaSemRegistrarONome() {
        provision("crtitrefund");
        managerA = creditorUser(creditorA, "GESTOR");
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.debtorName(title60)).name())
                .isEqualTo("Maria Devedora");
        assertThat(quotaUsed(managerA)).isEqualTo(1);
        long viewedBefore = count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and actor_id = ?", managerA);

        doReturn(new CreditorTitleQueries.DebtorName(true, null)).when(titleQueries).debtorName(title60);
        assertThat(asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.debtorName(title60)).name())
                .isNull();

        assertThat(quotaUsed(managerA)).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and actor_id = ?", managerA)).isEqualTo(viewedBefore);

        // piso: devolver com used = 0 não muda nada
        system(() -> jdbcTemplate.update("update creditorportal.usage_quota set used = 0 where creditor_user_id = ?",
                managerA));
        LocalDate today = LocalDate.now(TimeConfig.BUSINESS_ZONE);
        Boolean refunded = system(() -> new TransactionTemplate(transactionManager)
                .execute(s -> quotas.refund(tenant, managerA, "DEBTOR_NAME", today)));
        assertThat(refunded).isFalse();
        assertThat(quotaUsed(managerA)).isZero();
    }

    @Test
    void acordoAtivoMostraAsParcelasPagasNaSituacao() {
        provision("crtitag");
        UUID person = Ids.newId();
        formalizeAgreement(3);
        TitleListItem item = asCreditor(person, creditorA, CreditorRole.GESTOR, () -> portal.search(query("T-60")))
                .items().getFirst();
        assertThat(item.underAgreement()).isTrue();
        assertThat(item.situation().code()).isEqualTo("IN_AGREEMENT");
        assertThat(item.situation().paidInstallments()).isZero();
        assertThat(item.situation().installmentCount()).isEqualTo(3);
        TitleDetail detail = asCreditor(person, creditorA, CreditorRole.GESTOR, () -> portal.title(title60));
        assertThat(detail.agreements()).singleElement().satisfies(a -> {
            assertThat(a.installmentCount()).isEqualTo(3);
            assertThat(a.next()).isNotNull();
            assertThat(a.next().number()).isEqualTo(1);
        });
        // título em acordo não aceita o informe pelo título avulso (mesma regra da busca do informe)
        assertThat(detail.paymentReport() == null || detail.paymentReport().underAgreement()).isTrue();
    }

    // ------------------------------------------------------------------ apoio

    private String situationOf(String term) {
        return asCreditor(managerA, creditorA, CreditorRole.GESTOR, () -> portal.search(query(term))).items()
                .getFirst().situation().code();
    }

    private static TitleSearchQuery query(String term) {
        return new TitleSearchQuery(term, null, null, null);
    }

    private int quotaUsed(UUID person) {
        Integer used = system(() -> jdbcTemplate.queryForObject("select used from creditorportal.usage_quota "
                + "where creditor_user_id = ? and quota = 'DEBTOR_NAME' and business_day = ?", Integer.class, person,
                LocalDate.now(TimeConfig.BUSINESS_ZONE)));
        return used == null ? 0 : used;
    }

    /** Ficha com um item em cada lista, para o snapshot alcançar os campos dos itens. */
    private static TitleDetail withSampleLists(TitleDetail d) {
        LocalDate day = LocalDate.of(2026, 12, 1);
        BigDecimal one = new BigDecimal("1.00");
        return new TitleDetail(d.titleId(), d.reference(), d.masked(), d.contractReference(), d.installmentNumber(),
                d.documentMasked(), d.dueDate(), d.principal(), d.openBalance(), d.portfolio(), d.situation(),
                d.lastContactOn(), d.paymentInReview(),
                List.of(new CreditorTitlesUseCases.Agreement("IN_PAYMENT", one, one, 1, 0, 0,
                        new CreditorTitlesUseCases.NextInstallment(1, day, one), day)),
                List.of(new CreditorTitlesUseCases.Movement(Ids.newId(), "PAYMENT", day, day, one, "AGENCY",
                        Ids.newId(), 1)),
                List.of(new CreditorTitlesUseCases.ReportedPayment(Ids.newId(), "IN_REVIEW", one, day, Instant.now(),
                        null, null)),
                List.of(new CreditorTitlesUseCases.Dispute(day, "IN_PROGRESS", null)), d.paymentReport(),
                d.canShowDebtorName(), d.unavailable(), d.titleSuspended(), d.suspensionRequestId());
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
