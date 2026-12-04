package br.com.gestorcobranca.companyregistry.spi;

import java.util.List;

/**
 * Empresas fictícias para a fonte {@code fixture} da base do CNPJ (só sandbox, local e testes; nunca com o perfil
 * {@code prod}). Nenhum dado real.
 */
public interface FixtureCompanies {

    List<FixtureCompany> companies();

    /**
     * @param cnpj          CNPJ fictício na forma canônica (14 caracteres, DV válido)
     * @param status        situação cadastral: 1 nula, 2 ativa, 3 suspensa, 4 inapta, 8 baixada
     * @param legalNature   natureza jurídica de 4 dígitos (ex.: 2062 sociedade limitada, 2135 empresário individual)
     * @param specialStatus texto da situação especial no formato da Receita (ex.: "RECUPERACAO JUDICIAL"), ou nulo
     */
    record FixtureCompany(String cnpj, int status, int legalNature, String specialStatus) {
    }
}
