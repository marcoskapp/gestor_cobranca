package br.com.gestorcobranca.creditorrequest.application.port.in;

import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Mensagens do credor na assessoria (fase C2, H-C3): a conversa na ficha da contestação, a resposta (só texto), a
 * juntada de um documento como evidência (D5) e a fila "Mensagens dos credores". Ler exige {@code DISPUTE_WORK} ou
 * {@code DISPUTE_MANAGE} e a contestação no escopo; responder e juntar seguem a regra de quem trabalha a contestação
 * (o responsável, ou quem gerencia; sem responsável, quem age assume).
 */
public interface CreditorRequestDeskUseCases {

    /** Conversa da contestação (vazia se o credor ainda não escreveu); registra {@code SENSITIVE_DATA_VIEWED}. */
    DeskConversation conversationOfDispute(UUID disputeId);

    /** Resposta da assessoria (só texto, até 4.000 caracteres): a conversa sai da pendência. */
    DeskConversation reply(UUID requestId, String text);

    /**
     * Juntada do documento disponível como evidência da contestação, com a conferência refeita no collection
     * (SEG-20261205-74). Repetição devolve a mesma evidência; documento em verificação ou recusado → 409.
     */
    DeskConversation attachAsEvidence(UUID requestId, UUID documentId);

    /** Fila "Mensagens dos credores": sem o texto das mensagens. */
    PageResponse<QueueItem> search(RequestQuery query, PageQuery page);

    /** Documento disponível da conversa; registra {@code FILE_DOWNLOADED} ({@code origin=internal}). */
    DocumentContent openDocument(UUID requestId, UUID documentId);

    /**
     * @param requestId conversa aberta (ou a última), nula se não houver
     * @param open      a conversa aceita resposta (contestação aberta)
     */
    record DeskConversation(UUID requestId, UUID disputeId, boolean open, boolean awaitingAgency,
                            Instant awaitingAgencySince, LocalDate agencyDueOn, boolean overdue,
                            List<DeskMessage> messages) {
    }

    /**
     * @param kind       TEXT ou FORMAL_REQUEST_SENT
     * @param authorType CREDITOR (pessoa do credor), USER (assessoria) ou SYSTEM
     * @param authorName nome do usuário da assessoria (nulo para o credor e o sistema)
     * @param text       nulo no pedido formal e depois da anonimização ({@code anonymized})
     */
    record DeskMessage(UUID id, int sequenceNumber, String kind, String authorType, UUID authorId, String authorName,
                       Instant sentAt, String text, boolean anonymized, List<DeskDocument> documents) {
    }

    /**
     * @param status     PENDING_SCAN, AVAILABLE, REJECTED, FAILED ou REMOVED
     * @param verdict    CLEAN, NOT_SCANNED, INFECTED ou nulo
     * @param evidenceId evidência criada pela juntada (nula = não juntado)
     */
    record DeskDocument(UUID id, String fileName, String contentType, long size, String sha256, String status,
                        String verdict, UUID evidenceId, Instant attachedAt) {
    }

    /**
     * @param situation AWAITING (sem resposta), ANSWERED, CLOSED ou nulo (todas)
     * @param mine      só as contestações abertas atribuídas a mim
     * @param overdue   só as que aguardam com o "responde até" vencido
     */
    record RequestQuery(String situation, UUID creditorId, boolean mine, boolean overdue) {
    }

    /**
     * @param situation AWAITING, ANSWERED ou CLOSED
     * @param protocol  protocolo da contestação
     */
    record QueueItem(UUID requestId, UUID disputeId, String protocol, UUID creditorId, String situation,
                     Instant awaitingAgencySince, LocalDate agencyDueOn, boolean overdue, Instant lastMessageAt,
                     Instant lastCreditorMessageAt) {
    }

    record DocumentContent(String fileName, String contentType, long size, String sha256, boolean notScanned,
                           InputStream content) {
    }
}
