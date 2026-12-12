package br.com.gestorcobranca.collection;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorRequestCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorRequestDraft;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.EvidenceView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ProductClaimInput;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ResolveCommand;
import br.com.gestorcobranca.collection.application.port.in.requests.DisputeRequestContexts;
import br.com.gestorcobranca.collection.application.port.in.requests.DisputeRequestContexts.CreditorMessageDocument;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases.MessageUpload;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases.MessagesView;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DeskConversation;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.RequestQuery;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.service.CreditorRequestTestHooks;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContactRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.organization.application.port.in.CreditorDisputeContactUseCases;
import br.com.gestorcobranca.pendingwork.application.port.in.PendingWorkUseCases;
import br.com.gestorcobranca.organization.application.port.in.CreditorDisputeContactUseCases.DisputeContactCommand;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.DomainException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.domain.RetryLaterException;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.events.collection.DisputeCreditorRequested;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.support.JsonContract;
import br.com.gestorcobranca.support.TestCnpj;
import br.com.gestorcobranca.support.TestPdfs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mensagens do credor na contestação (fase C2, decisões 1885–1896 e 1901, ADR 0016) contra o PostgreSQL real: escopo por
 * assessoria, credor e responsável; tetos diários contados no banco sob trava; idempotência sem o texto em claro;
 * quarentena e juntada como evidência com a conferência refeita no collection (SEG-20261205-74); encerramento pela
 * contestação, pedido formal e anonimização (SEG-20261205-75); nada muda a contestação, o caso ou os títulos. Correções
 * da revisão (decisões 1898–1899; SEG-20261205-77 a -81): ordem do envio, espera curta na trava, devedor anonimizado,
 * nome neutro na juntada, tetos por credor e poder de detecção dos testes de privacidade.
 */
