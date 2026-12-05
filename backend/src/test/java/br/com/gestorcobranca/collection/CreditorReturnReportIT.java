package br.com.gestorcobranca.collection;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.AwaitReturnCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CloseReturnCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorRequestCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorRequestDraft;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorRequestView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeQuery;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ProductClaimInput;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ResolveCommand;
import br.com.gestorcobranca.collection.application.port.out.CollectionPendingWorkQueries;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputePortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputePortalUseCases.DisputeDetail;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputePortalUseCases.RespondCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputePortalUseCases.ReturnReportCommand;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.organization.application.port.in.CreditorDisputeContactUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorDisputeContactUseCases.DisputeContactCommand;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.support.TestCnpj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Devolução de produto B2B, fase C1 (decisões 1876–1882), contra o PostgreSQL real: a pessoa do credor informa no portal
 * se recebeu o produto devolvido; a declaração não muda a contestação, o caso nem os títulos (decisão 1861) e vira
 * pendência na assessoria, onde uma pessoa confirma (encerra a espera com a data declarada e registra a origem) ou não
 * confirma com motivo que o credor vê. Nova declaração, prorrogação e registro direto substituem a aberta.
 */
@Import(DisputeWorkflowIT.MailConfig.class)
class CreditorReturnReportIT extends CollectionTestSupport {

    private static final String SECRET_NOTE = "Recebido pelo almoxarife Joaquim, NF 98765";

    @Autowired
    CreditorDisputeContactUseCases disputeContacts;
    @Autowired
    CreditorDisputePortalUseCases portal;
    @Autowired
    CollectionPendingWorkQueries pendingWork;
    @Autowired
    tools.jackson.databind.json.JsonMapper json;
    @Autowired
    WebApplicationContext context;
    @Autowired
    Clock clock;

    private final UUID creditorUser = Ids.newId();
    private final UUID colleague = Ids.newId();

    @BeforeEach
    void setUp() {
        provision("crret");
        system(() -> disputeContacts.create(creditorA, new DisputeContactCommand(null, "Equipe de contestações",
                "contestacoes@bancoa.test", null, "PRIMARY")));
    }

