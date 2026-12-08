/**
 * Interface do debt para o portal do credor (Portal 2, consulta de títulos; ADR 0017): os títulos do credor do ator
 * {@code CREDITOR}, com a minimização feita aqui, no dono (lista branca: referência, contrato, documento mascarado,
 * valores, carteira e situação codificada — nunca o nome do devedor fora de {@link
 * br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries#debtorName}, nem contato, observação ou
 * texto do motivo). Só o {@code creditorportal} declara {@code debt :: creditor} ({@code ArchitectureTest}); como o
 * {@code debt :: usecases} alcança os subpacotes de {@code port.in}, a proteção real é a regra do ArchUnit.
 */
@NamedInterface("creditor")
package br.com.gestorcobranca.debt.application.port.in.creditor;

import org.springframework.modulith.NamedInterface;
