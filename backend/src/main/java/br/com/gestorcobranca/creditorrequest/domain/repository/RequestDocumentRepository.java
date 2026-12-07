package br.com.gestorcobranca.creditorrequest.domain.repository;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequestDocumentRepository {

    RequestDocument save(RequestDocument document);

    Optional<RequestDocument> findById(UUID id);

    /** Com {@code PESSIMISTIC_WRITE} (juntada: duas aceitações ao mesmo tempo viram uma só). */
    Optional<RequestDocument> findByIdForUpdate(UUID id);

    List<RequestDocument> findByRequestIdInOrderByCreatedAtAsc(Collection<UUID> requestIds);

    List<RequestDocument> findByRequestIdOrderByCreatedAtAsc(UUID requestId);
}
