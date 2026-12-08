package br.com.gestorcobranca.payment;

import br.com.gestorcobranca.collection.application.port.in.CaseUseCases;
import br.com.gestorcobranca.collection.application.port.in.CaseWorkUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.OpenCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.RequestDetail;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.SuspendCommand;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases.InstructionQuery;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases.InstructionView;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.ImmediateCommand;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.ImmediateStart;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.Ticket;
import br.com.gestorcobranca.creditorrequest.domain.service.InstructionLimits;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorStepUp;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.domain.RetryLaterException;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkItem;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRequest;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkSource;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.security.StepUpProofs;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import br.com.gestorcobranca.shared.storage.MalwareScanner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Portal 3 (ADR 0018): instruções do credor e suspensão imediata do título ou do caso pelo portal. Cobre o isolamento
 * entre credores e na assessoria (roteamento por tema), o perfil sem permissão (sem gastar o código), o MFA errado, a
 * idempotência sem nova verificação, a atomicidade (falha no registro desfaz o efeito), a disputa de duas suspensões do
 * mesmo título, os tetos diários sob concorrência, a suspensão genérica recusada à pessoa do credor, as ações da central
 * e a mensagem de retomada ao credor. A nova verificação do MFA e o comprovante de uso único têm o IT da identidade
 * ({@code CreditorPortalIdentityIT}); aqui são simulados.
 */
class CreditorInstructionsPortalIT extends PaymentTestSupport {

    private static final Set<Permission> SUSPENDER = Set.of(Permission.CREDITOR_PORTAL_OVERVIEW,
            Permission.CREDITOR_REQUEST_SEND, Permission.CREDITOR_TITLE_SUSPEND);
    private static final Set<Permission> SENDER = Set.of(Permission.CREDITOR_PORTAL_OVERVIEW,
            Permission.CREDITOR_REQUEST_SEND);
    private static final Set<Permission> READ_ONLY = Set.of(Permission.CREDITOR_PORTAL_OVERVIEW);
    private static final String CODE = "123456";
    private static final String WRONG = "000000";

    @MockitoBean
    CreditorStepUp stepUp;
    @MockitoBean
    StepUpProofs stepUpProofs;
    @MockitoBean
    MalwareScanner scanner;
    @MockitoSpyBean
    CreditorInstructionUseCases instructionUseCases;
    @Autowired
    CreditorInstructionsPortalUseCases portal;
    @Autowired
    CreditorInstructionDeskUseCases desk;
    @Autowired
    DebtTitleUseCases debtTitles;
    @Autowired
    CaseUseCases cases;
    @Autowired
    List<PendingWorkSource> pendingSources;
    @Autowired
    CaseWorkUseCases work;
    @Autowired
    ApplicationEventPublisher publisher;
    @Autowired
    PlatformTransactionManager transactionManager;

    private UUID person = Ids.newId();
    private final UUID session = Ids.newId();

    private void stubMfa() {
        reset(stepUp, stepUpProofs, scanner);
        when(scanner.engine()).thenReturn("teste");
        when(scanner.scan(any())).thenReturn(new MalwareScanner.ScanResult(MalwareScanner.Verdict.NOT_SCANNED, null));
        for (StepUpPurpose purpose : List.of(StepUpPurpose.TITLE_SUSPEND, StepUpPurpose.CASE_SUSPEND)) {
            when(stepUp.verify(eq(CODE), eq(purpose), anyString())).thenReturn("prova-" + purpose);
            when(stepUp.verify(eq(WRONG), eq(purpose), anyString()))
                    .thenThrow(new BusinessRuleException("identity.step_up_invalid", "Código inválido"));
            when(stepUpProofs.consume(eq("prova-" + purpose), eq(purpose), anyString())).thenReturn(Instant.now());
        }
    }

