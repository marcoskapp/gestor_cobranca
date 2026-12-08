package br.com.gestorcobranca.debt.application.port.in.requests;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Contexto do título para os pedidos do credor (Portal 3, ADR 0018), com as regras de acesso do debt — sem duplicá-las
 * no {@code creditorrequest}. Título de outro credor → 404 com {@code SCOPE_DENIED}; inexistente → o mesmo 404. Exige
 * transação do chamador. Nunca o número do título no contexto: a referência sai só por {@link #referencesOf}, lida na
 * hora.
 */
public interface TitleRequestContexts {

    /** Títulos por chamada de {@link #referencesOf} (uma página da lista). */
    int MAX_REFERENCES = 50;

    /** Ator {@code CREDITOR} com {@code CREDITOR_PORTAL_OVERVIEW}; só título do credor dele. */
    TitleContext forCreditor(UUID titleId);

    /** Usuário da assessoria com o credor do título no escopo (404 fora dele). */
    TitleContext forAgencyRead(UUID titleId);

    /** Ator de sistema (reações do {@code creditorrequest}): o título do tenant, sem escopo de credor. */
    TitleContext forSystem(UUID titleId);

    /**
     * Referência de exibição de cada título visível ao ator (credor: só os dele; assessoria: os do escopo), mascarada
     * quando o titular teve os dados eliminados ({@code unavailable}). Fora do escopo ou inexistente: fora do mapa. No
     * máximo {@value #MAX_REFERENCES}.
     */
    Map<UUID, TitleReference> referencesOf(Set<UUID> titleIds);

    /**
     * @param open                 título em aberto ou suspenso (aceita instrução)
     * @param status               OPEN, SETTLED, CANCELLED, SUSPENDED ou RETURNED
     * @param debtorAnonymized     titular com os dados eliminados (o pedido novo é recusado)
     * @param suspendedByCreditor  suspenso a pedido do credor no portal ({@code CREDITOR_PORTAL})
     * @param creditorSuspensionRequestId pedido de origem da suspensão pedida no portal em vigor (nulo fora dela)
     * @param creditorReleasedAt   última retomada pela assessoria de suspensão pedida no portal (nula sem retomada)
     * @param creditorReleaseReason motivo codificado dessa retomada
     * @param creditorReleasedRequestId pedido de origem da suspensão retomada
     */
    record TitleContext(UUID titleId, UUID creditorId, UUID debtorId, UUID portfolioId, boolean open, String status,
                        boolean debtorAnonymized, boolean suspendedByCreditor, UUID creditorSuspensionRequestId,
                        Instant creditorReleasedAt, String creditorReleaseReason, UUID creditorReleasedRequestId) {
    }

    /** @param displayReference número do título no credor (com {@code /parcela}); nulo quando {@code unavailable} */
    record TitleReference(UUID titleId, String displayReference, boolean unavailable) {
    }
}