@Import(DisputeWorkflowIT.MailConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class CreditorDisputeMessagesIT extends CollectionTestSupport {

    /** Marcador fictício: nunca pode aparecer em log, evento, métrica ou auditoria. */
    private static final String MARKER = "Marcador-Ficticio-C2-7731";

    @Autowired
    CreditorDisputeContactUseCases disputeContacts;
    @Autowired
    CreditorDisputeMessagesUseCases portal;
    @Autowired
    CreditorRequestDeskUseCases desk;
    @Autowired
    CreditorRequestQueries queries;
    @Autowired
    DisputeRequestContexts contexts;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    tools.jackson.databind.json.JsonMapper json;
    @Autowired
    WebApplicationContext context;
    @Autowired
    BlindIndex blindIndex;
    @Autowired
    PendingWorkUseCases pendingWork;

    private final UUID creditorUser = Ids.newId();
    private final UUID colleague = Ids.newId();
    private UUID otherTenant;

    @BeforeEach
    void setUp() {
        // outra assessoria provisionada primeiro (o suporte guarda só a última)
        provision("crmsgo");
        otherTenant = tenant;
        provision("crmsg");
        system(() -> disputeContacts.create(creditorA, new DisputeContactCommand(null, "Equipe de contestações",
                "contestacoes@bancoa.test", null, "PRIMARY")));
    }

    @Test
    void conversationIsScopedAndNeverChangesTheDispute(CapturedOutput output) {
        DisputeView d = requested();
        long disputeVersion = d.version();
        String titleStatus = d.titles().getFirst().status();

        // credor B, contestação sem pedido ao credor e inexistente: o mesmo 404; só o credor B fica no log de acesso
        long deniedBefore = deniedCount();
        assertThatThrownBy(() -> asCreditor(creditorB, CreditorRole.JURIDICO, creditorUser, () -> portal.messages(d.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(deniedCount()).isEqualTo(deniedBefore + 1);
        assertThatThrownBy(() -> send(creditorB, d.id(), "Olá", List.of(), key()))
                .isInstanceOf(ResourceNotFoundException.class);
        long deniedAfterB = deniedCount();
        DisputeView withoutRequest = openProduct(company());
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser,
                () -> portal.messages(withoutRequest.id()))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser,
                () -> portal.messages(Ids.newId()))).isInstanceOf(ResourceNotFoundException.class);
        assertThat(deniedCount()).isEqualTo(deniedAfterB);
        // Consulta lê, não envia (403 sem gastar teto nem gravar)
        MessagesView empty = asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id()));
        assertThat(empty.messages()).isEmpty();
        assertThat(empty.readOnly()).isFalse();
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.LEITURA, creditorUser,
                () -> portal.send(d.id(), "Olá", List.of(), key()))).isInstanceOf(ScopeAccessDeniedException.class);
        assertThat(count("select count(*) from creditorrequest.request")).isZero();
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.daily_limit'"))
                .isZero();
        // texto obrigatório e sem caracteres de direção
        assertThatThrownBy(() -> send(creditorA, d.id(), "   ", List.of(), key())).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> send(creditorA, d.id(), "a‮b", List.of(), key()))
                .isInstanceOf(BusinessRuleException.class);
        // PDF com JavaScript recusado antes de gravar
        assertThatThrownBy(() -> send(creditorA, d.id(), "Segue", List.of(pdf("nota.pdf", TestPdfs.withJavaScript())), key()))
                .isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code",
                        "creditor_request.document_pdf_active_content");
        assertThat(count("select count(*) from creditorrequest.request_message")).isZero();

        String text = "Segue a nota de entrega. " + MARKER;
        String firstKey = key();
        byte[] note = TestPdfs.blank();
        MessagesView sent = send(creditorA, d.id(), text, List.of(pdf("nota-" + MARKER + ".pdf", note)), firstKey);
        assertThat(sent.awaitingAgency()).isTrue();
        assertThat(sent.agencyDueOn()).isAfter(LocalDate.now());
        assertThat(sent.messages()).singleElement().satisfies(m -> {
            assertThat(m.author()).isEqualTo("YOU");
            assertThat(m.text()).isEqualTo(text);
            assertThat(m.documents()).singleElement().satisfies(doc -> {
                assertThat(doc.status()).isEqualTo("IN_VERIFICATION");
                assertThat(doc.sha256()).isNull();
            });
        });
        JsonContract.assertMatches(json.valueToTree(sent), "creditor-portal/dispute-messages.txt");
        assertThat(asCreditor(creditorA, CreditorRole.LEITURA, colleague, () -> portal.messages(d.id())).messages())
                .extracting(m -> m.author()).containsExactly("TEAM");

        // repetição com a mesma chave: nada novo; mesma chave com outro conteúdo: 409
        send(creditorA, d.id(), text, List.of(pdf("nota-" + MARKER + ".pdf", note)), firstKey);
        assertThat(count("select count(*) from creditorrequest.request_message")).isEqualTo(1);
        assertThat(count("select count(*) from creditorrequest.request_document")).isEqualTo(1);
        assertThatThrownBy(() -> send(creditorA, d.id(), "Outro texto", List.of(), firstKey))
                .isInstanceOf(ConflictException.class);
        // a impressão do pedido idempotente não tem o texto em claro nem com hash sem chave
        assertThat(count("select count(*) from shared.idempotency_key where scope = 'creditorrequest.message'"))
                .isEqualTo(1);
        assertThat(count("select count(*) from shared.idempotency_key where request_hash = ? or request_hash = ?",
                sha256(text), sha256(text.strip()))).isZero();
        // poder de detecção (SEG-20261205-80): a impressão esperada com o HMAC está lá; a canônica com o texto em
        // claro ou com SHA-256 sem chave, não
        String hmac = system(() -> blindIndex.of(tenant, "creditor_request.message_text", text));
        assertThat(count("select count(*) from shared.idempotency_key where request_hash = ?",
                sha256("DISPUTE|" + d.id() + "|" + hmac + "|" + sha256(note)))).isEqualTo(1);
        assertThat(count("select count(*) from shared.idempotency_key where request_hash in (?, ?)",
                sha256("DISPUTE|" + d.id() + "|" + text + "|" + sha256(note)),
                sha256("DISPUTE|" + d.id() + "|" + sha256(text) + "|" + sha256(note)))).isZero();
        // texto e nome do arquivo cifrados no banco; o nome nunca vai para a chave do armazenamento
        assertThat(count("select count(*) from creditorrequest.request_message where body_encrypted like ?",
                "%" + MARKER + "%")).isZero();
        assertThat(count("select count(*) from creditorrequest.request_document where file_name_encrypted like ? "
                + "or file_key like ?", "%" + MARKER + "%", "%" + MARKER + "%")).isZero();

        // documento em verificação: 404 para baixar
        UUID documentId = sent.messages().getFirst().documents().getFirst().id();
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.LEITURA, creditorUser,
                () -> portal.download(d.id(), documentId))).isInstanceOf(ResourceNotFoundException.class);

        // assessoria: escopo por credor, por assessoria e o responsável
        assertThatThrownBy(() -> asOperator(operatorZ, () -> desk.conversationOfDispute(d.id())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> tenantExecution.callAs(new Actor(Actor.ActorType.USER, Ids.newId(), otherTenant,
                Ids.newId(), "SUPERVISOR", Set.of(Permission.DISPUTE_MANAGE), CreditorScope.ALL),
                () -> desk.conversationOfDispute(d.id()))).isInstanceOf(ResourceNotFoundException.class);
        DeskConversation seen = asOperator(operatorY, () -> desk.conversationOfDispute(d.id()));
        assertThat(seen.awaitingAgency()).isTrue();
        assertThat(seen.messages()).singleElement().satisfies(m -> assertThat(m.authorName()).isNull());
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and details ->> 'disputeId' = ?", d.id().toString())).isEqualTo(1);
        assertThatThrownBy(() -> asOperator(operatorY, () -> reply(seen.requestId(), "Respondo eu")))
                .isInstanceOfAny(ConflictException.class, ScopeAccessDeniedException.class);

        // pendência e fila: o responsável vê as suas; quem gerencia vê todas do escopo
        assertThat(system(() -> queries.awaitingDisputeMessages(null, null, LocalDate.now())).total()).isEqualTo(1);
        assertThat(asOperator(operatorX, () -> desk.search(new RequestQuery("AWAITING", null, true, false),
                PageQuery.of(0, 20))).content()).extracting(i -> i.disputeId()).containsExactly(d.id());
        assertThat(asOperator(operatorY, () -> desk.search(new RequestQuery("AWAITING", null, true, false),
                PageQuery.of(0, 20))).content()).isEmpty();
        assertThat(asOperator(operatorZ, () -> desk.search(new RequestQuery(null, null, false, false),
                PageQuery.of(0, 20))).content()).isEmpty();
        assertThat(asOperator(operatorZ, () -> desk.search(new RequestQuery(null, creditorA, false, false),
                PageQuery.of(0, 20))).content()).isEmpty();
        // a pendência pelo agregador: o responsável vê 1 (com a âncora do bloco); o não atribuído e o de outro credor, 0
        assertThat(pendingCount(operatorX)).isEqualTo(1);
        assertThat(asOperator(operatorX, () -> pendingWork.mine()).items().stream()
                .filter(i -> i.type().equals("creditorrequest.dispute_messages")).findFirst().orElseThrow().fragment())
                .isEqualTo("mensagens-do-credor");
        assertThat(pendingCount(operatorY)).isZero();
        assertThat(pendingCount(operatorZ)).isZero();

        // resposta do responsável: sai da pendência; o credor vê a forma reduzida do nome (decisão 1893 revista)
        DeskConversation answered = asOperator(operatorX, () -> reply(seen.requestId(), "Recebemos, obrigado."));
        assertThat(answered.awaitingAgency()).isFalse();
        assertThat(answered.messages()).last().satisfies(m -> assertThat(m.authorName()).isEqualTo("Operador X"));
        assertThat(asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id())).messages())
                .extracting(m -> m.author(), m -> m.authorName())
                .containsExactly(org.assertj.core.groups.Tuple.tuple("YOU", null),
                        org.assertj.core.groups.Tuple.tuple("AGENCY", "Operador X."));
        assertThat(system(() -> queries.awaitingDisputeMessages(null, null, LocalDate.now())).total()).isZero();

        // verificação: liberado → o credor baixa; um recusado nunca
        drainRequests();
        MessagesView verified = asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id()));
        assertThat(verified.messages().getFirst().documents().getFirst().status()).isEqualTo("AVAILABLE");
        assertThat(asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.download(d.id(), documentId))
                .sha256()).isEqualTo(sha256(note));
        assertThat(count("select count(*) from shared.access_log where event_type = 'FILE_DOWNLOADED' "
                + "and details ->> 'resourceId' = ? and details ->> 'origin' = 'creditor_portal'", documentId.toString()))
                .isEqualTo(1);

        MessagesView second = send(creditorA, d.id(), "Mais um documento", List.of(pdf("b.pdf", TestPdfs.blank())), key());
        UUID rejected = second.messages().getLast().documents().getFirst().id();
        system(() -> jdbcTemplate.update("update creditorrequest.request_document set status = 'REJECTED', "
                + "verdict = 'INFECTED', file_key = null, scanned_at = now() where id = ?", rejected));
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.LEITURA, creditorUser,
                () -> portal.download(d.id(), rejected))).isInstanceOf(ResourceNotFoundException.class);

        // juntada como evidência: só disponível, idempotente, documento de outra conversa → 404
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.attachAsEvidence(seen.requestId(), rejected)))
                .isInstanceOf(ConflictException.class);
        asOperator(operatorX, () -> desk.attachAsEvidence(seen.requestId(), documentId));
        asOperator(operatorX, () -> desk.attachAsEvidence(seen.requestId(), documentId));
        List<EvidenceView> evidences = asOperator(operatorX, () -> disputes.listEvidence(d.id())).stream()
                .filter(e -> documentId.equals(e.creditorMessageDocumentId())).toList();
        assertThat(evidences).singleElement().satisfies(e -> assertThat(e.sha256()).isEqualTo(sha256(note)));
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.creditor_document_attached' "
                + "and entity_id = ?", d.id())).isEqualTo(1);
        DisputeView other = requested();
        UUID otherRequest = send(creditorA, other.id(), "Outra contestação", List.of(), key()).messages().getFirst().id();
        UUID otherConversation = system(() -> jdbcTemplate.queryForObject(
                "select request_id from creditorrequest.request_message where id = ?", UUID.class, otherRequest));
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.attachAsEvidence(otherConversation, documentId)))
                .isInstanceOf(ResourceNotFoundException.class);
        // documento alterado entre a verificação e a juntada: a conferência do collection recusa (409)
        assertThatThrownBy(() -> asOperator(operatorX, () -> new TransactionTemplate(transactionManager).execute(s ->
                contexts.attachCreditorMessageDocument(d.id(), new CreditorMessageDocument(Ids.newId(),
                        "application/pdf", TestPdfs.blank().length, "0".repeat(64),
                        new ByteArrayInputStream(TestPdfs.blank()))))))
                .isInstanceOf(ConflictException.class);
        // tipo declarado diferente do conteúdo: 409 (SEG-20261205-80)
        assertThatThrownBy(() -> asOperator(operatorX, () -> new TransactionTemplate(transactionManager).execute(s ->
                contexts.attachCreditorMessageDocument(d.id(), new CreditorMessageDocument(Ids.newId(),
                        "image/png", TestPdfs.blank().length, sha256(TestPdfs.blank()),
                        new ByteArrayInputStream(TestPdfs.blank()))))))
                .isInstanceOf(ConflictException.class);
        // nome neutro na evidência juntada (SEG-20261205-78): o nome original nunca chega ao collection
        assertThat(count("select count(*) from collection.dispute_evidence where file_name like ? or file_key like ?",
                "%" + MARKER + "%", "%" + MARKER + "%")).isZero();
        assertThat(count("select count(*) from collection.dispute_evidence where creditor_message_document_id = ? "
                + "and file_name = 'documento-do-credor.pdf'", documentId)).isEqualTo(1);
        // documento do mesmo credor, de outra contestação: 404 no portal
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.LEITURA, creditorUser,
                () -> portal.download(other.id(), documentId))).isInstanceOf(ResourceNotFoundException.class);
        // verificação esgotada (FAILED): 404
        MessagesView third = send(creditorA, d.id(), "Mais um", List.of(pdf("c.pdf", TestPdfs.blank())), key());
        UUID failed = third.messages().getLast().documents().getFirst().id();
        system(() -> jdbcTemplate.update("update creditorrequest.request_document set status = 'FAILED', file_key = null "
                + "where id = ?", failed));
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.LEITURA, creditorUser,
                () -> portal.download(d.id(), failed))).isInstanceOf(ResourceNotFoundException.class);

        // nada mudou na contestação nem nos títulos: situação, prazos e a situação de cada título
        DisputeView after = asOperator(operatorX, () -> disputes.get(d.id()));
        assertThat(after.status()).isEqualTo(d.status());
        assertThat(after.responseDueDate()).isEqualTo(d.responseDueDate());
        assertThat(after.internalDueDate()).isEqualTo(d.internalDueDate());
        assertThat(after.awaitingCreditorSince()).isEqualTo(d.awaitingCreditorSince());
        assertThat(after.outcome()).isEqualTo(d.outcome());
        assertThat(after.titles()).extracting(t -> t.status()).containsExactlyElementsOf(
                d.titles().stream().map(t -> t.status()).toList());
        assertThat(after.titles().getFirst().status()).isEqualTo(titleStatus);
        // a juntada sobe a versão (RC-09)
        assertThat(after.version()).isGreaterThan(disputeVersion);

        // auditoria e eventos sem o texto nem o nome do arquivo; logs sem o marcador
        assertThat(count("select count(*) from shared.audit_event where action like 'creditor_request.%' "
                + "and (after_state::text like ? or metadata::text like ?)", "%" + MARKER + "%", "%" + MARKER + "%"))
                .isZero();
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_request.message_sent' "
                + "and actor_type = 'CREDITOR' and entity_id = ?", d.id())).isEqualTo(3);
        assertThat(count("select count(*) from shared.business_event where event_type like 'creditor_request.%' "
                + "and attributes::text like ?", "%" + MARKER + "%")).isZero();
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.message_sent'"))
                .isEqualTo(4);
        assertThat(output.getAll()).doesNotContain(MARKER);
    }

    @Test
    void sameKeySentTwiceAtTheSameTimeIsWrittenOnce() throws Exception {
        DisputeView d = requested();
        for (int i = 0; i < 19; i++) {
            send(creditorA, d.id(), "Mensagem " + i, List.of(), key());
        }
        // a mesma chave, ao mesmo tempo, com 19 gravadas: as duas recebem a conversa e só uma mensagem é gravada (RC-06)
        String same = key();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MessagesView>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> send(creditorA, d.id(), "A mesma mensagem", List.of(), same)));
            }
            for (Future<MessagesView> f : results) {
                assertThat(f.get(20, TimeUnit.SECONDS).messages()).hasSize(20);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from creditorrequest.request_message")).isEqualTo(20);
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.daily_limit'"))
                .isZero();
    }

    @Test
    void creditorCapsCountEveryDisputeOfTheCreditor() throws Exception {
        DisputeView d = requested();
        DisputeView other = requested();
        send(creditorA, other.id(), "Primeira", List.of(), key());
        UUID otherRequest = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, other.id()));
        UUID firstMessage = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request_message where request_id = ?", UUID.class, otherRequest));
        // quase 500 MB recebidos hoje do credor (em outra contestação): um documento a mais passa do teto de bytes
        system(() -> jdbcTemplate.update("insert into creditorrequest.request_document (id, tenant_id, version, "
                + "created_at, updated_at, request_id, message_id, creditor_id, content_type, size_bytes, sha256, status) "
                + "values (gen_random_uuid(), ?, 0, now(), now(), ?, ?, ?, 'application/pdf', ?, ?, 'FAILED')",
                tenant, otherRequest, firstMessage, creditorA, 500L * 1024 * 1024 - 10, "0".repeat(64)));
        long filesBefore = storedFiles();
        httpSend(d.id(), "Com anexo", TestPdfs.blank()).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("creditor_request.daily_limit"));
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.daily_limit' "
                + "and attributes ->> 'limit' = 'creditor_bytes'")).isEqualTo(1);
        assertThat(storedFiles()).isEqualTo(filesBefore);
        // a recusa não abriu conversa nesta contestação; sem anexo ainda passa (o teto de bytes só conta documentos)
        assertThat(count("select count(*) from creditorrequest.request where context_id = ?", d.id())).isZero();
        assertThat(send(creditorA, d.id(), "Sem anexo", List.of(), key()).messages()).hasSize(1);

        // 200 mensagens do credor hoje, quase todas em outra contestação: a próxima, nesta, é recusada pelo teto do credor
        system(() -> jdbcTemplate.update("insert into creditorrequest.request_message (id, tenant_id, version, "
                + "created_at, updated_at, request_id, creditor_id, sequence_number, kind, author_type, author_id, "
                + "body_encrypted) select gen_random_uuid(), ?, 0, now(), now(), ?, ?, 1 + g, 'TEXT', 'CREDITOR', ?, "
                + "'cifrado' from generate_series(1, 198) g", tenant, otherRequest, creditorA, creditorUser));
        assertThat(count("select count(*) from creditorrequest.request_message where creditor_id = ? "
                + "and author_type = 'CREDITOR'", creditorA)).isEqualTo(200);
        httpSend(d.id(), "Mais uma", null).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("creditor_request.daily_limit"));
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.daily_limit' "
                + "and attributes ->> 'limit' = 'creditor_messages'")).isEqualTo(1);
    }

    @Test
    void anonymizedDebtorKeepsDisputeTextsAndDocumentsButForgetsNames() throws Exception {
        DisputeView d = requested();
        send(creditorA, d.id(), "Segue a nota " + MARKER, List.of(pdf("nota-" + MARKER + ".pdf", TestPdfs.blank()),
                pdf("recibo-" + MARKER + ".pdf", TestPdfs.withTitle("Recibo"))), key());
        drainRequests();
        UUID requestId = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, d.id()));
        List<UUID> documentIds = system(() -> jdbcTemplate.queryForList("select id from "
                + "creditorrequest.request_document where request_id = ? order by created_at, id", UUID.class, requestId));
        UUID attached = documentIds.get(0);
        UUID notAttached = documentIds.get(1);
        asOperator(operatorX, () -> desk.attachAsEvidence(requestId, attached));
        asOperator(operatorX, () -> reply(requestId, "Recebido, analisando."));
        String copyKey = system(() -> jdbcTemplate.queryForObject(
                "select file_key from creditorrequest.request_document where id = ?", String.class, attached));
        assertThat(count("select count(*) from collection.dispute_evidence where file_name like ? or file_key like ?",
                "%" + MARKER + "%", "%" + MARKER + "%")).isZero();

        publishAndAwait(new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), d.debtorId()),
                "creditorrequest.debtor-anonymized");
        // decisão 1892 revista: texto dos dois lados e documentos ficam (também a cópia juntada); só os nomes saem
        assertThat(count("select count(*) from creditorrequest.request_message where request_id = ? and kind = 'TEXT' "
                + "and body_encrypted is not null and anonymized_at is null", requestId)).isEqualTo(2);
        assertThat(count("select count(*) from creditorrequest.request_document where request_id = ? "
                + "and status = 'AVAILABLE' and file_key is not null and file_name_encrypted is null", requestId))
                .isEqualTo(2);
        assertThat(system(() -> jdbcTemplate.queryForObject(
                "select file_key from creditorrequest.request_document where id = ?", String.class, attached)))
                .isEqualTo(copyKey);
        assertThat(Files.exists(storageRoot().resolve(copyKey))).isTrue();
        MessagesView kept = asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser, () -> portal.messages(d.id()));
        assertThat(kept.messages().getFirst().text()).contains(MARKER);
        assertThat(kept.messages().getFirst().documents()).allSatisfy(doc -> assertThat(doc.fileName()).isNull());
        assertThat(asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser, () -> portal.download(d.id(), attached))
                .fileName()).isNull();
        // auditoria só com quantidades
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_request.anonymized' "
                + "and metadata ->> 'scope' = 'DISPUTE' and metadata ->> 'textsKept' = '2' "
                + "and metadata ->> 'documentsKept' = '2' and metadata ->> 'namesRemoved' = '2'")).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where metadata::text like ?", "%" + MARKER + "%"))
                .isZero();
        // a leitura da assessoria registra que a conversa é de devedor anonimizado (só como prova)
        asOperator(operatorX, () -> desk.conversationOfDispute(d.id()));
        assertThat(count("select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and details ->> 'disputeId' = ? and details ->> 'anonymizedDebtor' = 'true'", d.id().toString()))
                .isEqualTo(1);
        // sem cópia nova no collection depois da anonimização
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.attachAsEvidence(requestId, notAttached)))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.debtor_anonymized");
        // novo envio dos dois lados: 409, sem gravar mensagem nem arquivo (1899)
        long filesBefore = storedFiles();
        assertThatThrownBy(() -> send(creditorA, d.id(), "Depois", List.of(pdf("f.pdf", TestPdfs.blank())), key()))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.debtor_anonymized");
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.reply(requestId, "Depois",
                List.of(upload("g.pdf", TestPdfs.blank())), key())))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.debtor_anonymized");
        assertThat(storedFiles()).isEqualTo(filesBefore);
        assertThat(count("select count(*) from creditorrequest.request_message where request_id = ?", requestId))
                .isEqualTo(2);
    }

    @Test
    void agencyAttachmentsGoThroughQuarantineAndKeepTheirOwnCaps() throws Exception {
        DisputeView d = requested();
        send(creditorA, d.id(), "Pergunta", List.of(), key());
        UUID requestId = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, d.id()));
        // a mesma conferência da entrada do credor: PDF com JavaScript, seis arquivos, sem chave
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.reply(requestId, "Segue",
                List.of(upload("x.pdf", TestPdfs.withJavaScript())), key())))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.document_pdf_active_content");
        List<CreditorRequestDeskUseCases.DocumentUpload> six = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            six.add(upload("f" + i + ".pdf", TestPdfs.blank()));
        }
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.reply(requestId, "Segue", six, key())))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.reply(requestId, "Segue", List.of(), null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(count("select count(*) from creditorrequest.request_document")).isZero();

        // resposta com documento: quarentena, verificação na mesma transação, idempotente pela chave
        String replyKey = key();
        byte[] statement = TestPdfs.withTitle("Extrato " + MARKER);
        DeskConversation answered = asOperator(operatorX, () -> desk.reply(requestId, "Segue o extrato " + MARKER,
                List.of(upload("extrato-" + MARKER + ".pdf", statement)), replyKey));
        asOperator(operatorX, () -> desk.reply(requestId, "Segue o extrato " + MARKER,
                List.of(upload("extrato-" + MARKER + ".pdf", statement)), replyKey));
        assertThat(count("select count(*) from creditorrequest.request_message where author_type = 'USER'"))
                .isEqualTo(1);
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.reply(requestId, "Outro texto", List.of(),
                replyKey))).isInstanceOf(ConflictException.class);
        String hmac = system(() -> blindIndex.of(tenant, "creditor_request.reply_text", "Segue o extrato " + MARKER));
        assertThat(count("select count(*) from shared.idempotency_key where scope = 'creditorrequest.reply' "
                + "and request_hash = ?", sha256(requestId + "|" + hmac + "|" + sha256(statement)))).isEqualTo(1);
        UUID agencyDoc = answered.messages().getLast().documents().getFirst().id();
        assertThat(answered.messages().getLast().documents().getFirst().fromAgency()).isTrue();
        assertThat(count("select count(*) from creditorrequest.request_document where id = ? "
                + "and status = 'PENDING_SCAN' and file_key like '%quarantine%'", agencyDoc)).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_request.message_answered' "
                + "and metadata ->> 'documentIds' = ?", agencyDoc.toString())).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where metadata::text like ?", "%" + MARKER + "%"))
                .isZero();
        drainRequests();

        // o credor: quem responde contestações baixa (com registro); a Consulta vê, mas não baixa (o mesmo 404)
        MessagesView reader = asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id()));
        assertThat(reader.messages().getLast().documents()).singleElement().satisfies(doc -> {
            assertThat(doc.fromAgency()).isTrue();
            assertThat(doc.downloadable()).isFalse();
            // nem o nome original (SEG-20261211-01)
            assertThat(doc.fileName()).isNull();
        });
        assertThatThrownBy(() -> asCreditor(creditorA, CreditorRole.LEITURA, creditorUser,
                () -> portal.download(d.id(), agencyDoc))).isInstanceOf(ResourceNotFoundException.class);
        assertThat(asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser, () -> portal.messages(d.id())).messages()
                .getLast().documents().getFirst().downloadable()).isTrue();
        assertThat(asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser, () -> portal.messages(d.id())).messages()
                .getLast().documents().getFirst().fileName()).contains(MARKER);
        assertThat(asCreditor(creditorA, CreditorRole.JURIDICO, creditorUser, () -> portal.download(d.id(), agencyDoc))
                .sha256()).isEqualTo(sha256(statement));
        assertThat(count("select count(*) from shared.access_log where event_type = 'FILE_DOWNLOADED' "
                + "and details ->> 'resourceId' = ? and details ->> 'direction' = 'to_creditor'", agencyDoc.toString()))
                .isEqualTo(1);
        // documento da assessoria nunca vira evidência "do credor"
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.attachAsEvidence(requestId, agencyDoc)))
                .isInstanceOf(ResourceNotFoundException.class);

        // documentos da assessoria não gastam os tetos do credor (10 por contestação e dia)
        List<CreditorRequestDeskUseCases.DocumentUpload> five = new ArrayList<>();
        for (int j = 0; j < 5; j++) {
            five.add(upload("a" + j + ".pdf", TestPdfs.withTitle("A" + j)));
        }
        asOperator(operatorX, () -> desk.reply(requestId, "Mais documentos", five, key()));
        List<MessageUpload> creditorFive = new ArrayList<>();
        for (int j = 0; j < 5; j++) {
            creditorFive.add(pdf("c" + j + ".pdf", TestPdfs.withTitle("C" + j)));
        }
        send(creditorA, d.id(), "Do credor", creditorFive, key());
        List<MessageUpload> creditorMore = new ArrayList<>();
        for (int j = 0; j < 5; j++) {
            creditorMore.add(pdf("e" + j + ".pdf", TestPdfs.withTitle("E" + j)));
        }
        send(creditorA, d.id(), "Do credor de novo", creditorMore, key());
        // a assessoria já enviou 6 hoje nesta contestação: mais 5 passa do teto dela (429, sem gravar)
        long filesBefore = storedFiles();
        List<CreditorRequestDeskUseCases.DocumentUpload> over = new ArrayList<>();
        for (int j = 0; j < 5; j++) {
            over.add(upload("o" + j + ".pdf", TestPdfs.withTitle("O" + j)));
        }
        assertThatThrownBy(() -> asOperator(operatorX, () -> desk.reply(requestId, "Passou", over, key())))
                .isInstanceOf(LimitExceededException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.daily_limit");
        assertThat(storedFiles()).isEqualTo(filesBefore);
        // pela API (sem a transação externa do teste): 429 e o evento da recusa confirmado na mesma transação
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var http = multipart("/api/v1/creditor-requests/" + requestId + "/replies")
                .file(new MockMultipartFile("message", "", "application/json",
                        "{\"text\":\"Passou\"}".getBytes(StandardCharsets.UTF_8)));
        for (int j = 0; j < 5; j++) {
            http.file(new MockMultipartFile("files", "h" + j + ".pdf", "application/pdf", TestPdfs.withTitle("H" + j)));
        }
        mvc.perform(http.header("Idempotency-Key", key()).with(authentication(ActorAuthentication.of(new Actor(
                        Actor.ActorType.USER, operatorX, tenant, Ids.newId(), "OPERATOR", Set.of(Permission.DISPUTE_WORK),
                        CreditorScope.ALL)))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("creditor_request.daily_limit"));
        assertThat(storedFiles()).isEqualTo(filesBefore);
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.daily_limit' "
                + "and attributes ->> 'limit' = 'agency_dispute_documents'")).isEqualTo(1);
    }

    @Test
    void agencyReplyRacingTheAnonymizationWaitsAndIsRefused() throws Exception {
        DisputeView d = requested();
        send(creditorA, d.id(), "Antes", List.of(), key());
        UUID requestId = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, d.id()));
        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> anonymization = pool.submit(() -> system(() -> new TransactionTemplate(transactionManager)
                    .execute(s -> {
                        queries.lockDebtorForAnonymization(d.debtorId());
                        locked.countDown();
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        queries.markDebtorAnonymized(d.debtorId(), Instant.now(), Ids.newId());
                        return null;
                    })));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<DeskConversation> racing = pool.submit(() -> asOperator(operatorX,
                    () -> desk.reply(requestId, "Durante", List.of(), key())));
            anonymization.get(20, TimeUnit.SECONDS);
            assertThatThrownBy(() -> racing.get(20, TimeUnit.SECONDS))
                    .cause().isInstanceOf(ConflictException.class)
                    .hasFieldOrPropertyWithValue("code", "creditor_request.debtor_anonymized");
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from creditorrequest.request_message")).isEqualTo(1);
    }

    @Test
    void agencyReplyOverHttpIsMultipartWithIdempotencyKey() throws Exception {
        DisputeView d = requested();
        send(creditorA, d.id(), "Pergunta", List.of(), key());
        UUID requestId = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, d.id()));
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var operator = authentication(ActorAuthentication.of(new Actor(Actor.ActorType.USER, operatorX, tenant,
                Ids.newId(), "OPERATOR", Set.of(Permission.DISPUTE_WORK), CreditorScope.ALL)));
        String path = "/api/v1/creditor-requests/" + requestId + "/replies";
        MockMultipartFile message = new MockMultipartFile("message", "", "application/json",
                "{\"text\":\"Segue o extrato\"}".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile file = new MockMultipartFile("files", "extrato.pdf", "application/pdf", TestPdfs.blank());
        // sem chave: recusado sem gravar
        mvc.perform(multipart(path).file(message).file(file).with(operator))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(multipart(path).file(message).file(file).header("Idempotency-Key", key()).with(operator))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.messages[1].documents[0].fromAgency").value(true));
        assertThat(count("select count(*) from creditorrequest.request_document d join creditorrequest.request_message m "
                + "on m.id = d.message_id where m.author_type = 'USER'")).isEqualTo(1);
    }

    @Test
    void sendRacingTheAnonymizationWaitsAndIsRefused() throws Exception {
        DisputeView d = requested();
        send(creditorA, d.id(), "Antes", List.of(), key());
        // a anonimização segura a trava exclusiva do devedor; o envio concorrente espera e vê o marcador
        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> anonymization = pool.submit(() -> system(() -> new TransactionTemplate(transactionManager)
                    .execute(s -> {
                        queries.lockDebtorForAnonymization(d.debtorId());
                        locked.countDown();
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        queries.markDebtorAnonymized(d.debtorId(), Instant.now(), Ids.newId());
                        return null;
                    })));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<MessagesView> racing = pool.submit(() -> send(creditorA, d.id(), "Durante", List.of(), key()));
            anonymization.get(20, TimeUnit.SECONDS);
            assertThatThrownBy(() -> racing.get(20, TimeUnit.SECONDS))
                    .cause().isInstanceOf(ConflictException.class)
                    .hasFieldOrPropertyWithValue("code", "creditor_request.debtor_anonymized");
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from creditorrequest.request_message")).isEqualTo(1);
    }

    @Test
    void sendWaitingTooLongForALockIsRefusedWithBusy() throws Exception {
        DisputeView d = requested();
        // trava do credor segurada além do lock_timeout (3 s): 429 busy pela API, sem arquivo nem mensagem (SEG-20261207-60)
        long filesBefore = storedFiles();
        holdingLockLongerThanTheTimeout(() -> queries.lockCreditor(creditorA), () -> {
            long started = System.nanoTime();
            httpSend(d.id(), "Na fila", TestPdfs.blank())
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().string("Retry-After", "3"))
                    .andExpect(jsonPath("$.code").value("creditor_request.busy"));
            assertThat(Duration.ofNanos(System.nanoTime() - started))
                    .isBetween(Duration.ofSeconds(2), Duration.ofSeconds(10));
            return null;
        });
        assertThat(storedFiles()).isEqualTo(filesBefore);
        // a trava do devedor (anonimização em andamento) dá a mesma recusa
        holdingLockLongerThanTheTimeout(() -> queries.lockDebtorForAnonymization(d.debtorId()), () -> {
            assertThatThrownBy(() -> send(creditorA, d.id(), "Também na fila", List.of(), key()))
                    .isInstanceOf(RetryLaterException.class)
                    .hasFieldOrPropertyWithValue("code", "creditor_request.busy");
            return null;
        });
        assertThat(count("select count(*) from creditorrequest.request_message")).isZero();
    }

    /** Outra transação segura a trava até a ação terminar (bem além do lock_timeout de 3 s do envio). */
    private void holdingLockLongerThanTheTimeout(Runnable lock, Callable<Void> action) throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            Future<?> holder = pool.submit(() -> system(() -> new TransactionTemplate(transactionManager).execute(s -> {
                lock.run();
                locked.countDown();
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            })));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            action.call();
            release.countDown();
            holder.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void replyIsRefusedOnceTheDisputeIsClosedEvenBeforeTheConversationCloses() {
        DisputeView d = requested();
        send(creditorA, d.id(), "Pergunta", List.of(), key());
        UUID requestId = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, d.id()));
        // contestação encerrada sem evento (a reação ainda não fechou a conversa): a resposta é recusada (RC-01)
        system(() -> jdbcTemplate.update("update collection.dispute set status = 'WITHDRAWN', resolved_at = now() where id = ?", d.id()));
        assertThat(count("select count(*) from creditorrequest.request where id = ? and status = 'OPEN'", requestId))
                .isEqualTo(1);
        assertThatThrownBy(() -> asOperator(operatorX, () -> reply(requestId, "Resposta")))
                .isInstanceOf(ConflictException.class);
        assertThat(count("select count(*) from creditorrequest.request_message where author_type = 'USER'")).isZero();
    }

    @Test
    void dailyCapIsCountedInTheDatabaseUnderLock() throws Exception {
        DisputeView d = requested();
        for (int i = 0; i < 19; i++) {
            send(creditorA, d.id(), "Mensagem " + i, List.of(), key());
        }
        // duas ao mesmo tempo com 19 gravadas: só uma passa
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MessagesView>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                int n = i;
                Callable<MessagesView> call = () -> send(creditorA, d.id(), "Concorrente " + n, List.of(), key());
                results.add(pool.submit(call));
            }
            int ok = 0;
            int refused = 0;
            for (Future<MessagesView> f : results) {
                try {
                    f.get();
                    ok++;
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(LimitExceededException.class);
                    refused++;
                }
            }
            assertThat(ok).isEqualTo(1);
            assertThat(refused).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from creditorrequest.request_message")).isEqualTo(20);
        // recusa por teto com documento: o arquivo gravado antes da trava não fica no armazenamento (RC-03)
        // (pela API, como em produção: a recusa confirma a transação só com o evento; o evento da recusa concorrente
        // acima foi desfeito com a transação externa do teste)
        long filesBefore = storedFiles();
        httpSend(d.id(), "A 21", TestPdfs.blank())
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("creditor_request.daily_limit"));
        assertThat(storedFiles()).isEqualTo(filesBefore);
        assertThat(count("select count(*) from creditorrequest.request_document")).isZero();
        // o evento da recusa fica gravado na mesma transação da recusa (SEG-20261205-77)
        assertThat(count("select count(*) from shared.business_event where event_type = 'creditor_request.daily_limit' "
                + "and attributes ->> 'limit' = 'dispute_messages'")).isEqualTo(1);
        assertThatThrownBy(() -> send(creditorA, d.id(), "A 21ª", List.of(), key()))
                .isInstanceOf(LimitExceededException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.daily_limit")
                .satisfies(e -> assertThat(((LimitExceededException) e).retryAfterSeconds()).isPositive());

        // 40 envios simultâneos no teto: todos recusados (teto ou espera curta), rápido e sem esgotar conexões
        ExecutorService burst = Executors.newFixedThreadPool(40);
        long started = System.nanoTime();
        try {
            List<Future<MessagesView>> results = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                int n = i;
                results.add(burst.submit(() -> send(creditorA, d.id(), "Rajada " + n, List.of(), key())));
            }
            for (Future<MessagesView> f : results) {
                assertThatThrownBy(() -> f.get(30, TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .cause().isInstanceOf(RetryLaterException.class);
            }
        } finally {
            burst.shutdownNow();
        }
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
        assertThat(count("select count(*) from creditorrequest.request_message")).isEqualTo(20);
    }

    @Test
    void formalRequestClosingAndAnonymization() throws Exception {
        DisputeView d = requested();
        send(creditorA, d.id(), "Pergunta do credor " + MARKER, List.of(pdf("c.pdf", TestPdfs.blank())), key());
        UUID requestId = system(() -> jdbcTemplate.queryForObject(
                "select id from creditorrequest.request where context_id = ?", UUID.class, d.id()));

        // pedido formal ao credor: registrado na conversa e a conversa sai da pendência
        DisputeCreditorRequested formal = new DisputeCreditorRequested(Ids.newId(), tenant, Instant.now(), d.id(),
                creditorA, Ids.newId(), 2);
        publishAndAwait(formal, "creditorrequest.formal-request");
        MessagesView afterFormal = asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id()));
        assertThat(afterFormal.awaitingAgency()).isFalse();
        assertThat(afterFormal.messages()).extracting(m -> m.kind()).containsExactly("TEXT", "FORMAL_REQUEST_SENT");
        // o mesmo evento de novo não duplica (consumo idempotente)
        publishAndAwait(formal, "creditorrequest.formal-request");
        assertThat(count("select count(*) from creditorrequest.request_message where kind = 'FORMAL_REQUEST_SENT'"))
                .isEqualTo(1);

        // contestação resolvida: conversa encerrada, só leitura; envio → 409
        asSupervisor(() -> disputes.resolve(d.id(), new ResolveCommand("REJECTED", "Sem fundamento", null)));
        awaitTrue("conversa encerrada", () -> count("select count(*) from creditorrequest.request where id = ? "
                + "and status = 'CLOSED'", requestId) == 1);
        assertThat(asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id())).readOnly())
                .isTrue();
        long filesBefore = storedFiles();
        assertThatThrownBy(() -> send(creditorA, d.id(), "Ainda aqui?", List.of(pdf("g.pdf", TestPdfs.blank())), key()))
                .isInstanceOf(ConflictException.class);
        assertThat(storedFiles()).isEqualTo(filesBefore);
        assertThatThrownBy(() -> asSupervisor(() -> reply(requestId, "Resposta tardia")))
                .isInstanceOf(DomainException.class);

        // anonimização do devedor com a contestação resolvida: a conversa fica (decisão 1892 revista), sem os nomes
        publishAndAwait(new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), d.debtorId()),
                "creditorrequest.debtor-anonymized");
        assertThat(count("select count(*) from creditorrequest.request_message where request_id = ? and kind = 'TEXT' "
                + "and body_encrypted is not null", requestId)).isEqualTo(1);
        assertThat(count("select count(*) from creditorrequest.request_document where request_id = ? "
                + "and file_name_encrypted is not null", requestId)).isZero();

        // prazo de retenção CREDITOR_REQUESTS (padrão de 1.825 dias) ainda não vencido: nada sai
        assertThat(CreditorRequestTestHooks.runRetention(applicationContext, tenant, Instant.now())).isZero();
        List<String> retainedKeys = system(() -> jdbcTemplate.queryForList("select file_key from "
                + "creditorrequest.request_document where request_id = ? and file_key is not null", String.class,
                requestId));
        assertThat(retainedKeys).isNotEmpty()
                .allSatisfy(k -> assertThat(Files.exists(storageRoot().resolve(k))).isTrue());
        // vencido (corte depois do encerramento): texto e documentos saem, com auditoria só de quantidades
        assertThat(CreditorRequestTestHooks.runRetention(applicationContext, tenant,
                Instant.now().plus(Duration.ofDays(1_826)))).isEqualTo(1);
        assertThat(count("select count(*) from creditorrequest.request_message where request_id = ? and kind = 'TEXT' "
                + "and (body_encrypted is not null or anonymized_at is null)", requestId)).isZero();
        assertThat(count("select count(*) from creditorrequest.request_document where request_id = ? "
                + "and (status <> 'REMOVED' or file_key is not null or file_name_encrypted is not null)", requestId))
                .isZero();
        // o arquivo sai do armazenamento depois do commit da transação do job
        assertThat(retainedKeys).allSatisfy(k -> assertThat(Files.exists(storageRoot().resolve(k))).isFalse());
        // na trilha da contestação, com o id do pedido
        assertThat(count("select count(*) from shared.audit_event where action = 'creditor_request.retention_erased' "
                + "and entity_type = 'dispute' and entity_id = ? and metadata ->> 'texts' = '1' "
                + "and metadata ->> 'requestId' = ?", d.id(), requestId.toString())).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where metadata::text like ?", "%" + MARKER + "%"))
                .isZero();
        assertThat(asCreditor(creditorA, CreditorRole.LEITURA, creditorUser, () -> portal.messages(d.id())).messages()
                .getFirst().text()).isNull();
        // idempotente: rodar de novo não apaga nem audita mais nada
        assertThat(CreditorRequestTestHooks.runRetention(applicationContext, tenant,
                Instant.now().plus(Duration.ofDays(1_826)))).isZero();
    }

    @Test
    void httpChecksPermissionAndRefusesSixFilesBeforeWriting() throws Exception {
        DisputeView d = requested();
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String path = "/api/creditor/v1/disputes/" + d.id() + "/messages";
        MockMultipartFile message = new MockMultipartFile("message", "", "application/json",
                "{\"text\":\"Olá\"}".getBytes(StandardCharsets.UTF_8));
        var reader = authentication(ActorAuthentication.of(Actor.creditor(tenant, Ids.newId(), Ids.newId(), creditorA,
                CreditorRole.LEITURA.permissions())));
        mvc.perform(multipart(path).file(message).header("Idempotency-Key", key()).with(reader))
                .andExpect(status().isForbidden());
        var responder = authentication(ActorAuthentication.of(Actor.creditor(tenant, Ids.newId(), Ids.newId(), creditorA,
                CreditorRole.JURIDICO.permissions())));
        mvc.perform(multipart(path).file(message).with(responder)).andExpect(status().isBadRequest());
        var six = multipart(path).file(message);
        for (int i = 0; i < 6; i++) {
            six.file(new MockMultipartFile("files", "f" + i + ".pdf", "application/pdf", TestPdfs.blank()));
        }
        mvc.perform(six.header("Idempotency-Key", key()).with(responder)).andExpect(status().isUnprocessableEntity());
        assertThat(count("select count(*) from creditorrequest.request_document")).isZero();
        assertThat(count("select count(*) from creditorrequest.request_message")).isZero();
    }

    // ------------------------------------------------------------------ apoio

    /** Contestação do credor A com pedido ao credor enviado (o credor passa a vê-la), atribuída ao operador X. */
    private DisputeView requested() {
        DisputeView d = openProduct(company());
        if (!operatorX.equals(asSupervisor(() -> disputes.get(d.id())).assigneeId())) {
            asSupervisor(() -> disputes.assign(d.id(), operatorX, "Analista"));
        }
        CreditorRequestDraft draft = asOperator(operatorX, () -> disputes.draftCreditorRequest(d.id()));
        asOperator(operatorX, () -> disputes.requestCreditor(d.id(),
                new CreditorRequestCommand(draft.subject(), draft.body(), null, Set.of(), Set.of(), false)));
        drainJobs();
        return asOperator(operatorX, () -> disputes.get(d.id()));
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

    /** Envio pela API do portal (sem transação externa do teste), com um PDF opcional. */
    private org.springframework.test.web.servlet.ResultActions httpSend(UUID disputeId, String text, byte[] pdf)
            throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var request = multipart("/api/creditor/v1/disputes/" + disputeId + "/messages")
                .file(new MockMultipartFile("message", "", "application/json",
                        ("{\"text\":\"" + text + "\"}").getBytes(StandardCharsets.UTF_8)));
        if (pdf != null) {
            request.file(new MockMultipartFile("files", "anexo.pdf", "application/pdf", pdf));
        }
        return mvc.perform(request.header("Idempotency-Key", key()).with(authentication(ActorAuthentication.of(
                Actor.creditor(tenant, creditorUser, Ids.newId(), creditorA, CreditorRole.JURIDICO.permissions())))));
    }

    private long deniedCount() {
        return count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED'");
    }

    private long pendingCount(UUID operator) {
        return asOperator(operator, () -> pendingWork.mine()).items().stream()
                .filter(i -> i.type().equals("creditorrequest.dispute_messages"))
                .mapToLong(i -> i.count()).sum();
    }

    /** Raiz do armazenamento em disco dos testes ({@code application-test.yml}). */
    private static Path storageRoot() {
        return Path.of("target/test-storage").toAbsolutePath().normalize();
    }

    /** Arquivos da assessoria do teste no armazenamento (cada teste provisiona a sua). */
    private long storedFiles() throws java.io.IOException {
        Path dir = storageRoot().resolve("tenants/" + tenant);
        if (!Files.exists(dir)) {
            return 0;
        }
        try (var files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private void drainRequests() {
        br.com.gestorcobranca.shared.jobs.JobDrain.drain(applicationContext, jdbcTemplate, "creditorrequest.");
    }

    private MessagesView send(UUID creditorId, UUID disputeId, String text, List<MessageUpload> files, String key) {
        return asCreditor(creditorId, CreditorRole.JURIDICO, creditorUser, () -> portal.send(disputeId, text, files, key));
    }

    private DeskConversation reply(UUID requestId, String text) {
        return desk.reply(requestId, text, List.of(), key());
    }

    private static CreditorRequestDeskUseCases.DocumentUpload upload(String name, byte[] content) {
        return new CreditorRequestDeskUseCases.DocumentUpload(name, "application/pdf", content.length,
                new ByteArrayInputStream(content));
    }

    private static MessageUpload pdf(String name, byte[] content) {
        return new MessageUpload(name, new ByteArrayInputStream(content));
    }

    private static String key() {
        return "msg-" + UUID.randomUUID();
    }

    private static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T asCreditor(UUID creditorId, CreditorRole role, UUID person, Supplier<T> action) {
        return tenantExecution.callAs(Actor.creditor(tenant, person, Ids.newId(), creditorId, role.permissions()), action);
    }
}
