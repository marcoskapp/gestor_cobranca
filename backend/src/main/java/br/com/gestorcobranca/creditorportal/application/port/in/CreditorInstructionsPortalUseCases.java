package br.com.gestorcobranca.creditorportal.application.port.in;

import br.com.gestorcobranca.shared.paging.PageResponse;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * "Meus pedidos" e as instruções à assessoria no portal do credor (Portal 3, ADR 0018). A suspensão imediata do título
 * ou do caso é orquestrada aqui numa transação só: pedido reservado e tetos ({@code creditorrequest :: creditor}),
 * conferência sem efeito no dono, nova verificação do MFA ({@code identity :: creditor}), o comando no dono
 * ({@code debt :: creditor} ou {@code collection :: creditor}) e o registro do pedido — o pedido nasce Concluído se e
 * só se o efeito foi gravado. Records próprios: lista de campos permitidos.
 */
public interface CreditorInstructionsPortalUseCases {

    /** Suspende a cobrança do título na hora ({@code CREDITOR_TITLE_SUSPEND} + MFA). Teto diário → 429. */
    RequestDetail suspendTitle(UUID titleId, SuspendCommand command, String idempotencyKey);

    /** Suspende a cobrança do devedor na carteira do título (o caso ativo), na hora ({@code CREDITOR_TITLE_SUSPEND} + MFA). */
    RequestDetail suspendCase(UUID titleId, SuspendCommand command, String idempotencyKey);

    PageResponse<RequestItem> list(String tab, boolean mine, Integer page, Integer size);

    RequestDetail detail(UUID requestId);

    RequestDetail open(OpenCommand command, List<Upload> documents, String idempotencyKey);

    RequestDetail reply(UUID requestId, String text, List<Upload> documents, String idempotencyKey);

    DocumentContent download(UUID requestId, UUID documentId);

    Optional<RequestItem> similarOpen(String theme, String location, UUID titleId, UUID portfolioId);

    /**
     * @param reasonCode motivo codificado (DIRECT_NEGOTIATION, PAYMENT_UNDER_REVIEW, DEBT_UNDER_REVIEW,
     *                   DEBTOR_SITUATION, COMMERCIAL_DECISION, OTHER)
     * @param note       texto opcional (só na conversa do pedido)
     * @param code       código de 6 dígitos do autenticador
     */
    record SuspendCommand(String reasonCode, String note, String code) {
    }

    record OpenCommand(String theme, String location, UUID titleId, UUID portfolioId, String text) {
    }

    /**
     * @param situation   RECEIVED, IN_ANALYSIS, DONE, DECLINED ou CLOSED
     * @param reference   número do título (nulo fora de título ou quando indisponível)
     * @param awaitingYou a assessoria perguntou e aguarda a pessoa do credor
     */
    record RequestItem(UUID id, String protocol, String theme, String location, String effect, String situation,
                       UUID titleId, String reference, boolean unavailable, UUID portfolioId, Instant openedAt,
                       boolean awaitingYou, LocalDate youRespondBy, LocalDate agencyRespondsBy, Instant lastMessageAt,
                       boolean sentByYou) {
    }

    /** @param resumed a assessoria retomou a cobrança suspensa por este pedido */
    record RequestDetail(RequestItem item, String reasonCode, boolean canReply, boolean resumed,
                         List<RequestMessage> messages) {
    }

    /**
     * @param author     YOU, TEAM, AGENCY (sem nome) ou SYSTEM
     * @param systemCode registro do sistema (a tela traduz)
     */
    record RequestMessage(UUID id, int sequenceNumber, String kind, String author, Instant sentAt, String text,
                          String systemCode, List<RequestDocument> documents) {
    }

    /** @param status IN_VERIFICATION, AVAILABLE, REJECTED ou UNAVAILABLE */
    record RequestDocument(UUID id, String fileName, long size, String status, boolean notScanned, String sha256) {
    }

    record Upload(String fileName, InputStream content) {
    }

    record DocumentContent(String fileName, String contentType, long size, String sha256, InputStream content) {
    }
}
