package br.com.gestorcobranca.creditorrequest.domain.repository;

import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditorRequestRepository {

    CreditorRequest save(CreditorRequest request);

    CreditorRequest saveAndFlush(CreditorRequest request);

    Optional<CreditorRequest> findById(UUID id);

    /** Com {@code PESSIMISTIC_WRITE} (o número da mensagem e o "aguardando" mudam em ordem). */
    Optional<CreditorRequest> findByIdForUpdate(UUID id);

    /** Conversas do contexto (a aberta e as já fechadas), da mais antiga para a mais recente. */
    List<CreditorRequest> findByContextTypeAndContextIdOrderByCreatedAtAsc(ContextType contextType, UUID contextId);

    /** A conversa aberta do contexto, com {@code PESSIMISTIC_WRITE}. */
    Optional<CreditorRequest> findOpenForUpdate(ContextType contextType, UUID contextId);

    List<CreditorRequest> findByDebtorId(UUID debtorId);

    /** Conversas do devedor com {@code PESSIMISTIC_WRITE}, na ordem do id (anonimização). */
    List<CreditorRequest> findByDebtorIdForUpdate(UUID debtorId);

    /**
     * Só o contexto da conversa (sem carregar a entidade): a regra de acesso do contexto vem antes da trava da conversa,
     * na mesma ordem do envio do credor.
     */
    Optional<UUID> findContextIdById(UUID id);

    List<CreditorRequest> findByIdIn(Collection<UUID> ids);

}
