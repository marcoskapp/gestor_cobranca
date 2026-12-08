package br.com.gestorcobranca.creditorrequest.domain.repository;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequestMessageRepository {

    RequestMessage save(RequestMessage message);

    Optional<RequestMessage> findById(UUID id);

    List<RequestMessage> findByRequestIdInOrderByCreatedAtAscSequenceNumberAsc(Collection<UUID> requestIds);

    List<RequestMessage> findByRequestIdOrderBySequenceNumberAsc(UUID requestId);

    /** Já há registro do sistema com o código (reações idempotentes). */
    boolean existsByRequestIdAndSystemCodeStartingWith(UUID requestId, String codePrefix);
}
