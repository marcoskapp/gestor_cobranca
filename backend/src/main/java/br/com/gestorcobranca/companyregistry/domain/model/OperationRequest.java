package br.com.gestorcobranca.companyregistry.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Pedido da plataforma já autorizado (permissão, tenant da plataforma e nova verificação do MFA conferidos na
 * requisição) e ainda não aplicado. O executor do job confere tudo de novo sob as travas antes de mudar a base.
 *
 * @param expectedUpdatedAt versão do mês que a pessoa viu na tela (o pedido não vale se o mês mudou)
 */
public record OperationRequest(UUID id, OperationAction action, UUID snapshotId, Instant expectedUpdatedAt,
                               UUID requestedBy, Instant requestedAt, Instant mfaVerifiedAt, Instant expiresAt) {

    /** Validade do pedido: o executor recusa o mais velho que isso (AQ-03). */
    public static final Duration VALIDITY = Duration.ofHours(24);

    public OperationRequest {
        Objects.requireNonNull(id);
        Objects.requireNonNull(action);
        Objects.requireNonNull(snapshotId);
        Objects.requireNonNull(expectedUpdatedAt);
        Objects.requireNonNull(requestedBy);
        Objects.requireNonNull(requestedAt);
        Objects.requireNonNull(mfaVerifiedAt);
        Objects.requireNonNull(expiresAt);
    }

    public boolean expired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
