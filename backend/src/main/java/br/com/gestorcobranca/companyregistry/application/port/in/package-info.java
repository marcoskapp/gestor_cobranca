/**
 * Interface pública do módulo companyregistry: a consulta à base aberta do CNPJ ({@code CompanyRegistryLookup}), que só
 * o {@code debt} usa, sempre com o documento de um devedor já carregado sob escopo (SEG-20261204-49), e a operação da
 * plataforma ({@code CompanyRegistryOperations}: liberar, voltar, tentar de novo; ADR 0019), que só a camada web do
 * próprio módulo usa. As duas restrições têm regra no {@code ArchitectureTest}.
 */
@NamedInterface("usecases")
package br.com.gestorcobranca.companyregistry.application.port.in;

import org.springframework.modulith.NamedInterface;
