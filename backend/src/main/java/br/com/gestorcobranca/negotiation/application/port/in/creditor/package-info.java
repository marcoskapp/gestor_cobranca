/**
 * Interface do negotiation para o portal do credor (Portal 2, consulta de títulos; ADR 0017): os acordos dos títulos do
 * credor do ator {@code CREDITOR}, em lista branca (situação, valores, parcelas e próxima parcela; desconto só pelo
 * valor) — nunca política, alçada, negociador, canal, proposta ou simulação. Só o {@code creditorportal} declara
 * {@code negotiation :: creditor} ({@code ArchitectureTest}); como o {@code negotiation :: usecases} alcança os
 * subpacotes de {@code port.in}, a proteção real é a regra do ArchUnit.
 */
@NamedInterface("creditor")
package br.com.gestorcobranca.negotiation.application.port.in.creditor;

import org.springframework.modulith.NamedInterface;
