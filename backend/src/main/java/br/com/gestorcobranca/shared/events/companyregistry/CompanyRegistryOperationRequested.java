package br.com.gestorcobranca.shared.events.companyregistry;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * Uma pessoa da plataforma pediu liberar um mês recusado, voltar ao mês anterior ou tentar de novo na base do CNPJ
 * ({@code companyregistry.md} §7, ADR 0019). {@code tenantId} é o da plataforma. O {@code identity} reage avisando por
 * e-mail os outros administradores com a mesma permissão (SEG-20261207-10), sem que o {@code companyregistry} dependa
 * dele. Só códigos e ids: a justificativa fica na auditoria.
 *
 * @param action         RELEASE, ROLLBACK ou RETRY
 * @param referenceMonth mês da base (AAAA-MM)
 * @param requestedBy    quem pediu (não recebe o aviso)
 */
public record CompanyRegistryOperationRequested(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        UUID requestId,
        String action,
        String referenceMonth,
        UUID requestedBy) implements IntegrationEvent {
}
