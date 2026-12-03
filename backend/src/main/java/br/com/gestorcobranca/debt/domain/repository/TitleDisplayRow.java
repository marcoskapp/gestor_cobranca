package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.TitleStatus;

import java.util.UUID;

/**
 * Projeção só de leitura de um título para a referência de exibição ({@code debt :: references}, ADR 0013): sem
 * carregar a entidade. {@code displayExternalId} segue a mesma regra de {@code DebtTitle#displayExternalId()} (a forma
 * mascarada guardada na anonimização, senão o gravado), resolvida na consulta; {@code masked} = a forma mascarada.
 */
public record TitleDisplayRow(UUID id, UUID creditorId, String displayExternalId, boolean masked,
                              Integer installmentNumber, TitleStatus status, UUID originContractId) {
}
