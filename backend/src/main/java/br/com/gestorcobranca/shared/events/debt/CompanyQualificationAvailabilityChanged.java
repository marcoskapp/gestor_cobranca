package br.com.gestorcobranca.shared.events.debt;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * O resumo guardado da qualificação passou a valer, ou deixou de valer, como critério na assessoria (F2.3c-2;
 * decisões 2052 e 2057): deixa de valer quando a base legal é registrada de novo ou retirada; passa a valer quando a
 * conferência diária termina com a base registrada. O consumidor (collection) refaz o critério de todos os casos.
 *
 * @param available o resumo pode ser lido pelos critérios
 */
public record CompanyQualificationAvailabilityChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        boolean available) implements IntegrationEvent {
}
