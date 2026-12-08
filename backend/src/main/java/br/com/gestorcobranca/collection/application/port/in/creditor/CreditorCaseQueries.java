package br.com.gestorcobranca.collection.application.port.in.creditor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Caso e contestações de um título no portal do credor (Portal 2, ADR 0017), só para o ator {@code CREDITOR} com
 * {@code CREDITOR_PORTAL_OVERVIEW}, cada método na própria transação somente leitura com o tempo limite das fontes do
 * portal. Nunca os motivos internos, o responsável, o canal, o conteúdo dos contatos nem o relato do devedor.
 */
public interface CreditorCaseQueries {

    /** Títulos por chamada (uma página da busca). */
    int MAX_TITLES = 50;

    /**
     * Retenção e último contato do caso de cada título do credor (títulos de outro credor ou sem caso ficam de fora do
     * mapa ou com {@code NONE}). No máximo {@value #MAX_TITLES} títulos.
     */
    Map<UUID, CaseStanding> standingOf(Set<UUID> titleIds);

    /**
     * Contestações do título no credor (D14): existência, situação e data sempre; {@code disputeId} só quando a
     * assessoria pediu a posição do credor (decisão 1423) — a ficha da contestação só existe para o credor nesse caso.
     * Título de outro credor → lista vazia.
     */
    List<CreditorTitleDispute> disputesOf(UUID titleId);

    /**
     * @param hold          NONE, DISPUTED, LEGAL, CONFORMITY, CREDITOR_REQUEST (reservado ao Portal 3), AGENCY ou
     *                      NO_ACTIVE_COLLECTION (sem caso ativo, carteira inativa ou sem título em aberto; decisão 1922)
     * @param lastContactOn dia do último contato efetivo com o devedor (só a data; nunca canal, horário ou tentativa)
     * @param creditorHoldRequestId pedido de origem da suspensão pelo credor no portal (só em {@code CREDITOR_REQUEST};
     *                      o id do pedido, nunca o do caso)
     */
    record CaseStanding(String hold, LocalDate lastContactOn, UUID creditorHoldRequestId) {
    }

    /** @param situation IN_PROGRESS ou CLOSED; @param disputeId só com pedido ao credor */
    record CreditorTitleDispute(LocalDate openedOn, String situation, UUID disputeId) {
    }
}
