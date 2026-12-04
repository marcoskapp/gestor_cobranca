package br.com.gestorcobranca.companyregistry.domain.model;

/** Motivo de uma linha do arquivo não ser carregada. Só a contagem por motivo é guardada, nunca a linha. */
public enum RejectionReason {
    COLUMN_COUNT, QUOTING, CNPJ, STATUS, DATE, NUMBER, LEGAL_NATURE
}
