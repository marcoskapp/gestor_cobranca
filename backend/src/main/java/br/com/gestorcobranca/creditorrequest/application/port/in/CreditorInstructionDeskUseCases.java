package br.com.gestorcobranca.creditorrequest.application.port.in;

import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DeskDocument;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DocumentContent;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Instruções do credor na assessoria (Portal 3, ADR 0018): a central "Pedidos dos credores", a ficha do pedido e as
 * ações. Quem vê e quem age vem do {@code RequestRouting} (tema encaminhado × local): permissão do tema, o responsável
 * do caso ou a triagem ({@code CREDITOR_REQUEST_MANAGE}, que só lê os temas que não são dela e nunca vê os de
 * conformidade). Pedido fora do que o usuário vê ou fora do escopo de credores → 404; sem permissão de agir → 403.
 */
public interface CreditorInstructionDeskUseCases {

    /** Central (sem o texto das mensagens). */
    PageResponse<InstructionRow> search(InstructionQuery query, PageQuery page);

    /** Ficha com as mensagens; registra {@code SENSITIVE_DATA_VIEWED} (o texto do credor pode ter dado pessoal). */
    InstructionView detail(UUID requestId);

    /** "Assumir": o pedido passa a "Em análise" com a pessoa como responsável. */
    InstructionView take(UUID requestId);

    /** "Ciente": suspensão imediata (só grava) ou registro (Informação, Situação do devedor: encerra). */
    InstructionView acknowledge(UUID requestId);

    /**
     * Concluído, com a referência da mudança (até 80 caracteres) ou a resposta ao credor (texto; obrigatório sem
     * referência).
     */
    InstructionView complete(UUID requestId, String effectReference, String answer);

    /**
     * Recusado, com o motivo que o credor lê (texto obrigatório). Registro (Informação, Situação do devedor) não se
     * recusa: fecha com "Ciente" (409).
     */
    InstructionView decline(UUID requestId, String reason);

    /**
     * Reclassificação entre Retomar cobrança, Informação e Outro (nunca imediata, conformidade ou contestação). A
     * reclassificação fica gravada mesmo quando tira o pedido da visão de quem reclassificou: nesse caso, vazio (a ficha
     * não é mais dele).
     */
    Optional<InstructionView> reclassify(UUID requestId, String theme);

    /**
     * O usuário da sessão abre a ficha deste pedido? Só para mostrar ou esconder o link ("Ver o pedido") onde o pedido é
     * citado (caso, título); inexistente, fora do escopo ou sem acesso ao tema → false, sem registro de acesso.
     */
    boolean openable(UUID requestId);

    /** Mensagem ao credor; com {@code question}, o pedido passa a aguardar o credor (prazo em 5 dias úteis). */
    InstructionView reply(UUID requestId, String text, boolean question);

    /** Documento disponível do pedido; registra {@code FILE_DOWNLOADED} ({@code origin=internal}). */
    DocumentContent openDocument(UUID requestId, UUID documentId);

    /**
     * @param theme     tema encaminhado (nulo = todos)
     * @param location  TITLE, CASE, PORTFOLIO ou CREDITOR
     * @param situation OPEN, RECEIVED, IN_ANALYSIS, AWAITING_CREDITOR, TO_ACKNOWLEDGE, DONE, DECLINED ou CLOSED
     * @param mine      só os assumidos por mim ou dos casos sob minha responsabilidade
     * @param overdue   só os abertos com o prazo da assessoria vencido
     */
    record InstructionQuery(String theme, String location, String situation, UUID creditorId, boolean mine,
                            boolean overdue) {
    }

    /**
     * @param situation    RECEIVED, IN_ANALYSIS, DONE, DECLINED ou CLOSED
     * @param toAcknowledge suspensão imediata sem "Ciente"
     * @param readOnly     o usuário só lê (triagem e acompanhamento)
     */
    record InstructionRow(UUID id, String protocol, UUID creditorId, String theme, String routedTheme,
                          String location, String effect, String situation, boolean toAcknowledge,
                          boolean awaitingCreditor, UUID titleId, String titleReference, UUID caseId,
                          UUID portfolioId, UUID assigneeUserId, Instant openedAt, LocalDate agencyDueOn,
                          boolean overdue, Instant lastMessageAt, boolean readOnly) {
    }

    /**
     * @param actions        ações que o usuário pode fazer agora (TAKE, ACKNOWLEDGE, COMPLETE, DECLINE, RECLASSIFY,
     *                       REPLY, RESUME_TITLE, RESUME_CASE)
     * @param reasonCode     motivo codificado da suspensão imediata
     * @param creditorHoldActive a suspensão imediata ainda vale (título ou caso)
     */
    record InstructionView(InstructionRow row, String reasonCode, String effectReference, Instant acknowledgedAt,
                           UUID acknowledgedBy, String acknowledgedByName, String assigneeName,
                           boolean creditorHoldActive, List<String> actions, List<InstructionMessage> messages) {
    }

    /**
     * @param authorType CREDITOR (pessoa do credor, sem id), USER (assessoria) ou SYSTEM
     * @param systemCode código do registro do sistema (a tela traduz)
     */
    record InstructionMessage(UUID id, int sequenceNumber, String kind, String authorType, UUID authorId,
                              String authorName, Instant sentAt, String text, String systemCode, boolean anonymized,
                              List<DeskDocument> documents) {
    }
}
