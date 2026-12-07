package br.com.gestorcobranca.debt.application.port.out;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Contagem das consultas sob demanda à base do CNPJ (SEG-20261204-54), no banco para valer entre instâncias. Roda na
 * transação de quem chama: uma consulta recusada pelo limite desfaz a própria contagem.
 */
public interface RegistryCheckUsage {

    /** Uso depois de contar esta consulta. */
    record Usage(int actorMinute, int actorDay, int tenantDay) {
    }

    /**
     * Conta uma consulta da pessoa na assessoria corrente.
     *
     * @param minute início do minuto corrente (UTC, truncado)
     * @param day    dia de negócio
     */
    Usage increment(UUID actorId, Instant minute, LocalDate day);

    /** Apaga contagens anteriores ao dia (retenção curta). @return linhas apagadas */
    int purgeBefore(LocalDate day);
}
