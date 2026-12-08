/**
 * Interface do debt para os pedidos do credor (Portal 3, ADR 0018): o contexto de um título (credor, devedor, carteira,
 * situação e a última retomada de suspensão pedida pelo credor) com a regra de acesso do debt e a referência de
 * exibição lida na hora (nunca copiada para o pedido). Só o {@code creditorrequest} declara {@code debt :: requests}
 * ({@code ArchitectureTest.onlyCreditorRequestUsesTitleRequestContexts}); como o {@code debt :: usecases} alcança os
 * subpacotes de {@code port.in}, a proteção real é a regra do ArchUnit.
 */
@NamedInterface("requests")
package br.com.gestorcobranca.debt.application.port.in.requests;

import org.springframework.modulith.NamedInterface;
