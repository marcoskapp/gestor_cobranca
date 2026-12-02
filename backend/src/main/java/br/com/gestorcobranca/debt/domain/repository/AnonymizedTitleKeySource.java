package br.com.gestorcobranca.debt.domain.repository;

import java.util.UUID;

/**
 * Título de devedor anonimizado, só o necessário para calcular a chave HMAC (reconferência no encerramento do lote da
 * carga, decisão 1625): projeção sem entidade gerenciada, para a consulta em massa não encher o contexto. O identificador
 * gravado pode ser cru ou {@code anon:}; não exibir nem registrar em log.
 */
public record AnonymizedTitleKeySource(UUID debtorId, UUID creditorId, String externalId) {

    @Override
    public String toString() {
        return "AnonymizedTitleKeySource[debtorId=" + debtorId + ", creditorId=" + creditorId + "]";
    }
}
