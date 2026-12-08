package br.com.gestorcobranca.companyregistry.application.port.in;

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Mês da base da Receita em uso e quando passou a valer.
 *
 * @param loadId carga do mês (a republicação do mesmo mês é outra carga; o debt guarda de qual carga veio cada
 *               verificação automática)
 */
public record RegistrySnapshot(YearMonth referenceMonth, Instant activatedAt, UUID loadId) {
}
