package br.com.gestorcobranca.collection.application.port.in.requests;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Contexto do caso para as instruções do credor (Portal 3, ADR 0018), com as regras de acesso do collection — sem
 * duplicá-las no {@code creditorrequest}. O credor só conhece o título: o caso é o ativo do devedor na carteira do
 * título, e o id do caso nunca volta ao portal. Exige transação do chamador.
 */
public interface CaseRequestContexts {

    /**
     * Ator {@code CREDITOR} com {@code CREDITOR_PORTAL_OVERVIEW}; só título do credor dele (senão 404). Vazio quando o
     * título não tem caso ativo.
     */
    Optional<CaseContext> forCreditorByTitle(UUID titleId);

    /** Usuário da assessoria com o caso no escopo de credores (senão 404). */
    CaseContext forAgencyRead(UUID caseId);

    /** Só o ator de sistema (reações a eventos): sem escopo de pessoa. */
    CaseContext forSystem(UUID caseId);

    /**
     * Casos ativos atribuídos ao usuário da sessão, no escopo de credores dele — quem vê e age como "responsável do
     * caso" nos pedidos que vão a ele (fila, pendência, ficha e filtro "Minhas"; decisão 1960). Outro ator → vazio.
     */
    Set<UUID> activeAssignedToCurrentUser();

    /**
     * @param active                caso não encerrado
     * @param creditorHold          marca de suspensão pelo credor em vigor
     * @param creditorHoldRequestId pedido de origem da marca em vigor
     * @param releasedAt            última retomada da marca pela assessoria (nula se nunca)
     * @param releaseReason         motivo codificado da última retomada ({@code CreditorSuspension.ReleaseReason})
     * @param releasedRequestId     pedido de origem da última marca retomada
     */
    record CaseContext(UUID caseId, UUID creditorId, UUID debtorId, UUID portfolioId, boolean active,
                       boolean creditorHold, UUID creditorHoldRequestId, Instant releasedAt, String releaseReason,
                       UUID releasedRequestId) {
    }
}
