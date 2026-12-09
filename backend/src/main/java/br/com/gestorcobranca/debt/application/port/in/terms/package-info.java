/**
 * Interface estreita do debt para o termo de acordo: só o {@code negotiation} declara {@code debt :: terms} e só ele a
 * chama ({@code ArchitectureTest}). Devolve o CPF/CNPJ completo do devedor apenas para o termo cujo modelo do credor
 * pede a identificação completa, com o devedor visível ao ator e registro de acesso a dado sensível com a finalidade.
 */
@NamedInterface("terms")
package br.com.gestorcobranca.debt.application.port.in.terms;

import org.springframework.modulith.NamedInterface;
