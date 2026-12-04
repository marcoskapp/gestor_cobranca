package br.com.gestorcobranca.companyregistry.domain.model;

/** Colunas mínimas de uma empresa do arquivo de Empresas: só o CNPJ básico e a natureza jurídica (decisão 1769). */
public record CompanyRecord(String cnpjBase, int legalNature) {
}
