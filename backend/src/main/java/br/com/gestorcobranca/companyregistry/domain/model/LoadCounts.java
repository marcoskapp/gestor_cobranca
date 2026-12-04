package br.com.gestorcobranca.companyregistry.domain.model;

/**
 * Contagens de uma carga, conferidas antes da troca (só números, nunca dado de linha).
 *
 * @param read          linhas lidas de Estabelecimentos
 * @param rejected      linhas de Estabelecimentos recusadas pelo layout
 * @param loaded        linhas carregadas na tabela do mês
 * @param active        carregadas com situação ativa
 * @param withoutNature carregadas cujo CNPJ básico não está no arquivo de Empresas
 */
public record LoadCounts(long read, long rejected, long loaded, long active, long withoutNature) {
}
