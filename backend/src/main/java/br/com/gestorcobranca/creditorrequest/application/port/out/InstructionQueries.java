package br.com.gestorcobranca.creditorrequest.application.port.out;

import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Consultas das instruções do credor (Portal 3) por SQL, sempre no tenant do ator (RLS). A visibilidade da assessoria
 * chega pronta do {@code RequestRouting} como pares {@code TEMA:LOCAL} — a SQL nunca decide quem vê o quê.
 */
public interface InstructionQueries {

    /** Suspensões imediatas gravadas desde {@code dayStart} pela pessoa e pelo credor (contadas sob a trava do credor). */
    ImmediateUsage immediateUsage(UUID creditorId, UUID personId, Instant dayStart);

    boolean protocolExists(String protocol);

    /**
     * Contagem de uma pendência.
     *
     * @param toAcknowledge suspensões imediatas sem "Ciente" (senão: pedidos abertos aguardando a assessoria)
     */
    PendingWorkCount pending(Visible visible, Set<UUID> creditorScope, boolean toAcknowledge, LocalDate today);

    /** Central "Pedidos dos credores" (sem texto). */
    Page search(Visible visible, Set<UUID> creditorScope, Filter filter, LocalDate today, int offset, int limit);

    /** Pedidos do credor no portal (nunca a mensagem da contestação). */
    Page ofCreditor(UUID creditorId, UUID personId, String tab, boolean mine, int offset, int limit);

    /** Quantos pedidos do credor aguardam a resposta dele (a aba "Aguardando você", contador do menu do portal). */
    long awaitingCreditor(UUID creditorId, UUID personId);

    /** Instrução aberta do mesmo credor, tema e local (aviso de duplicado), a mais recente. */
    List<Row> openSimilar(UUID creditorId, String theme, String contextType, UUID contextId, UUID personId);

    /**
     * Pares visíveis: {@code readable} lidos inteiros; {@code assigneeKeys} só nos casos de {@code assigneeCases} (os
     * casos ativos do usuário, lidos no collection).
     */
    record Visible(Set<String> readable, Set<String> assigneeKeys, Set<UUID> assigneeCases) {

        public boolean isEmpty() {
            return readable.isEmpty() && (assigneeKeys.isEmpty() || assigneeCases.isEmpty());
        }
    }

    /**
     * @param theme     tema encaminhado (nulo = todos)
     * @param location  TITLE, CASE, PORTFOLIO ou CREDITOR (nulo = todos)
     * @param situation OPEN, RECEIVED, IN_ANALYSIS, AWAITING_CREDITOR, TO_ACKNOWLEDGE, DONE, DECLINED, CLOSED ou nulo
     * @param assignee  só os assumidos por este usuário (nulo = todos)
     * @param overdue   só os abertos com o prazo vencido
     */
    record Filter(String theme, String location, String situation, UUID creditorId, UUID assignee, boolean overdue) {
    }

    record ImmediateUsage(long person, long creditor) {
    }

    record Page(List<Row> rows, long total) {
    }

    record Row(UUID id, String protocol, UUID creditorId, String theme, String routedTheme, String contextType,
               UUID contextId, String effect, String status, String stage, String closedReason, UUID assigneeUserId,
               UUID openedBy, UUID titleId, UUID caseId, Instant createdAt, LocalDate agencyDueOn,
               Instant awaitingCreditorSince, LocalDate creditorDueOn, Instant acknowledgedAt, Instant closedAt,
               Instant lastMessageAt) {
    }
}
