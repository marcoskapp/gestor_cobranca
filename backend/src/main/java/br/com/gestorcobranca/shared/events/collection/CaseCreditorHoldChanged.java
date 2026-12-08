package br.com.gestorcobranca.shared.events.collection;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * Marca de suspensão pedida pela pessoa do credor no portal posta ou retirada no caso (Portal 3, ADR 0018 item 6
 * emendado; decisão 1957). Publicada sempre que a marca muda — inclusive quando o status e o "elegível" do caso não
 * mudam (caso já inelegível por outro motivo), situação em que o {@link CaseStatusChanged} não sai (decisão 35: ele só
 * anuncia mudança de status ou de elegibilidade). Sem dado pessoal: só ids e o sentido.
 *
 * @param held      true = marca posta; false = retirada pela assessoria
 * @param requestId pedido de origem da marca no {@code creditorrequest} (o posto ou o retomado)
 */
public record CaseCreditorHoldChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        UUID caseId,
        UUID debtorId,
        UUID creditorId,
        UUID portfolioId,
        boolean held,
        UUID requestId) implements IntegrationEvent {
}
