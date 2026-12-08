package br.com.gestorcobranca.collection.domain.repository;

import br.com.gestorcobranca.collection.domain.model.CaseStatus;
import br.com.gestorcobranca.shared.domain.CreditorSuspension;

import java.time.Instant;
import java.util.UUID;

/**
 * Colunas do caso lidas pelo contexto dos pedidos do credor por projeção, sem carregar a entidade: a leitura acontece
 * na transação da suspensão na hora antes de o comando do dono travar o devedor, e uma entidade já gerenciada seria
 * devolvida sem o estado gravado entretanto (o comando decidiria sobre o estado antigo e o flush falharia por versão).
 * Lida assim, o comando carrega o caso só depois da trava.
 */
public record CaseRequestRow(UUID id, UUID creditorId, UUID debtorId, UUID portfolioId, CaseStatus status,
                             Instant creditorHoldSince, UUID creditorHoldRequestId, Instant creditorHoldReleasedAt,
                             CreditorSuspension.ReleaseReason creditorHoldReleaseReason,
                             UUID creditorHoldReleasedRequestId) {
}
