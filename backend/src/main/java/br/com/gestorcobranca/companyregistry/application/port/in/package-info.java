/**
 * Interface pública do módulo companyregistry: a consulta à base aberta do CNPJ. Só o {@code debt} a usa (regra no
 * {@code ArchitectureTest}), sempre com o documento de um devedor já carregado sob escopo (SEG-20261204-49).
 */
@NamedInterface("usecases")
package br.com.gestorcobranca.companyregistry.application.port.in;

import org.springframework.modulith.NamedInterface;
