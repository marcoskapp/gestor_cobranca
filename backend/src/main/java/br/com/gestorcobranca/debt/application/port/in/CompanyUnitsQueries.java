package br.com.gestorcobranca.debt.application.port.in;

import java.util.Set;
import java.util.UUID;

/**
 * Matriz e filiais da mesma empresa (mesma raiz do CNPJ, pelo índice cego da raiz — nunca o CNPJ em claro). Consulta
 * interna, sem escopo do ator: devolve só identificadores, e quem chama filtra pelo próprio escopo (ex.: o collection
 * procura reincidência só nas contestações do mesmo credor, decisão 1854).
 */
public interface CompanyUnitsQueries {

    /** Devedores da mesma empresa, incluindo o próprio; pessoa física ou sem raiz = só o próprio; inexistente = vazio. */
    Set<UUID> companyUnits(UUID debtorId);
}
