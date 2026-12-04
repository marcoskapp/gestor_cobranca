package br.com.gestorcobranca.companyregistry.application.port.in;

import java.time.Instant;
import java.time.YearMonth;

/** Mês da base da Receita em uso e quando passou a valer. */
public record RegistrySnapshot(YearMonth referenceMonth, Instant activatedAt) {
}
