package br.com.gestorcobranca.collection.domain.repository;

import br.com.gestorcobranca.shared.paging.ChangeQuery;

import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface CollectionCaseRepository {

    CollectionCase save(CollectionCase c);

    /** Marca de fila restrita dos casos ativos de uma fila (a fila ganhou ou perdeu o critério de situação). */
    int markQueueRestricted(UUID queueId, boolean restricted);

    Optional<CollectionCase> findById(UUID id);

    /** Devedor do caso, sem carregar a entidade (para obter o lock do devedor antes da leitura). */
    Optional<UUID> findDebtorIdById(UUID id);

    List<CollectionCase> findAllByIdIn(Collection<UUID> ids);

    /** Casos ativos (não encerrados) do devedor, em todas as carteiras. */
    List<CollectionCase> findActiveByDebtorId(UUID debtorId);

    /** Todos os casos do devedor, inclusive encerrados, do mais recente ao mais antigo. */
    List<CollectionCase> findByDebtorIdOrderByOpenedAtDesc(UUID debtorId);

    /** Casos (ativos e encerrados) de vários devedores, do mais recente ao mais antigo (busca rápida, em lote). */
    List<CollectionCase> findByDebtorIdInOrderByOpenedAtDesc(Collection<UUID> debtorIds);

    /** Ids de casos ativos em ordem de id, a partir de {@code afterId} (exclusivo; nulo = início). */
    List<UUID> findActiveIdsAfter(UUID afterId, int limit);

    List<UUID> findActiveIdsByPortfolioAfter(UUID portfolioId, UUID afterId, int limit);

    List<UUID> findActiveIdsByCreditorAfter(UUID creditorId, UUID afterId, int limit);

    /** Casos ativos atribuídos ao operador (redistribuição). */
    List<CollectionCase> findActiveByAssignee(UUID userId, int limit);

    /**
     * Ids dos casos ativos atribuídos ao operador nos credores informados (pedidos do credor que vão ao responsável do
     * caso, Portal 3).
     *
     * @param creditorIds credores do escopo (nulo = todos; vazio = nenhum)
     */
    java.util.Set<UUID> findActiveIdsByAssignee(UUID userId, java.util.Set<UUID> creditorIds);

    /**
     * Operadores (ativos ou não) com casos ativos atribuídos nos credores informados — origem possível de uma
     * redistribuição.
     *
     * @param creditorIds credores do escopo (nulo = todos; vazio = nenhum)
     */
    java.util.Set<UUID> findActiveAssigneeIds(java.util.Set<UUID> creditorIds);

    /** Caso ativo do devedor na carteira (no máximo um, garantido por índice único). */
    Optional<CollectionCase> findActiveByDebtorAndPortfolio(UUID debtorId, UUID portfolioId);

    /** O mesmo caso ativo, por projeção (sem entidade gerenciada): leitura de contexto antes da trava do devedor. */
    Optional<CaseRequestRow> findActiveRowByDebtorAndPortfolio(UUID debtorId, UUID portfolioId);

    /** Casos ativos do devedor no credor, em todas as carteiras do credor. */
    List<CollectionCase> findActiveByDebtorAndCreditor(UUID debtorId, UUID creditorId);

    /** Casos ativos atribuídos a operadores na fila, por operador (carga para distribuição e capacidade). */
    Map<UUID, Long> countActiveAssignedByUser(UUID queueId);

    /** Casos ativos na fila sem operador (inclui inelegíveis e com retorno futuro). */
    long countWaiting(UUID queueId);

    /** Casos disponíveis para "próximo caso" no instante (mesmos critérios do {@code CaseSelector}). */
    long countAvailable(UUID queueId, Instant now);

    /** Casos ativos atribuídos ao operador, em todas as filas. */
    long countActiveByAssignee(UUID userId);

    /** Casos ativos atribuídos ao operador na fila. */
    long countActiveAssigned(UUID queueId, UUID userId);

    /** Ids de casos ativos do devedor (recalculo de elegibilidade), opcionalmente de um credor. */
    List<UUID> findActiveIdsByDebtor(UUID debtorId, UUID creditorId);

    Page<CollectionCase> search(CaseSearchCriteria criteria, Pageable pageable);

    /** Leitura incremental: até {@code limit + 1} casos do credor alterados na janela, depois do cursor. */
    List<CollectionCase> findChanges(UUID creditorId, UUID portfolioId, ChangeQuery query);
}
