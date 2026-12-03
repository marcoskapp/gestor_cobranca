/**
 * Interface estreita do debt para a referência de exibição dos títulos (ADR 0013): só o {@code settlement} declara
 * {@code debt :: references} e só ele a chama ({@code ArchitectureTest}), para o arquivo de baixas do credor e a ficha
 * do demonstrativo no portal do credor. Devolve apenas a forma de exibição do identificador do título no credor
 * ({@code displayExternalId}, mascarada para titular anonimizado), a do contrato de origem e a situação atual — nunca o
 * valor gravado, nome, documento ou contato.
 */
@NamedInterface("references")
package br.com.gestorcobranca.debt.application.port.in.references;

import org.springframework.modulith.NamedInterface;