    @Test
    void creditorSuspendsTitleAndCaseOnTheSpotWithMfaAndTheAgencyIsWarned() {
        provision("p3susp");
        stubMfa();

        // perfil sem a permissão de suspender: 403 antes do código (não gasta tentativa)
        assertThatThrownBy(() -> asCreditor(creditorA, SENDER, () -> portal.suspendTitle(title60,
                suspend("DIRECT_NEGOTIATION", CODE), "chave-susp-sem-0001")))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asCreditor(creditorA, READ_ONLY, () -> portal.suspendCase(title60,
                suspend("DIRECT_NEGOTIATION", CODE), "chave-susp-sem-0002")))
                .isInstanceOf(ScopeAccessDeniedException.class);
        // outro credor não alcança o título (nem sabe que existe)
        assertThatThrownBy(() -> asCreditor(creditorB, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("DIRECT_NEGOTIATION", CODE), "chave-susp-outro-01")))
                .isInstanceOfAny(ScopeAccessDeniedException.class,
                        br.com.gestorcobranca.shared.domain.ResourceNotFoundException.class);
        verify(stepUp, never()).verify(anyString(), any(), anyString());
        // motivo fora da lista fechada
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("QUALQUER_COISA", CODE), "chave-susp-motivo-01")))
                .isInstanceOf(BusinessRuleException.class);
        // a suspensão genérica da assessoria recusa a pessoa do credor (403): só o caso de uso próprio, com MFA e teto
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> debtTitles.suspend(title60, "pelo credor", null)))
                .isInstanceOf(ScopeAccessDeniedException.class);

        // MFA errado: nada gravado
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("DIRECT_NEGOTIATION", WRONG), "chave-susp-errado-1")))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from creditorrequest.request where tenant_id = ? and effect = 'IMMEDIATE'",
                tenant)).isZero();
        assertThat(titleStatus(title60)).isEqualTo("OPEN");

        // falha no registro do pedido (passo 5) desfaz a suspensão já gravada no dono
        // o registro exige a transação do portal (MANDATORY): o stub é feito dentro de uma
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                doThrow(new IllegalStateException("falha simulada no registro")).when(instructionUseCases)
                        .recordImmediate(any(), any()));
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("DIRECT_NEGOTIATION", CODE), "chave-susp-falha-01")))
                .isInstanceOf(IllegalStateException.class);
        reset(instructionUseCases);
        assertThat(titleStatus(title60)).isEqualTo("OPEN");
        assertThat(count("select count(*) from creditorrequest.request where tenant_id = ?", tenant)).isZero();
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? and action = 'debt_title.suspended'",
                tenant)).isZero();

        // suspensão do título: vale na hora, o pedido nasce Concluído e pendente de "Ciente"
        RequestDetail title = asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                new SuspendCommand("DIRECT_NEGOTIATION", "Estamos negociando direto com o cliente.", CODE),
                "chave-susp-titulo-1"));
        assertThat(title.item().situation()).isEqualTo("DONE");
        assertThat(title.item().effect()).isEqualTo("IMMEDIATE");
        assertThat(title.item().protocol()).matches("PC-[0-9A-Z]{4}-[0-9A-Z]{4}");
        assertThat(title.messages()).extracting(m -> m.systemCode()).contains("TITLE_SUSPENDED:DIRECT_NEGOTIATION");
        assertThat(count("select count(*) from debt.debt_title where id = ? and status = 'SUSPENDED' "
                + "and suspension_origin = 'CREDITOR_PORTAL' and creditor_suspension_request_id = ? "
                + "and creditor_suspension_reason = 'DIRECT_NEGOTIATION' and creditor_suspended_at is not null",
                title60, title.item().id())).isEqualTo(1);
        assertThat(count("select count(*) from creditorrequest.request where id = ? and status = 'CLOSED' "
                + "and closed_reason = 'IMMEDIATE_APPLIED' and reason_code = 'DIRECT_NEGOTIATION' "
                + "and acknowledged_at is null and opened_by = ?", title.item().id(), person)).isEqualTo(1);
        // o texto do credor nunca vai para colunas de busca nem para o status do título
        assertThat(count("select count(*) from debt.debt_title where id = ? and status_reason like '%negociando%'",
                title60)).isZero();
        // o comprovante foi consumido na tentativa desfeita (passo 5) e nesta
        verify(stepUpProofs, times(2)).consume(eq("prova-" + StepUpPurpose.TITLE_SUSPEND),
                eq(StepUpPurpose.TITLE_SUSPEND), anyString());

        // repetição com a mesma chave: o mesmo pedido, sem novo código; mesma chave com outro conteúdo: 409
        assertThat(asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                new SuspendCommand("DIRECT_NEGOTIATION", "Estamos negociando direto com o cliente.", CODE),
                "chave-susp-titulo-1")).item().id()).isEqualTo(title.item().id());
        verify(stepUp, times(2)).verify(eq(CODE), eq(StepUpPurpose.TITLE_SUSPEND), anyString());
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("OTHER", CODE), "chave-susp-titulo-1"))).isInstanceOf(ConflictException.class);
        // título já suspenso: 409
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("OTHER", CODE), "chave-susp-titulo-2"))).isInstanceOf(ConflictException.class);

        // a assessoria: quem gerencia casos vê e dá "Ciente"; o operador de outro credor não vê
        assertThat(asManager(() -> desk.search(new InstructionQuery(null, null, "TO_ACKNOWLEDGE", null, false, false),
                PageQuery.of(0, 20))).content()).extracting(r -> r.id()).containsExactly(title.item().id());
        assertThat(asOperatorB(() -> desk.search(new InstructionQuery(null, null, null, null, false, false),
                PageQuery.of(0, 20))).content()).isEmpty();
        assertThatThrownBy(() -> asOperatorB(() -> desk.detail(title.item().id())))
                .isInstanceOfAny(ScopeAccessDeniedException.class,
                        br.com.gestorcobranca.shared.domain.ResourceNotFoundException.class);
        // pendência de "Ciente" no Painel de pendências, com atalho direto para o pedido (item único)
        assertThat(pendingFor(manager, DefaultRoles.GESTOR)).filteredOn(i -> i.type()
                .equals("creditorrequest.suspensions_to_acknowledge")).singleElement().satisfies(i -> {
                    assertThat(i.count().total()).isEqualTo(1);
                    assertThat(i.route()).isEqualTo("/pedidos-dos-credores/" + title.item().id());
                });
        assertThat(pendingFor(operatorB, DefaultRoles.OPERADOR)).noneSatisfy(i ->
                assertThat(i.count().total()).isPositive());
        InstructionView seen = asManager(() -> desk.detail(title.item().id()));
        assertThat(seen.creditorHoldActive()).isTrue();
        assertThat(seen.actions()).contains("ACKNOWLEDGE", "RESUME_TITLE");
        InstructionView acknowledged = asManager(() -> desk.acknowledge(title.item().id()));
        assertThat(acknowledged.acknowledgedAt()).isNotNull();
        assertThat(acknowledged.row().toAcknowledge()).isFalse();
        assertThatThrownBy(() -> asManager(() -> desk.acknowledge(title.item().id())))
                .isInstanceOfAny(ConflictException.class, BusinessRuleException.class);

        // retomada pela assessoria com motivo codificado: o credor recebe a mensagem no pedido de origem; o motivo
        // reservado à integração do credor é recusado à assessoria (SEG-20261207-67)
        assertThatThrownBy(() -> asManager(() -> debtTitles.reactivate(title60, (String) null, null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> asManager(() -> debtTitles.reactivate(title60, "CREDITOR_SYSTEM", null)))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_suspension.release_reason_invalid");
        asManager(() -> debtTitles.reactivate(title60, "CREDITOR_ASKED", null));
        assertThat(count("select count(*) from debt.debt_title where id = ? and creditor_released_request_id = ? "
                + "and creditor_release_reason = 'CREDITOR_ASKED' and creditor_suspension_request_id is null",
                title60, title.item().id())).isEqualTo(1);
        awaitTrue("mensagem de retomada do título", () -> count("select count(*) from creditorrequest.request_message "
                + "where request_id = ? and system_code = 'RESUMED:CREDITOR_ASKED'", title.item().id()) == 1);
        RequestDetail afterResume = asCreditor(creditorA, READ_ONLY, () -> portal.detail(title.item().id()));
        assertThat(afterResume.resumed()).isTrue();

        // suspensão do caso (devedor na carteira do título): marca própria do caso, inelegível
        RequestDetail onCase = asCreditor(creditorA, SUSPENDER, () -> portal.suspendCase(title30,
                suspend("PAYMENT_UNDER_REVIEW", CODE), "chave-susp-caso-001"));
        assertThat(onCase.item().location()).isEqualTo("CASE");
        assertThat(onCase.messages()).extracting(m -> m.systemCode()).contains("CASE_SUSPENDED:PAYMENT_UNDER_REVIEW");
        UUID caseId = system(() -> jdbcTemplate.queryForObject("select case_id from creditorrequest.request where id = ?",
                UUID.class, onCase.item().id()));
        assertThat(count("select count(*) from collection.collection_case where id = ? and creditor_hold_since is not null "
                + "and creditor_hold_reason = 'PAYMENT_UNDER_REVIEW' and creditor_hold_request_id = ? and not eligible",
                caseId, onCase.item().id())).isEqualTo(1);
        // já suspenso a pedido do credor: 409
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendCase(title60,
                suspend("OTHER", CODE), "chave-susp-caso-002"))).isInstanceOf(ConflictException.class);
        assertThat(asManager(() -> desk.detail(onCase.item().id())).creditorHoldActive()).isTrue();
        assertThatThrownBy(() -> asManager(() -> cases.releaseCreditorHold(caseId, "CREDITOR_SYSTEM")))
                .isInstanceOf(BusinessRuleException.class);
        asManager(() -> cases.releaseCreditorHold(caseId, "SITUATION_RESOLVED"));
        assertThat(asManager(() -> desk.detail(onCase.item().id())).creditorHoldActive()).isFalse();
        awaitTrue("mensagem de retomada do caso", () -> count("select count(*) from creditorrequest.request_message "
                + "where request_id = ? and system_code = 'RESUMED:SITUATION_RESOLVED'", onCase.item().id()) == 1);
        assertThat(count("select count(*) from collection.collection_case where id = ? and creditor_hold_since is null "
                + "and creditor_hold_release_reason = 'SITUATION_RESOLVED' and creditor_hold_released_request_id = ?",
                caseId, onCase.item().id())).isEqualTo(1);

        // suspensão seguinte do título já retomado, pela assessoria: o pedido antigo não é mais a suspensão em vigor
        asManager(() -> debtTitles.suspend(title60, "Conferência interna", null));
        InstructionView old = asManager(() -> desk.detail(title.item().id()));
        assertThat(old.creditorHoldActive()).isFalse();
        assertThat(old.actions()).doesNotContain("RESUME_TITLE");
        asManager(() -> debtTitles.reactivate(title60, (String) null, null));

        // Meus pedidos: só os do próprio credor
        assertThat(asCreditor(creditorA, READ_ONLY, () -> portal.list("DONE", false, 0, 20)).content())
                .extracting(i -> i.id()).contains(title.item().id(), onCase.item().id());
        assertThat(asCreditor(creditorB, READ_ONLY, () -> portal.list("DONE", false, 0, 20)).content()).isEmpty();
        assertThatThrownBy(() -> asCreditor(creditorB, READ_ONLY, () -> portal.detail(title.item().id())))
                .isInstanceOfAny(ScopeAccessDeniedException.class,
                        br.com.gestorcobranca.shared.domain.ResourceNotFoundException.class);
    }

    @Test
    void twoSuspensionsOfTheSameTitleAtOnceApplyOnceAndTheDailyCeilingHoldsUnderConcurrency() throws Exception {
        provision("p3teto");
        stubMfa();

        // duas suspensões do mesmo título ao mesmo tempo (chaves diferentes): uma vale, a outra recebe 409
        List<Object> race = concurrently(2, i -> portal.suspendTitle(title30, suspend("OTHER", CODE),
                "chave-corrida-000" + i));
        assertThat(race).filteredOn(r -> r instanceof RequestDetail).hasSize(1);
        assertThat(race).filteredOn(r -> r instanceof ConflictException).hasSize(1);
        assertThat(count("select count(*) from creditorrequest.request where title_id = ? and effect = 'IMMEDIATE'",
                title30)).isEqualTo(1);

        // teto por pessoa: as anteriores contam; na borda, duas ao mesmo tempo → uma passa e a outra recebe 429
        int used = 1;
        List<UUID> titles = new ArrayList<>();
        for (int i = 0; i < InstructionLimits.PER_PERSON + 1; i++) {
            titles.add(debtorWithTitle(creditorA, portfolioA, 700 + i, "Devedor Teto " + i, "TT-" + i, "100.00")[1]);
        }
        int next = 0;
        while (used < InstructionLimits.PER_PERSON - 1) {
            UUID t = titles.get(next);
            int n = next++;
            asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(t, suspend("OTHER", CODE),
                    "chave-teto-%04d".formatted(n)));
            used++;
        }
        UUID first = titles.get(next);
        UUID second = titles.get(next + 1);
        List<Object> edge = concurrently(2, i -> portal.suspendTitle(i == 0 ? first : second, suspend("OTHER", CODE),
                "chave-borda-000" + i));
        assertThat(edge).filteredOn(r -> r instanceof RequestDetail).hasSize(1);
        assertThat(edge).filteredOn(r -> r instanceof LimitExceededException).hasSize(1);
        assertThat(count("select count(*) from creditorrequest.request where opened_by = ? and effect = 'IMMEDIATE'",
                person)).isEqualTo(InstructionLimits.PER_PERSON);
        // a recusa por teto não gasta o código nem grava efeito
        reset(stepUp);
        UUID last = titles.get(next + 2);
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(last,
                suspend("OTHER", CODE), "chave-teto-final-01")))
                .isInstanceOf(LimitExceededException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.daily_limit");
        verify(stepUp, never()).verify(anyString(), any(), anyString());
        // outra pessoa do mesmo credor ainda suspende (teto do credor é outro)
        person = Ids.newId();
        stubMfa();
        assertThat(asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(last, suspend("OTHER", CODE),
                "chave-teto-outra-01")).item().situation()).isEqualTo("DONE");
    }

    @Test
    void instructionsAreRoutedByThemeAndTheAgencyAnswersInTheConversation() {
        provision("p3instr");
        stubMfa();

        // sem a permissão de enviar: 403; outro credor não abre no título alheio
        assertThatThrownBy(() -> asCreditor(creditorA, READ_ONLY, () -> portal.open(info("TITLE", title60), List.of(),
                "chave-instr-sem-01"))).isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asCreditor(creditorB, SENDER, () -> portal.open(info("TITLE", title60), List.of(),
                "chave-instr-outro-1")))
                .isInstanceOfAny(ScopeAccessDeniedException.class,
                        br.com.gestorcobranca.shared.domain.ResourceNotFoundException.class);

        RequestDetail info = asCreditor(creditorA, SENDER, () -> portal.open(info("TITLE", title60), List.of(),
                "chave-instr-info-01"));
        assertThat(info.item().situation()).isEqualTo("RECEIVED");
        assertThat(info.item().agencyRespondsBy()).isNotNull();
        // mesma chave: o mesmo pedido
        assertThat(asCreditor(creditorA, SENDER, () -> portal.open(info("TITLE", title60), List.of(),
                "chave-instr-info-01")).item().id()).isEqualTo(info.item().id());
        // aviso de duplicado
        assertThat(asCreditor(creditorA, SENDER, () -> portal.similarOpen("INFORMATION", "TITLE", title60, null)))
                .hasValueSatisfying(i -> assertThat(i.id()).isEqualTo(info.item().id()));
        // o texto do credor fica cifrado na conversa
        assertThat(count("select count(*) from creditorrequest.request_message where request_id = ? "
                + "and body_encrypted is not null", info.item().id())).isEqualTo(1);

        // a assessoria: o operador que não é responsável do caso não age; o gestor assume, pergunta e conclui
        assertThatThrownBy(() -> asOperator(() -> desk.detail(info.item().id())))
                .isInstanceOfAny(ScopeAccessDeniedException.class,
                        br.com.gestorcobranca.shared.domain.ResourceNotFoundException.class);
        InstructionView taken = asManager(() -> desk.take(info.item().id()));
        assertThat(taken.row().situation()).isEqualTo("IN_ANALYSIS");
        assertThat(asCreditor(creditorA, READ_ONLY, () -> portal.detail(info.item().id())).item().situation())
                .isEqualTo("IN_ANALYSIS");
        asManager(() -> desk.reply(info.item().id(), "Pode confirmar a data do contato?", true));
        RequestDetail asked = asCreditor(creditorA, SENDER, () -> portal.detail(info.item().id()));
        assertThat(asked.item().awaitingYou()).isTrue();
        assertThat(asked.canReply()).isTrue();
        assertThat(asCreditor(creditorA, SENDER, () -> portal.list("AWAITING_YOU", false, 0, 20)).content())
                .extracting(i -> i.id()).containsExactly(info.item().id());
        asCreditor(creditorA, SENDER, () -> portal.reply(info.item().id(), "Foi ontem à tarde.", List.of(),
                "chave-instr-resp-01"));
        assertThat(asCreditor(creditorA, SENDER, () -> portal.detail(info.item().id())).item().awaitingYou()).isFalse();
        // registro (Informação) se encerra com "Ciente", não com "Concluir" nem "Recusar" (decisões 1942 e 1961)
        assertThatThrownBy(() -> asManager(() -> desk.complete(info.item().id(), null, "Registrado.")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> asManager(() -> desk.decline(info.item().id(), "Não se aplica.")))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.acknowledge_instead");
        assertThat(asManager(() -> desk.detail(info.item().id())).actions()).doesNotContain("DECLINE");
        InstructionView done = asManager(() -> desk.acknowledge(info.item().id()));
        assertThat(done.row().situation()).isEqualTo("DONE");
        assertThat(asCreditor(creditorA, SENDER, () -> portal.detail(info.item().id())).messages())
                .extracting(m -> m.systemCode()).contains("IN_ANALYSIS", "ACKNOWLEDGED");

        // retomada da cobrança de um título (fluxo operacional): quem gerencia títulos conclui com a referência
        RequestDetail resume = asCreditor(creditorA, SENDER, () -> portal.open(new OpenCommand("RESUME", "TITLE",
                title30, null, "Pode retomar a cobrança deste título."), List.of(), "chave-instr-ret-01"));
        InstructionView completed = asManager(() -> desk.complete(resume.item().id(), "REF-123", "Retomada feita."));
        assertThat(completed.row().situation()).isEqualTo("DONE");
        assertThat(completed.effectReference()).isEqualTo("REF-123");
        assertThat(asCreditor(creditorA, SENDER, () -> portal.detail(resume.item().id())).messages())
                .extracting(m -> m.systemCode()).contains("COMPLETED");
        // concluído não responde mais
        assertThatThrownBy(() -> asCreditor(creditorA, SENDER, () -> portal.reply(info.item().id(), "Mais uma coisa",
                List.of(), "chave-instr-resp-02"))).isInstanceOfAny(ConflictException.class, BusinessRuleException.class);

        // Outro no credor: triagem reclassifica para Retomar cobrança; quem gerencia a carteira recusa com motivo
        RequestDetail other = asCreditor(creditorA, SENDER, () -> portal.open(new OpenCommand("OTHER", "CREDITOR", null,
                null, "Queremos mudar o horário de contato."), List.of(), "chave-instr-outro-01"));
        assertThat(asManager(() -> desk.reclassify(other.item().id(), "RESUME"))).isPresent();
        InstructionView declined = asManager(() -> desk.decline(other.item().id(), "Fora do contrato atual."));
        assertThat(declined.row().situation()).isEqualTo("DECLINED");
        assertThat(asCreditor(creditorA, SENDER, () -> portal.detail(other.item().id())).messages())
                .extracting(m -> m.systemCode()).contains("RECLASSIFIED:RESUME", "DECLINED");

        // situação do devedor: só o Compliance (dado sensível); a triagem não vê; só o próprio remetente no credor
        RequestDetail debtor = asCreditor(creditorA, SENDER, () -> portal.open(new OpenCommand("DEBTOR_SITUATION",
                "TITLE", title60, null, "O cliente informou uma situação delicada."), List.of(), "chave-instr-sit-01"));
        assertThat(as(manager, DefaultRoles.SUPERVISOR, CreditorScope.ALL, () -> desk.search(
                new InstructionQuery("DEBTOR_SITUATION", null, null, null, false, false), PageQuery.of(0, 20)))
                .content()).isEmpty();
        assertThat(as(manager, DefaultRoles.COMPLIANCE, CreditorScope.ALL, () -> desk.search(
                new InstructionQuery("DEBTOR_SITUATION", null, null, null, false, false), PageQuery.of(0, 20)))
                .content()).extracting(r -> r.id()).containsExactly(debtor.item().id());
        UUID me = person;
        person = Ids.newId();
        assertThat(asCreditor(creditorA, SENDER, () -> portal.list("IN_PROGRESS", false, 0, 20)).content())
                .extracting(i -> i.id()).doesNotContain(debtor.item().id());
        person = me;
        assertThat(asCreditor(creditorA, SENDER, () -> portal.list("IN_PROGRESS", false, 0, 20)).content())
                .extracting(i -> i.id()).contains(debtor.item().id());

        // isolamento: outro credor não lê nem responde
        assertThat(asCreditor(creditorB, SENDER, () -> portal.list("IN_PROGRESS", false, 0, 20)).content()).isEmpty();
        assertThatThrownBy(() -> asCreditor(creditorB, SENDER, () -> portal.reply(other.item().id(), "Oi", List.of(),
                "chave-instr-b-0001")))
                .isInstanceOfAny(ScopeAccessDeniedException.class,
                        br.com.gestorcobranca.shared.domain.ResourceNotFoundException.class);
    }

    @Test
    void creditorHoldOnTheCaseSurvivesTheLegalStageAndItsReturn() {
        provision("p3jur");
        stubMfa();
        UUID caseId = system(() -> jdbcTemplate.queryForObject("select id from collection.collection_case "
                + "where debtor_id = ? and portfolio_id = ?", UUID.class, debtor, portfolioA));
        asManager(() -> cases.sendToLegal(caseId, "Ajuizamento"));

        // caso no jurídico continua sendo o caso ativo do título: a suspensão do credor vale e é marca própria
        RequestDetail held = asCreditor(creditorA, SUSPENDER, () -> portal.suspendCase(title60,
                suspend("DEBT_UNDER_REVIEW", CODE), "chave-juridico-0001"));
        assertThat(held.item().situation()).isEqualTo("DONE");
        assertThat(count("select count(*) from collection.collection_case where id = ? and status = 'LEGAL' "
                + "and creditor_hold_request_id = ?", caseId, held.item().id())).isEqualTo(1);

        // a volta do jurídico não apaga a marca: o caso segue fora da fila e da régua até a assessoria retomar
        assertThat(asManager(() -> cases.returnFromLegal(caseId, "Retorno")).status()).isEqualTo("OPEN");
        assertThat(count("select count(*) from collection.collection_case where id = ? and creditor_hold_since is not null "
                + "and not eligible and eligibility_reasons like '%CREDITOR_SUSPENDED%'", caseId)).isEqualTo(1);
        assertThat(asManager(() -> cases.get(caseId)).creditorHold()).isNotNull();

        asManager(() -> cases.releaseCreditorHold(caseId, "CREDITOR_ASKED"));
        assertThat(count("select count(*) from collection.collection_case where id = ? and creditor_hold_since is null "
                + "and coalesce(eligibility_reasons, '') not like '%CREDITOR_SUSPENDED%'", caseId)).isEqualTo(1);
        awaitTrue("mensagem de retomada do caso", () -> count("select count(*) from creditorrequest.request_message "
                + "where request_id = ? and system_code = 'RESUMED:CREDITOR_ASKED'", held.item().id()) == 1);
    }

    @Test
    void theAssigneeReclassifiesOutOfReachAndTheLinkSaysWhetherTheRequestOpens() {
        provision("p3recl");
        stubMfa();
        UUID caseId = caseOf(portfolioA);
        system(() -> jdbcTemplate.update("update identity.app_user set status = 'ACTIVE' where id = ?", operator));
        asManager(() -> work.assign(caseId, new CaseWorkUseCases.AssignCommand(operator, null, "Carteira do operador")));

        // Informação no título: o responsável do caso trabalha o pedido; o link da ficha abre para ele e para o gestor
        RequestDetail info = asCreditor(creditorA, SENDER, () -> portal.open(info("TITLE", title60), List.of(),
                "chave-recl-info-01"));
        UUID id = info.item().id();
        assertThat(asOperator(() -> desk.openable(id))).isTrue();
        assertThat(asOperatorB(() -> desk.openable(id))).isFalse();
        assertThat(asOperator(() -> desk.detail(id)).actions()).contains("RECLASSIFY");

        // reclassificado para Outro (triagem): a reclassificação fica gravada e o responsável deixa de ver (204)
        assertThat(asOperator(() -> desk.reclassify(id, "OTHER"))).isEmpty();
        assertThat(count("select count(*) from creditorrequest.request where id = ? and routed_theme = 'OTHER'", id))
                .isEqualTo(1);
        assertThat(count("select count(*) from creditorrequest.request_message where request_id = ? "
                + "and system_code = 'RECLASSIFIED:OTHER'", id)).isEqualTo(1);
        assertThat(asOperator(() -> desk.openable(id))).isFalse();
        assertThat(asManager(() -> desk.openable(id))).isTrue();
        assertThat(asOperatorB(() -> desk.openable(id))).isFalse();
        assertThat(asManager(() -> desk.openable(Ids.newId()))).isFalse();

        // a carteira de outro credor não existe para o credor A (anti-enumeração)
        assertThatThrownBy(() -> asCreditor(creditorA, SENDER, () -> portal.open(new OpenCommand("SUSPEND",
                "PORTFOLIO", null, portfolioB, "Suspender a carteira."), List.of(), "chave-recl-cart-01")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void sensitiveReasonTakesNoNoteAndTheRecordRequiresTheOwnersEffect() {
        provision("p3sens");
        stubMfa();

        // "Situação do devedor" com observação: recusado antes do código (SEG-20261207-66)
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                new SuspendCommand("DEBTOR_SITUATION", "O cliente está internado.", CODE), "chave-sens-nota-01")))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.sensitive_note");
        verify(stepUp, never()).verify(anyString(), any(), anyString());
        assertThat(count("select count(*) from creditorrequest.request where tenant_id = ?", tenant)).isZero();

        // sem observação: vale, e o status do título é neutro (o motivo sensível não aparece fora do pedido)
        RequestDetail held = asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                suspend("DEBTOR_SITUATION", CODE), "chave-sens-ok-0001"));
        assertThat(count("select count(*) from debt.debt_title where id = ? and creditor_suspension_request_id = ? "
                + "and status_reason = 'Suspenso a pedido do credor (portal)'", title60, held.item().id()))
                .isEqualTo(1);
        // nem o código do motivo sai nas visões lidas por toda a operação (SEG-20261207-68): só no pedido
        assertThat(asManager(() -> debtTitles.get(title60)).creditorSuspensionReason()).isNull();
        RequestDetail onCase = asCreditor(creditorA, SUSPENDER, () -> portal.suspendCase(title60,
                suspend("DEBTOR_SITUATION", CODE), "chave-sens-caso-01"));
        assertThat(asManager(() -> cases.get(caseOf(portfolioA))).creditorHold())
                .satisfies(h -> assertThat(h.reason()).isNull())
                .satisfies(h -> assertThat(h.requestId()).isEqualTo(onCase.item().id()));

        // o registro do pedido (passo 5) confere o efeito no dono: sem ele, falha e nada fica gravado
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        long before = count("select count(*) from creditorrequest.request where tenant_id = ?", tenant);
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> tx.execute(status -> {
            ImmediateStart start = instructionUseCases.prepareImmediate(new ImmediateCommand("TITLE", title30, "OTHER",
                    null), "chave-sens-sem-ef1");
            assertThat(start).isInstanceOf(Ticket.class);
            return instructionUseCases.recordImmediate((Ticket) start, null);
        }))).isInstanceOf(IllegalStateException.class);
        // ticket que não veio do passo 1: recusado
        Ticket foreign = Ids::newId;
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> tx.execute(status ->
                instructionUseCases.recordImmediate(foreign, null)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(count("select count(*) from creditorrequest.request where tenant_id = ?", tenant)).isEqualTo(before);
        assertThat(titleStatus(title30)).isEqualTo("OPEN");
    }

    @Test
    void anonymizationClosesTheDebtorsOpenInstructions() {
        provision("p3anon");
        stubMfa();
        RequestDetail open = asCreditor(creditorA, SENDER, () -> portal.open(info("TITLE", title60), List.of(),
                "chave-anon-info-01"));

        DebtorAnonymized event = new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), debtor);
        tenantExecution.inTenant(tenant, "test.publish", () -> publisher.publishEvent(event));
        awaitTrue("anonimização consumida", () -> count("select count(*) from shared.consumed_event "
                + "where consumer = 'creditorrequest.debtor-anonymized' and event_id = ?", event.eventId()) == 1);

        assertThat(count("select count(*) from creditorrequest.request where id = ? and status = 'CLOSED' "
                + "and closed_reason = 'ANONYMIZED'", open.item().id())).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where tenant_id = ? and action = 'creditor_request.closed'",
                tenant)).isEqualTo(1);
        // encerrado: não responde; e o devedor anonimizado não recebe pedido novo
        assertThatThrownBy(() -> asCreditor(creditorA, SENDER, () -> portal.reply(open.item().id(), "Mais uma coisa",
                List.of(), "chave-anon-resp-01"))).isInstanceOfAny(ConflictException.class, BusinessRuleException.class);
        assertThatThrownBy(() -> asCreditor(creditorA, SENDER, () -> portal.open(new OpenCommand("RESUME", "TITLE",
                title30, null, "Pode retomar."), List.of(), "chave-anon-novo-01")))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.debtor_anonymized");
    }

    @Test
    void theCreditorsDailyCeilingCountsEveryPerson() {
        provision("p3tetoc");
        stubMfa();
        List<UUID> titles = new ArrayList<>();
        for (int i = 0; i <= InstructionLimits.PER_CREDITOR; i++) {
            titles.add(debtorWithTitle(creditorA, portfolioA, 800 + i, "Devedor Credor " + i, "TC-" + i, "100.00")[1]);
        }
        int next = 0;
        for (int p = 0; p < InstructionLimits.PER_CREDITOR / InstructionLimits.PER_PERSON; p++) {
            person = Ids.newId();
            for (int i = 0; i < InstructionLimits.PER_PERSON; i++) {
                UUID t = titles.get(next);
                int n = next++;
                asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(t, suspend("OTHER", CODE),
                        "chave-tetoc-%04d".formatted(n)));
            }
        }
        double rejected = rejectedByLimit("title_suspensions");
        person = Ids.newId();
        UUID last = titles.get(next);
        assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(last,
                suspend("OTHER", CODE), "chave-tetoc-final")))
                .isInstanceOf(LimitExceededException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.daily_limit");
        assertThat(rejectedByLimit("title_suspensions")).isEqualTo(rejected + 1);
        assertThat(titleStatus(last)).isEqualTo("OPEN");
    }

    @Test
    void aBusyTitleOrCaseAnswersRetryLaterInsteadOfHoldingTheConnection() throws Exception {
        provision("p3busy");
        stubMfa();

        // outra transação segura a linha do título: a suspensão espera pouco e devolve "tente de novo"
        try (Holder holder = hold("select id from debt.debt_title where id = ? for update", title60)) {
            assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60,
                    suspend("OTHER", CODE), "chave-busy-titulo1")))
                    .isInstanceOf(RetryLaterException.class)
                    .hasFieldOrPropertyWithValue("code", "title.busy");
        }
        assertThat(titleStatus(title60)).isEqualTo("OPEN");

        // outra transação segura a trava dos casos do devedor: idem na suspensão do caso
        try (Holder holder = hold("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                "collection.case:" + tenant + ":" + debtor)) {
            assertThatThrownBy(() -> asCreditor(creditorA, SUSPENDER, () -> portal.suspendCase(title60,
                    suspend("OTHER", CODE), "chave-busy-caso-01")))
                    .isInstanceOf(RetryLaterException.class)
                    .hasFieldOrPropertyWithValue("code", "case.busy");
        }
        assertThat(count("select count(*) from creditorrequest.request where tenant_id = ?", tenant)).isZero();
        // livre de novo: vale
        assertThat(asCreditor(creditorA, SUSPENDER, () -> portal.suspendTitle(title60, suspend("OTHER", CODE),
                "chave-busy-titulo2")).item().situation()).isEqualTo("DONE");
    }

    /** Transação de outra thread segurando uma trava até o fechamento. */
    private final class Holder implements AutoCloseable {
        private final ExecutorService pool = Executors.newSingleThreadExecutor();
        private final CountDownLatch held = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final Future<?> task;

        private Holder(String sql, Object arg) throws InterruptedException {
            task = pool.submit(() -> tenantExecution.inTenant(tenant, "test.hold", () -> {
                jdbcTemplate.query(sql, rs -> null, arg);
                held.countDown();
                try {
                    release.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
        }

        @Override
        public void close() throws Exception {
            release.countDown();
            task.get(30, TimeUnit.SECONDS);
            pool.shutdownNow();
        }
    }

    private Holder hold(String sql, Object arg) throws InterruptedException {
        return new Holder(sql, arg);
    }

    private double rejectedByLimit(String limit) {
        var counter = meterRegistry.find("creditor_requests.daily_limit.rejected").tag("limit", limit).counter();
        return counter == null ? 0 : counter.count();
    }

    private UUID caseOf(UUID portfolioId) {
        return system(() -> jdbcTemplate.queryForObject("select id from collection.collection_case "
                + "where debtor_id = ? and portfolio_id = ?", UUID.class, debtor, portfolioId));
    }

    private List<PendingWorkItem> pendingFor(UUID userId, String role) {
        Set<Permission> permissions = DefaultRoles.forTenant().stream().filter(d -> d.code().equals(role)).findFirst()
                .orElseThrow().permissions();
        CreditorScope scope = userId.equals(operatorB) ? CreditorScope.of(Set.of(creditorB)) : CreditorScope.ALL;
        Actor actor = new Actor(Actor.ActorType.USER, userId, tenant, Ids.newId(), role, permissions, scope);
        PendingWorkSource source = pendingSources.stream().filter(p -> p.id().equals("creditorrequest")).findFirst()
                .orElseThrow();
        Instant now = Instant.now();
        java.time.ZonedDateTime midnight = today.atStartOfDay(br.com.gestorcobranca.shared.config.TimeConfig.BUSINESS_ZONE);
        return tenantExecution.callAs(actor, () -> source.appliesTo(actor) ? source.pendingFor(new PendingWorkRequest(
                actor, now, today, midnight.toInstant(), midnight.plusDays(1).toInstant(), 3)) : List.of());
    }

    private static SuspendCommand suspend(String reason, String code) {
        return new SuspendCommand(reason, null, code);
    }

    private static OpenCommand info(String location, UUID titleId) {
        return new OpenCommand("INFORMATION", location, titleId, null, "O devedor nos procurou para negociar.");
    }

    private String titleStatus(UUID titleId) {
        return system(() -> jdbcTemplate.queryForObject("select status from debt.debt_title where id = ?", String.class,
                titleId));
    }

    private interface Attempt {
        Object run(int index);
    }

    /** Dispara as tentativas juntas, cada uma como a pessoa do credor; devolve o resultado ou a exceção de cada. */
    private List<Object> concurrently(int n, Attempt attempt) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        UUID who = person;
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return asCreditor(creditorA, who, SUSPENDER, () -> attempt.run(index));
                    } catch (RuntimeException e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Como na requisição do portal: o ator na sessão, sem transação aberta (o portal abre a sua). */
    private <T> T asCreditor(UUID creditorId, Set<Permission> permissions, Supplier<T> action) {
        return asCreditor(creditorId, person, permissions, action);
    }

    private <T> T asCreditor(UUID creditorId, UUID who, Set<Permission> permissions, Supplier<T> action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(ActorAuthentication.of(Actor.creditor(tenant, who, session, creditorId, permissions)));
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }
}
