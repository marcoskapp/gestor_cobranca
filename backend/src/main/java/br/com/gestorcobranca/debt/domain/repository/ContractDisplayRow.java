package br.com.gestorcobranca.debt.domain.repository;

import java.util.UUID;

/**
 * Projeção só de leitura do contrato de origem para a referência de exibição ({@code debt :: references}):
 * {@code displayExternalId} segue a regra de {@code OriginContract#displayExternalId()} (mascarada com o titular
 * eliminado), resolvida na consulta.
 */
public record ContractDisplayRow(UUID id, UUID creditorId, String displayExternalId) {
}
