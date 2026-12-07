package br.com.gestorcobranca.debt.domain.model;

/**
 * Origem da verificação da empresa (qualificação F2, decisão 1772): registrada por uma pessoa ou consultada
 * automaticamente na base aberta do CNPJ. No empate de data, vale a manual.
 */
public enum VerificationOrigin {
    MANUAL, AUTOMATIC
}