    @Test
    void reportIsScopedHasNoEffectAndIsConfirmedWithTheReportedDate() {
        DisputeView d = awaitingReturn(LocalDate.now().plusDays(10));
        UUID caseId = d.caseId();
        String caseStatus = system(() -> cases.get(caseId)).status();
        String titleStatus = d.titles().getFirst().status();
        ReturnReportCommand received = new ReturnReportCommand("RECEIVED", LocalDate.now(), SECRET_NOTE);

        // outro credor e contestação sem pedido ao credor: 404
        assertThatThrownBy(() -> asCreditor(creditorB, role(CreditorRole.JURIDICO), creditorUser,
                () -> portal.reportReturn(d.id(), received, key()))).isInstanceOf(ResourceNotFoundException.class);
        DisputeView withoutRequest = openProduct(company());
        assertThatThrownBy(() -> asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser,
                () -> portal.reportReturn(withoutRequest.id(), received, key())))
                .isInstanceOf(ResourceNotFoundException.class);
        // Consulta, Financeiro e Compliance não informam (403)
        for (CreditorRole profile : List.of(CreditorRole.LEITURA, CreditorRole.FINANCEIRO, CreditorRole.COMPLIANCE)) {
            assertThatThrownBy(() -> asCreditor(creditorA, role(profile), creditorUser,
                    () -> portal.reportReturn(d.id(), received, key()))).isInstanceOf(ScopeAccessDeniedException.class);
        }
        // "não recebi" antes do prazo, data futura ou anterior ao início da espera, nota com controle: recusados
        assertThatThrownBy(() -> report(d, new ReturnReportCommand("NOT_RECEIVED", null, null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> report(d, new ReturnReportCommand("RECEIVED", LocalDate.now().plusDays(1), null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> report(d, new ReturnReportCommand("RECEIVED", LocalDate.now().minusDays(1), null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> report(d, new ReturnReportCommand("RECEIVED", LocalDate.now(), "x\u0007")))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser,
                () -> portal.reportReturn(d.id(), received, null))).isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from collection.dispute_return_report where dispute_id = ?", d.id())).isZero();

        String firstKey = key();
        DisputeDetail reported = asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser,
                () -> portal.reportReturn(d.id(), received, firstKey));
        assertThat(reported.productReturn().status()).isEqualTo("AWAITING");
        assertThat(reported.productReturn().report().status()).isEqualTo("OPEN");
        assertThat(reported.productReturn().report().mine()).isTrue();
        assertThat(reported.productReturn().report().reportedOn()).isEqualTo(LocalDate.now());
        // contrato da ficha com a etapa da devolução e a declaração (RS-26)
        br.com.gestorcobranca.support.JsonContract.assertMatches(json.valueToTree(reported),
                "creditor-portal/dispute-detail-product-return.txt");

        // sem efeito: espera, caso e títulos como estavam
        DisputeView after = asOperator(operatorX, () -> disputes.get(d.id()));
        assertThat(after.productReturn().status()).isEqualTo("AWAITING");
        assertThat(after.productReturn().receivedOn()).isNull();
        assertThat(after.productReturn().report().note()).isEqualTo(SECRET_NOTE);
        assertThat(after.productReturn().report().current()).isTrue();
        // a observação só na ficha da contestação: nas listas vem nula (decisão 1883)
        assertThat(asOperator(operatorX, () -> disputes.search(new DisputeQuery(null, null, null, null, "me", false, false,
                null, null, null, false, false, false, false, null, true), PageQuery.of(0, 20))).content())
                .extracting(v -> v.productReturn().report().note()).containsOnlyNulls();
        assertThat(system(() -> cases.get(caseId)).status()).isEqualTo(caseStatus);
        assertThat(after.titles().getFirst().status()).isEqualTo(titleStatus);
        // a observação fica cifrada no banco
        assertThat(count("select count(*) from collection.dispute_return_report where dispute_id = ? "
                + "and note_encrypted like '%Joaquim%'", d.id())).isZero();

        // a observação não entra em claro nem com hash sem chave na impressão do pedido idempotente (SEG-20261205-70)
        assertThat(count("select count(*) from shared.idempotency_key where scope = 'collection.creditor_return_report' "
                + "and resource_id = ?", after.productReturn().report().id())).isEqualTo(1);
        assertThat(count("select count(*) from shared.idempotency_key where request_hash = ?",
                sha256(String.join("|", d.id().toString(), "RECEIVED", LocalDate.now().toString(), SECRET_NOTE))))
                .isZero();

        // a mesma chave com o mesmo conteúdo não grava de novo nem muda a versão; com outro conteúdo, 409
        long versionBeforeReplay = after.version();
        asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser, () -> portal.reportReturn(d.id(), received, firstKey));
        assertThat(count("select count(*) from collection.dispute_return_report where dispute_id = ?", d.id())).isEqualTo(1);
        assertThat(asOperator(operatorX, () -> disputes.get(d.id())).version()).isEqualTo(versionBeforeReplay);
        assertThatThrownBy(() -> asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser,
                () -> portal.reportReturn(d.id(), new ReturnReportCommand("RECEIVED", LocalDate.now(), "outra"), firstKey)))
                .isInstanceOf(ConflictException.class);

        // nova declaração (de outra pessoa do time) substitui a aberta: nunca duas abertas
        DisputeDetail second = asCreditor(creditorA, role(CreditorRole.GESTOR), colleague,
                () -> portal.reportReturn(d.id(), new ReturnReportCommand("RECEIVED", LocalDate.now(), null), key()));
        assertThat(second.productReturn().report().mine()).isTrue();
        assertThat(asCreditor(creditorA, role(CreditorRole.LEITURA), creditorUser, () -> portal.dispute(d.id()))
                .productReturn().report().mine()).isFalse();
        assertThat(count("select count(*) from collection.dispute_return_report where dispute_id = ? and status = 'OPEN'",
                d.id())).isEqualTo(1);
        assertThat(count("select count(*) from collection.dispute_return_report where dispute_id = ? "
                + "and status = 'SUPERSEDED'", d.id())).isEqualTo(1);
        // a substituição pelo credor também é auditada, com a causa, e a nova declaração cita a substituída
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_report_superseded' "
                + "and actor_type = 'CREDITOR' and entity_id = ? and metadata ->> 'cause' = 'new_report'", d.id()))
                .isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_reported' "
                + "and entity_id = ? and metadata ->> 'supersededReportId' is not null", d.id())).isEqualTo(1);

        // auditoria (ator CREDITOR) e evento de negócio sem o texto da observação nem o devedor
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_reported' "
                + "and actor_type = 'CREDITOR' and entity_id = ?", d.id())).isEqualTo(2);
        assertThat(count("select count(*) from shared.audit_event where entity_id = ? and (after_state::text like '%Joaquim%' "
                + "or metadata::text like '%Joaquim%' or coalesce(reason, '') like '%Joaquim%')", d.id())).isZero();
        assertThat(count("select count(*) from shared.business_event where event_type = 'dispute.return_reported_by_creditor' "
                + "and reference_id = ? and attributes ->> 'outcome' = 'RECEIVED' and debtor_id is null", d.id())).isEqualTo(2);
        assertThat(count("select count(*) from shared.business_event where reference_id = ? "
                + "and attributes::text like '%Joaquim%'", d.id())).isZero();

        // pendência do responsável e o mesmo filtro na lista
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorX)).total()).isEqualTo(1);
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorX)).singleId()).isEqualTo(d.id());
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorY)).total()).isZero();
        assertThat(system(() -> pendingWork.returnReportsPending(Set.of(creditorB), null)).total()).isZero();
        assertThat(asOperator(operatorX, () -> disputes.search(new DisputeQuery(null, null, null, null, "me", false, false,
                null, null, null, false, false, false, false, null, true), PageQuery.of(0, 20))).content())
                .extracting(DisputeView::id).containsExactly(d.id());

        // analista que não é o responsável não confirma
        UUID reportId = asOperator(operatorX, () -> disputes.get(d.id())).productReturn().report().id();
        assertThatThrownBy(() -> asOperator(operatorY, () -> disputes.confirmReturnReport(d.id(), reportId)))
                .isInstanceOf(ConflictException.class);
        // declaração de outra contestação → 404
        assertThatThrownBy(() -> asOperator(operatorX, () -> disputes.confirmReturnReport(withoutRequest.id(), reportId)))
                .isInstanceOf(ResourceNotFoundException.class);

        DisputeView confirmed = asOperator(operatorX, () -> disputes.confirmReturnReport(d.id(), reportId));
        assertThat(confirmed.productReturn().status()).isEqualTo("RECEIVED");
        assertThat(confirmed.productReturn().receivedOn()).isEqualTo(LocalDate.now());
        assertThat(confirmed.productReturn().closedFromReportId()).isEqualTo(reportId);
        assertThat(confirmed.productReturn().closedBy()).isEqualTo(operatorX);
        assertThat(confirmed.productReturn().report().status()).isEqualTo("CONFIRMED");
        assertThat(count("select count(*) from collection.dispute where id = ? and return_closed_report_id = ?",
                d.id(), reportId)).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_report_confirmed' "
                + "and entity_id = ? and metadata ->> 'reportId' = ?", d.id(), reportId.toString())).isEqualTo(1);
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorX)).total()).isZero();
        assertThat(asCreditor(creditorA, role(CreditorRole.LEITURA), creditorUser, () -> portal.dispute(d.id()))
                .productReturn().report().status()).isEqualTo("CONFIRMED");
        // confirmada de novo, ou nova declaração com a espera encerrada: 409
        assertThatThrownBy(() -> asOperator(operatorX, () -> disputes.confirmReturnReport(d.id(), reportId)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> report(d, received)).isInstanceOf(ConflictException.class);
        // resolvida: 409
        asOperator(operatorX, () -> disputes.resolve(d.id(), new ResolveCommand("UPHELD", "Produto devolvido", "NONE")));
        assertThatThrownBy(() -> report(d, received)).isInstanceOf(ConflictException.class);
    }

    @Test
    void declineExtensionDirectCloseAndWithdrawalSupersedeTheOpenReport() {
        DisputeView d = awaitingReturn(LocalDate.now().plusDays(10));
        report(d, new ReturnReportCommand("RECEIVED", LocalDate.now(), null));
        UUID first = openReport(d);

        // não confirmar exige o motivo, que o credor vê; a espera continua
        assertThatThrownBy(() -> asOperator(operatorX, () -> disputes.declineReturnReport(d.id(), first, " ")))
                .isInstanceOf(BusinessRuleException.class);
        DisputeView declined = asOperator(operatorX, () -> disputes.declineReturnReport(d.id(), first,
                "O produto chegou de outra empresa"));
        assertThat(declined.productReturn().status()).isEqualTo("AWAITING");
        assertThat(declined.productReturn().report().status()).isEqualTo("DECLINED");
        var seen = asCreditor(creditorA, role(CreditorRole.LEITURA), creditorUser, () -> portal.dispute(d.id()))
                .productReturn().report();
        assertThat(seen.status()).isEqualTo("DECLINED");
        assertThat(seen.declineReason()).isEqualTo("O produto chegou de outra empresa");
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_report_declined' "
                + "and entity_id = ? and reason = 'O produto chegou de outra empresa'", d.id())).isEqualTo(1);

        // prorrogada a espera, a declaração aberta deixa de valer: confirmá-la → 409
        report(d, new ReturnReportCommand("RECEIVED", LocalDate.now(), null));
        UUID beforeExtension = openReport(d);
        asOperator(operatorX, () -> disputes.awaitReturn(d.id(), new AwaitReturnCommand(LocalDate.now().plusDays(20))));
        assertThatThrownBy(() -> asOperator(operatorX, () -> disputes.confirmReturnReport(d.id(), beforeExtension)))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from collection.dispute_return_report where id = ? and status = 'SUPERSEDED'",
                beforeExtension)).isEqualTo(1);

        // registro direto da devolução pela assessoria com declaração aberta: substituída na mesma transação
        report(d, new ReturnReportCommand("RECEIVED", LocalDate.now(), null));
        UUID beforeDirect = openReport(d);
        DisputeView closed = asOperator(operatorX, () -> disputes.closeReturn(d.id(),
                new CloseReturnCommand(true, LocalDate.now())));
        assertThat(closed.productReturn().closedFromReportId()).isNull();
        assertThat(count("select count(*) from collection.dispute_return_report where id = ? and status = 'SUPERSEDED'",
                beforeDirect)).isEqualTo(1);
        assertThat(count("select count(*) from collection.dispute where id = ? and return_closed_report_id is null",
                d.id())).isEqualTo(1);

        // desistência com declaração aberta: substituída, e a contestação retirada não aceita outra
        DisputeView withdrawn = awaitingReturn(LocalDate.now().plusDays(10));
        report(withdrawn, new ReturnReportCommand("RECEIVED", LocalDate.now(), null));
        asOperator(operatorX, () -> disputes.withdraw(withdrawn.id(), "Devedor desistiu"));
        assertThat(count("select count(*) from collection.dispute_return_report where dispute_id = ? and status = 'OPEN'",
                withdrawn.id())).isZero();
        assertThatThrownBy(() -> report(withdrawn, new ReturnReportCommand("RECEIVED", LocalDate.now(), null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void notReceivedAfterTheDueDateIsConfirmedAsNotReturned() {
        DisputeView d = awaitingReturn(LocalDate.now().plusDays(10));
        system(() -> jdbcTemplate.update("update collection.dispute set return_due_date = ? where id = ?",
                LocalDate.now().minusDays(1), d.id()));
        long version = asOperator(operatorX, () -> disputes.get(d.id())).version();
        report(d, new ReturnReportCommand("NOT_RECEIVED", null, null));
        // a declaração incrementa a versão da contestação sem alterá-la (corrida com o registro direto, decisão 1880)
        assertThat(asOperator(operatorX, () -> disputes.get(d.id())).version()).isGreaterThan(version);
        UUID reportId = openReport(d);
        // só a declaração da espera atual entra na pendência e no filtro: com outro prazo, sai das duas
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorX)).total()).isEqualTo(1);
        system(() -> jdbcTemplate.update("update collection.dispute set return_due_date = ? where id = ?",
                LocalDate.now().minusDays(2), d.id()));
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorX)).total()).isZero();
        assertThat(asOperator(operatorX, () -> disputes.search(new DisputeQuery(null, null, null, null, "me", false, false,
                null, null, null, false, false, false, false, null, true), PageQuery.of(0, 20))).content()).isEmpty();
        system(() -> jdbcTemplate.update("update collection.dispute set return_due_date = ? where id = ?",
                LocalDate.now().minusDays(1), d.id()));
        assertThat(system(() -> pendingWork.returnReportsPending(null, operatorX)).total()).isEqualTo(1);
        DisputeView confirmed = asOperator(operatorX, () -> disputes.confirmReturnReport(d.id(), reportId));
        assertThat(confirmed.productReturn().status()).isEqualTo("NOT_RETURNED");
        assertThat(confirmed.productReturn().receivedOn()).isNull();
        assertThat(confirmed.productReturn().closedFromReportId()).isEqualTo(reportId);
        assertThat(count("select count(*) from shared.business_event where event_type = "
                + "'dispute.return_reported_by_creditor_confirmed' and reference_id = ? "
                + "and attributes ->> 'outcome' = 'NOT_RECEIVED'", d.id())).isEqualTo(1);
    }

    @Test
    void httpChecksPermissionBeforeTheLimitAndRequiresTheIdempotencyKey() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        UUID person = Ids.newId();
        String path = "/api/creditor/v1/disputes/" + Ids.newId() + "/return-report";
        String body = "{\"outcome\":\"RECEIVED\",\"reportedOn\":\"" + LocalDate.now() + "\"}";
        // a janela do limitador é o minuto do relógio: começa longe da virada para as chamadas caberem nela
        long second = Instant.now(clock).getEpochSecond() % 60;
        if (second > 40) {
            Thread.sleep((61 - second) * 1000);
        }
        // perfil sem a permissão: 403 sempre, sem gastar o limite da pessoa
        var reader = authentication(ActorAuthentication.of(Actor.creditor(tenant, person, Ids.newId(), creditorA,
                role(CreditorRole.LEITURA))));
        for (int i = 0; i < 12; i++) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("Idempotency-Key", key())
                    .with(reader)).andExpect(status().isForbidden());
        }
        // com a permissão: sem Idempotency-Key -> 400 (conta no limite); a 11ª no minuto -> 429 com Retry-After
        var responder = authentication(ActorAuthentication.of(Actor.creditor(tenant, person, Ids.newId(), creditorA,
                role(CreditorRole.JURIDICO))));
        for (int i = 0; i < 10; i++) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).with(responder))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("Idempotency-Key", key())
                        .with(responder))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    // ------------------------------------------------------------------ apoio

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private UUID openReport(DisputeView d) {
        return asOperator(operatorX, () -> disputes.get(d.id())).productReturn().report().id();
    }

    private DisputeDetail report(DisputeView d, ReturnReportCommand command) {
        return asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser,
                () -> portal.reportReturn(d.id(), command, key()));
    }

    /** Contestação de produto do credor A, com pedido ao credor, aceite da devolução e a espera em curso. */
    private DisputeView awaitingReturn(LocalDate due) {
        DisputeView d = openProduct(company());
        if (!operatorX.equals(asSupervisor(() -> disputes.get(d.id())).assigneeId())) {
            asSupervisor(() -> disputes.assign(d.id(), operatorX, "Analista"));
        }
        CreditorRequestDraft draft = asOperator(operatorX, () -> disputes.draftCreditorRequest(d.id()));
        CreditorRequestView request = asOperator(operatorX, () -> disputes.requestCreditor(d.id(),
                new CreditorRequestCommand(draft.subject(), draft.body(), null, Set.of(), Set.of(), false)));
        drainJobs();
        asCreditor(creditorA, role(CreditorRole.JURIDICO), creditorUser, () -> portal.respond(d.id(),
                new RespondCommand(request.id(), "ACCEPTS_CLAIM", "Aceitamos a devolução", "RETURN_ACCEPTED", null, due),
                List.of()));
        return asOperator(operatorX, () -> disputes.awaitReturn(d.id(), new AwaitReturnCommand(due)));
    }

    private DisputeView openProduct(UUID debtor) {
        load(creditorA, portfolioA, debtor, "300.00");
        UUID caseId = activeCase(debtor, portfolioA).id();
        return asOperator(operatorX, () -> disputes.open(caseId, new OpenDisputeCommand(Set.of(), "PRODUCT_OR_SERVICE",
                "DEBTOR", "Produto chegou com defeito", null, null,
                new ProductClaimInput(null, LocalDate.now().minusDays(10), "RETURN", new BigDecimal("300.00")))));
    }

    private UUID company() {
        String cnpj = TestCnpj.digits();
        return system(() -> ingestion.upsertDebtor(new DebtorRecord(cnpj, "Empresa " + cnpj.substring(0, 4) + " Ltda",
                null, List.of(new ContactRecord("EMAIL", "financeiro" + cnpj.substring(8, 12) + "@empresa.test", null,
                false)), null)).id());
    }

    private static Set<Permission> role(CreditorRole role) {
        return role.permissions();
    }

    private static String key() {
        return "rr-" + UUID.randomUUID();
    }

    private <T> T asCreditor(UUID creditorId, Set<Permission> permissions, UUID person, Supplier<T> action) {
        return tenantExecution.callAs(Actor.creditor(tenant, person, Ids.newId(), creditorId, permissions), action);
    }
}
