package br.com.gestorcobranca.debt.domain.model;

/** Tipo de verificação pública da empresa devedora (docs/negocio/qualificacao-devedor-pj.md §4), na ordem da ficha. */
public enum VerificationKind {
    REGISTRATION_STATUS, ADDRESS, PHONE, COMMERCIAL_PRESENCE, REPUTATION
}
