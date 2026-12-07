package br.com.gestorcobranca.shared.events.collection;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * A assessoria mandou um pedido formal ao credor numa contestação ("Solicitar ao credor", fase C2). Só ids e o número
 * do pedido — nunca o assunto, o texto, os destinatários ou o devedor. O {@code creditorrequest} registra o pedido na
 * conversa do credor e encerra o "aguardando a assessoria" (o pedido formal é uma resposta).
 *
 * @param requestId      pedido ao credor no collection ({@code collection.dispute_creditor_request})
 * @param sequenceNumber número do pedido na contestação (1, 2, ...)
 */
public record DisputeCreditorRequested(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        UUID disputeId,
        UUID creditorId,
        UUID requestId,
        int sequenceNumber) implements IntegrationEvent {
}
