package br.com.gestorcobranca.companyregistry.domain.model;

/** As duas tabelas fixas da base: a carga escreve sempre na que não está ativa. */
public enum TargetTable {
    A, B;

    public TargetTable other() {
        return this == A ? B : A;
    }
}
