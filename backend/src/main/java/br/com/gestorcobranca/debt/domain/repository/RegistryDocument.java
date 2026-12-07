package br.com.gestorcobranca.debt.domain.repository;

import java.util.UUID;

/**
 * Documento de um devedor travado para a verificação automática pela base do CNPJ (só id e documento decifrado;
 * SEG-20261204-57). Nunca vai para log, evento ou mensagem de exceção.
 */
public record RegistryDocument(UUID debtorId, String document) {

    @Override
    public String toString() {
        return "RegistryDocument[debtorId=" + debtorId + "]";
    }
}
