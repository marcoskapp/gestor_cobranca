package br.com.gestorcobranca.companyregistry.domain.model;

/** Ação da plataforma sobre a base do CNPJ ({@code companyregistry.md} §7; F2.3a). */
public enum OperationAction {
    /** Ativar um mês recusado pela plausibilidade, dentro dos limites duros (decisão 1969). */
    RELEASE,
    /** Voltar ao mês anterior; o mês que sai fica descartado de vez (decisão 1967). */
    ROLLBACK,
    /** Rearmar um mês que falhou ou foi recusado; carga e validação só na janela da noite (decisão 1968). */
    RETRY
}
