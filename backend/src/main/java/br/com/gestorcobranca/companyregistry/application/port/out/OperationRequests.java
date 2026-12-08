package br.com.gestorcobranca.companyregistry.application.port.out;

import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Pedidos de operação da plataforma pelo papel da aplicação ({@code app_runtime}: só insert e select em
 * {@code companyregistry.operation_request}). Quem aplica é o executor do job, pelo papel do loader
 * ({@link ReferenceDatabase.Session}); a aplicação nunca muda o estado de um pedido.
 */
public interface OperationRequests {

    /** Há pedido esperando o executor. */
    boolean hasPending();

    /**
     * Grava o pedido pendente.
     *
     * @return falso se já havia outro pendente (um por vez, de qualquer ação)
     */
    boolean insert(OperationRequest request);

    /** Pedidos mais recentes primeiro. */
    List<Record> recent(int limit);

    Optional<Record> find(UUID id);

    /** Pedido como gravado; {@code result} e {@code appliedAt} só depois que o executor o tratou. */
    record Record(UUID id, OperationAction action, UUID snapshotId, UUID requestedBy, Instant requestedAt,
                  Instant expiresAt, Status status, OperationResult result, Instant appliedAt) {
    }

    enum Status {
        PENDING, APPLIED, REFUSED
    }
}
