package br.com.gestorcobranca.shared.events.debt;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * O resumo guardado da qualificação do devedor PJ mudou (F2.3c-2; docs/tecnico/desenho/debt.md §17.3, ADR 0021).
 * Publicado pelo debt na transação do recálculo; consumido pelo collection (critério de fila "situação da empresa").
 * <p>
 * Só o id do devedor (SEG-20261207-31): nem o resumo, nem a situação, nem o gatilho. O consumidor relê o resumo pela
 * porta {@code CompanyQualificationSegmentationQueries} do debt, sob a trava do devedor.
 */
public record DebtorQualificationChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        UUID debtorId) implements IntegrationEvent {
}
