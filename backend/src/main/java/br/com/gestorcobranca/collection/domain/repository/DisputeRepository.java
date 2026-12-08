package br.com.gestorcobranca.collection.domain.repository;

import br.com.gestorcobranca.shared.paging.ChangeQuery;

import br.com.gestorcobranca.collection.domain.model.Dispute;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface DisputeRepository {

    Dispute save(Dispute dispute);

    Optional<Dispute> findById(UUID id);

    /**
     * Incrementa a versão no commit ({@code OPTIMISTIC_FORCE_INCREMENT}) mesmo sem alterar a contestação já carregada:
     * a declaração do credor e o registro da devolução pela assessoria na mesma contestação não passam os dois (fase C1).
     */
    void forceVersionIncrement(Dispute dispute);

    /**
     * Lê de novo a contestação sob {@code FOR SHARE} até o fim da transação (mensagem do credor, fase C2): o encerramento
     * concorrente espera, e quem trava vê a situação já confirmada.
     */
    void lockForShare(Dispute dispute);

    /** Contestações abertas atribuídas ao usuário (pendência e filtro "Minhas" das mensagens do credor, fase C2). */
    Set<UUID> findOpenIdsByAssignee(UUID assigneeId);

    List<Dispute> findByIdIn(java.util.Collection<UUID> ids);

    List<Dispute> findByCaseIdOrderByOpenedAtDesc(UUID caseId);

    /** Contestações que envolvem o título, da mais recente à mais antiga (índice {@code ix_dispute_title_title}). */
    List<Dispute> findByTitleId(UUID titleId);

    /** Contestações abertas a partir de um pedido externo (ex.: {@code portal_request:<id>}), em todos os casos. */
    List<Dispute> findByOriginReference(String originReference);

    /**
     * Reincidência (decisão 1854): a contestação de produto ou serviço mais recente do credor, de um dos devedores
     * informados (unidades da mesma empresa), julgada improcedente a partir de {@code resolvedSince}.
     */
    Optional<Dispute> findLatestRejectedProductClaim(UUID creditorId, java.util.Collection<UUID> debtorIds,
                                                     java.time.Instant resolvedSince);

    /** Há contestação aberta e bloqueante no caso. */
    boolean existsBlockingByCaseId(UUID caseId);

    /** Abertas, ainda não marcadas como vencidas, com prazo antes de {@code today}. */
    List<Dispute> findOverdueCandidates(LocalDate today, int limit);

    /** Abertas aguardando devolução com prazo anterior a {@code today}, ainda não sinalizadas (decisão 1862). */
    List<Dispute> findReturnOverdueCandidates(LocalDate today, int limit);

    /** Leitura incremental: até {@code limit + 1} contestações do credor alteradas na janela, depois do cursor. */
    List<Dispute> findChanges(UUID creditorId, ChangeQuery query);

    Page<Dispute> search(DisputeSearchCriteria criteria, Pageable pageable);

    /** Contestações abertas por responsável (ausente = nenhuma). */
    java.util.Map<UUID, Long> countOpenByAssignees(java.util.Collection<UUID> assigneeIds);

    /**
     * Responsáveis (ativos ou não) por contestações abertas nos credores informados — origem possível de uma
     * redistribuição.
     *
     * @param creditorIds credores do escopo (nulo = todos; vazio = nenhum)
     */
    Set<UUID> findOpenAssigneeIds(Set<UUID> creditorIds);

    /** Credores das contestações abertas do responsável, nos credores informados (nulo = todos; vazio = nenhum). */
    Set<UUID> findOpenCreditorIdsByAssignee(UUID assigneeId, Set<UUID> creditorIds);

    /** Contestações do devedor com ajuste sugerido pendente. */
    List<Dispute> findPendingAdjustmentsByDebtorId(UUID debtorId);

    /** Contestações do devedor com nota fiscal na alegação de produto (anonimização). */
    List<Dispute> findByDebtorIdAndProductClaimInvoiceNumberIsNotNull(UUID debtorId);

    /** Ajustes pendentes (varredura diária), em ordem de resolução. */
    List<Dispute> findPendingAdjustments(int limit);
}
