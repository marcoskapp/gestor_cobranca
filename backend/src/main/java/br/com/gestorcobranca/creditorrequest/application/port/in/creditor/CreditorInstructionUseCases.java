package br.com.gestorcobranca.creditorrequest.application.port.in.creditor;

import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentContent;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentUpload;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Instruções da pessoa do credor à assessoria (Portal 3, ADR 0018): "Suspender cobrança" (na hora no título ou no caso;
 * pedido de mudança de regra na carteira ou no credor), "Retomar cobrança", "Informação", "Situação do devedor" (só ao
 * Compliance) e "Outro". Só o ator {@code CREDITOR}; o credor é sempre o do ator. Recurso de outro credor → 404 com
 * {@code SCOPE_DENIED}; inexistente → o mesmo 404. O texto do credor nunca vai para log, evento, métrica nem para o
 * motivo da suspensão no dono.
 */
public interface CreditorInstructionUseCases {

    /** Abas de "Meus pedidos". */
    List<String> TABS = List.of("AWAITING_YOU", "IN_PROGRESS", "DONE");

    /**
     * Abre uma instrução ({@code CREDITOR_REQUEST_SEND}) com texto e até 5 documentos (pela quarentena da C2).
     * {@code idempotencyKey} obrigatória: a repetição devolve o pedido já aberto. A suspensão do título ou do caso não
     * entra aqui (vale na hora, com MFA: {@link #prepareImmediate}). Teto diário → 429.
     */
    InstructionDetail open(OpenCommand command, List<DocumentUpload> documents, String idempotencyKey);

    /** "Meus pedidos" ({@code CREDITOR_PORTAL_OVERVIEW}) por aba; {@code mine} = só os que a pessoa enviou. */
    PageResponse<InstructionItem> list(String tab, boolean mine, PageQuery page);

    InstructionDetail detail(UUID requestId);

    /** Mensagem do credor num pedido aberto ({@code CREDITOR_REQUEST_SEND}); responde à pergunta da assessoria. */
    InstructionDetail reply(UUID requestId, String text, List<DocumentUpload> documents, String idempotencyKey);

    /** Documento disponível de uma mensagem do pedido; registra {@code FILE_DOWNLOADED}. */
    DocumentContent download(UUID requestId, UUID documentId);

    /** Pedido aberto do mesmo tema e local (aviso de duplicado na tela), se houver. */
    Optional<InstructionItem> similarOpen(String theme, String location, UUID titleId, UUID portfolioId);

    /**
     * Quantos pedidos aguardam a resposta da pessoa (a aba "Aguardando você"; contador do item "Meus pedidos" do menu,
     * decisão 1962). {@code CREDITOR_PORTAL_OVERVIEW}.
     */
    long awaitingYouCount();

    /**
     * Passo 1 da suspensão imediata, na transação do {@code creditorportal} (obrigatória): ator e
     * {@code CREDITOR_TITLE_SUSPEND}; motivo sensível com observação → 422 {@code creditor_request.sensitive_note}
     * (antes do MFA; SEG-20261207-66); repetição com a mesma chave → {@link Replay} (sem MFA nem efeito); travas do
     * credor e do devedor com espera curta (429 {@code creditor_request.busy}); devedor anonimizado → 409; tetos diários
     * contados no banco → {@link LimitReached} como valor (o chamador confirma a transação com o evento da recusa e
     * responde 429).
     */
    ImmediateStart prepareImmediate(ImmediateCommand command, String idempotencyKey);

    /**
     * Passo 5, depois do efeito gravado pelo dono na mesma transação (obrigatória): confere no dono, pelas portas de
     * leitura, que o efeito deste pedido existe (título suspenso pelo portal com este pedido de origem; caso ativo com
     * a marca deste pedido) — sem ele, falha e a transação é desfeita (decisão 1958); o pedido nasce fechado como
     * aplicado, com a mensagem do sistema (e o texto do credor, se houver), pendente de "Ciente".
     *
     * @param ticket o devolvido pelo {@link #prepareImmediate} nesta transação (outro → erro)
     * @param caseId caso marcado (suspensão do caso), conferido com o do ticket e com o dono
     */
    InstructionDetail recordImmediate(Ticket ticket, UUID caseId);

    /**
     * @param theme    SUSPEND (só carteira ou credor), RESUME, INFORMATION, DEBTOR_SITUATION (só título ou caso) ou OTHER
     * @param location TITLE, CASE, PORTFOLIO ou CREDITOR
     * @param titleId  título (TITLE e CASE: o credor indica o título; o caso é o ativo dele)
     */
    record OpenCommand(String theme, String location, UUID titleId, UUID portfolioId, String text) {
    }

    /**
     * @param target     TITLE ou CASE
     * @param reasonCode motivo codificado ({@code CreditorSuspension.Reason})
     * @param note       texto opcional do credor (só na conversa)
     */
    record ImmediateCommand(String target, UUID titleId, String reasonCode, String note) {
    }

    sealed interface ImmediateStart permits Replay, LimitReached, Ticket {
    }

    record Replay(InstructionDetail detail) implements ImmediateStart {
    }

    /** @param limit title_suspensions ou case_suspensions */
    record LimitReached(String limit, long retryAfterSeconds) implements ImmediateStart {
    }

    /**
     * Pedido reservado no passo 1, opaco para o chamador: ele só lê o id (o pedido de origem que o comando do dono
     * grava) e o devolve ao {@link #recordImmediate} na mesma transação. O que foi conferido (alvo, título, caso,
     * motivo, observação, chave) fica na implementação do {@code creditorrequest}, que recusa outra.
     */
    non-sealed interface Ticket extends ImmediateStart {

        UUID requestId();
    }

    /**
     * @param situation  RECEIVED, IN_ANALYSIS, DONE, DECLINED ou CLOSED (para o credor)
     * @param reference  número do título (nulo fora de título/caso ou quando indisponível)
     * @param unavailable dados do título indisponíveis (devedor anonimizado ou número mascarado)
     * @param portfolioId carteira (só na localização carteira)
     * @param sentByYou  a própria pessoa enviou
     */
    record InstructionItem(UUID id, String protocol, String theme, String location, String effect, String situation,
                           UUID titleId, String reference, boolean unavailable, UUID portfolioId, Instant openedAt,
                           boolean awaitingYou, LocalDate youRespondBy, LocalDate agencyRespondsBy,
                           Instant lastMessageAt, boolean sentByYou) {
    }

    /**
     * @param canReply        pedido aberto e a pessoa pode escrever
     * @param reasonCode      motivo codificado da suspensão imediata
     * @param resumed         a assessoria retomou a cobrança suspensa por este pedido
     */
    record InstructionDetail(InstructionItem item, String reasonCode, boolean canReply, boolean resumed,
                             List<InstructionMessage> messages) {
    }

    /**
     * @param kind       TEXT, ACTION_APPLIED, RECLASSIFIED ou SITUATION_CHANGED
     * @param author     YOU, TEAM (outra pessoa do credor), AGENCY (sem nome) ou SYSTEM
     * @param text       texto (nulo nos registros do sistema e depois da anonimização)
     * @param systemCode código do registro do sistema, traduzido pela tela (ex.: {@code RESUMED:SITUATION_RESOLVED})
     */
    record InstructionMessage(UUID id, int sequenceNumber, String kind, String author, Instant sentAt, String text,
                              String systemCode, List<CreditorRequestUseCases.ConversationDocument> documents) {
    }
}
