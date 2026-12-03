package br.com.gestorcobranca.debt.domain.model;

/** Resultado de uma verificação; os válidos por tipo estão em {@code CompanyVerificationRules}. */
public enum VerificationResult {
    // situação cadastral
    ACTIVE, CLOSED, UNFIT, SUSPENDED, NULL_REGISTRATION,
    // endereço e telefone
    MATCHES, DIVERGES,
    // presença comercial
    FOUND, PERMANENTLY_CLOSED,
    // reputação
    RECORDED,
    // comum
    NOT_FOUND
}
