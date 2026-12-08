package br.com.gestorcobranca.companyregistry.application.port.in;

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Carga de um mês descartada pela plataforma ao voltar ao mês anterior (decisão 1967): o que veio dela deixa de valer
 * em quem a usou.
 */
public record DiscardedLoad(UUID loadId, YearMonth referenceMonth, Instant discardedAt) {
}
