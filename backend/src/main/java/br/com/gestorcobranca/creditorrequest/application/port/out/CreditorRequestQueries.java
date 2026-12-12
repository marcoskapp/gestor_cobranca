package br.com.gestorcobranca.creditorrequest.application.port.out;

import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Consultas do módulo por SQL (tetos diários, pendência e fila), sempre no tenant do ator (RLS). */
public interface CreditorRequestQueries {

    /**
     * Trava transacional por credor ({@code pg_advisory_xact_lock}): os tetos diários do credor contados e gravados
     * por uma transação de cada vez (dois envios simultâneos não passam os dois do teto).
     */
    void lockCreditor(UUID creditorId);

    /**
     * Trava compartilhada por devedor, tomada pelo envio do credor: a anonimização do devedor
     * ({@link #lockDebtorForAnonymization}) espera os envios em curso, e o envio que chega depois vê o devedor já
     * anonimizado (decisão 1899).
     */
    void lockDebtorForPost(UUID debtorId);

    /** Trava exclusiva por devedor, tomada pela reação ao {@code DebtorAnonymized} antes de apagar as mensagens. */
    void lockDebtorForAnonymization(UUID debtorId);

    /**
     * Trava transacional por usuário da assessoria (espera curta): os tetos diários dos documentos da resposta contados
     * e gravados por uma transação de cada vez.
     */
    void lockAgencyUser(UUID userId);

    /** O devedor já foi anonimizado (a reação ao {@code DebtorAnonymized} já rodou). */
    boolean isDebtorAnonymized(UUID debtorId);

    /** Registra o devedor anonimizado (idempotente). */
    void markDebtorAnonymized(UUID debtorId, Instant at, UUID sourceEventId);

    /**
     * Uso já gravado hoje (desde {@code dayStart}) na contestação, na conversa e no credor — só o que o credor enviou
     * (documentos da assessoria não gastam os tetos do credor).
     *
     * @param requestId conversa aberta (nula = ainda não existe)
     */
    MessageLimits.Usage usage(UUID creditorId, UUID disputeId, UUID requestId, Instant dayStart);

    /** Documentos enviados pela assessoria hoje na contestação e pelo usuário, e na conversa. */
    MessageLimits.AgencyUsage agencyUsage(UUID disputeId, UUID requestId, UUID userId, Instant dayStart);

    /** Pedido encerrado com algo a apagar, na ordem do cursor da retenção. */
    record ExpiredRequest(UUID id, Instant closedAt) {
    }

    /**
     * Pedidos encerrados antes de {@code closedBefore} que ainda têm texto, arquivo ou nome de arquivo (retenção
     * {@code CREDITOR_REQUESTS}), depois de {@code after} (nulo = do começo) na ordem (closed_at, id), até
     * {@code limit}. O cursor faz um pedido que falha não prender os seguintes.
     */
    List<ExpiredRequest> expiredRequests(Instant closedBefore, ExpiredRequest after, int limit);

    /**
     * Conversas de contestação que aguardam a assessoria (pendência "Mensagens do credor sem resposta").
     *
     * @param creditorScope credores do escopo (nulo = todos; vazio = nenhum)
     * @param disputeIds    só estas contestações (nulo = todas; vazio = nenhuma)
     */
    PendingWorkCount awaitingDisputeMessages(Set<UUID> creditorScope, Set<UUID> disputeIds, LocalDate today);

    /**
     * Fila "Mensagens dos credores" (sem texto).
     *
     * @param creditorScope credores do escopo (nulo = todos; vazio = nenhum)
     * @param disputeIds    só estas contestações (nulo = todas; vazio = nenhuma)
     * @param situation     AWAITING, ANSWERED, CLOSED ou nulo (todas)
     * @param overdueBefore só as que aguardam com o "responde até" antes desta data (nulo = sem filtro)
     */
    QueuePage queue(Set<UUID> creditorScope, Set<UUID> disputeIds, UUID creditorId, String situation,
                    LocalDate overdueBefore, int offset, int limit);

    record QueuePage(List<QueueRow> rows, long total) {
    }

    record QueueRow(UUID requestId, UUID creditorId, UUID disputeId, String protocol, String status,
                    Instant awaitingAgencySince, LocalDate agencyDueOn, Instant lastMessageAt,
                    Instant lastCreditorMessageAt, int messages) {
    }
}
