package br.com.gestorcobranca.shared.events.payment;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * Pagamento conciliado com o extrato bancário (manual ou automático), publicado pelo payment na mesma transação da
 * conciliação. Consumido pelo settlement: com a carteira exigindo conciliação (decisão 106), o movimento passa a sair
 * no arquivo de baixas do credor na data da conciliação (AQ-01, transparência da prestação de contas, 02/12/2026).
 * Só ids e instantes (nada pessoal).
 *
 * @param paymentId    pagamento conciliado (o id do pagamento no payment, não o da alocação)
 * @param reconciledAt instante da conciliação
 */
public record PaymentReconciled(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        UUID paymentId,
        UUID creditorId,
        Instant reconciledAt) implements IntegrationEvent {
}
