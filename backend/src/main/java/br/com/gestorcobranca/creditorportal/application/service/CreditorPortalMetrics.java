package br.com.gestorcobranca.creditorportal.application.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Métricas técnicas das leituras do Início, da atividade e da consulta de títulos do portal do credor (fatia 7 e
 * Portal 2; logs-e-metricas.md §3.16).
 * Tags de cardinalidade fixa — nunca assessoria, credor ou pessoa. Acima de 2 s, WARN só com a duração.
 */
@Component
class CreditorPortalMetrics {

    private static final Logger LOG = LoggerFactory.getLogger(CreditorPortalMetrics.class);
    static final Duration SLOW = Duration.ofSeconds(2);

    private final MeterRegistry registry;

    CreditorPortalMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** @param cache {@code hit}, {@code miss} ou {@code none} (indicadores fora do ar) */
    void overview(Duration elapsed, String cache) {
        Timer.builder("creditor_portal.overview.duration").tag("cache", cache).publishPercentiles(0.5, 0.95, 0.99)
                .register(registry).record(elapsed);
        if (elapsed.compareTo(SLOW) > 0) {
            LOG.atWarn().addKeyValue("durationMs", elapsed.toMillis()).log("Início do portal do credor lento");
        }
    }

    /** @param scope {@code own} ou {@code team} */
    void activity(String scope) {
        Counter.builder("creditor_portal.activity.requests").tag("scope", scope).register(registry).increment();
    }

    /**
     * Arquivo de baixas ({@code creditor_portal.reconciliation.exports{format,outcome}}, duração e linhas).
     *
     * @param outcome {@code generated}, {@code too_large}, {@code invalid}, {@code denied}, {@code timeout} (503
     *                {@code reconciliation.timeout}, duração máxima) ou {@code failed}; a recusa sem vaga (429) é
     *                contada em {@code creditor_portal.reads.rejected{reason=busy}}
     * @param rows    linhas de movimento do arquivo gerado (negativo = não gerado)
     */
    void reconciliationExport(String outcome, Duration elapsed, int rows) {
        Counter.builder("creditor_portal.reconciliation.exports").tag("format", "csv").tag("outcome", outcome)
                .register(registry).increment();
        Timer.builder("creditor_portal.reconciliation.duration").tag("outcome", outcome)
                .publishPercentiles(0.5, 0.95, 0.99).register(registry).record(elapsed);
        if (rows >= 0) {
            DistributionSummary.builder("creditor_portal.reconciliation.rows").register(registry).record(rows);
        }
        if (elapsed.compareTo(SLOW) > 0) {
            LOG.atWarn().addKeyValue("durationMs", elapsed.toMillis()).addKeyValue("outcome", outcome)
                    .log("Arquivo de baixas do portal do credor lento");
        }
    }

    /**
     * Leitura da consulta de títulos (Portal 2): {@code creditor_portal.title_reads{operation}} — nunca o termo, o
     * título ou o nome.
     *
     * @param operation {@code title_search}, {@code title_detail} ou {@code debtor_name} (nome mostrado, dentro da cota)
     */
    void titleRead(String operation) {
        Counter.builder("creditor_portal.title_reads").tag("operation", operation).register(registry).increment();
    }

    /** Cota diária esgotada ({@code creditor_portal.quota.refused{quota}}; hoje só {@code debtor_name}). */
    void quotaRefused(String quota) {
        Counter.builder("creditor_portal.quota.refused").tag("quota", quota).register(registry).increment();
    }

    /**
     * Linha da cota presa além do {@code lock_timeout} ({@code creditor_portal.quota.busy{quota}}; 429
     * {@code creditor_portal.busy}, SEG-20261207-61); hoje só {@code debtor_name}.
     */
    void quotaBusy(String quota) {
        Counter.builder("creditor_portal.quota.busy").tag("quota", quota).register(registry).increment();
    }

    /** Fonte do Início fora do ar nesta resposta (a seção fica indisponível). */
    void sourceUnavailable(String source) {
        Counter.builder("creditor_portal.sources.unavailable").tag("source", source).register(registry).increment();
    }

    /**
     * Falha de um agendamento do portal do credor ({@code creditor_portal.jobs.failures{job}}, como os
     * {@code *.jobs.failures} dos demais módulos); hoje só {@code creditorportal.usage-quota-retention}, por assessoria.
     */
    void jobFailure(String job) {
        Counter.builder("creditor_portal.jobs.failures").tag("job", job).register(registry).increment();
    }

    /**
     * Fonte da consulta de títulos fora do ar nesta resposta ({@code creditor_portal.title_sources.unavailable{source}},
     * separada da do Início para o alarme próprio; decisão 1923).
     *
     * @param source {@code agreements}, {@code cases}, {@code payments}, {@code movements} ou {@code disputes}
     */
    void titleSourceUnavailable(String source) {
        Counter.builder("creditor_portal.title_sources.unavailable").tag("source", source).register(registry)
                .increment();
    }
    /** Acima disto a linha do tempo da ficha "Devedor" conta como lenta (o alarme de p95 > 3 s usa a fração lenta). */
    static final Duration DEBTOR_TIMELINE_SLOW = Duration.ofSeconds(3);

    /**
     * Página da linha do tempo da ficha "Devedor" (ADR 0020): {@code creditor_portal.debtor_timeline.duration} e, acima
     * de {@link #DEBTOR_TIMELINE_SLOW}, {@code creditor_portal.debtor_timeline.slow} (o alarme compara a fração lenta com
     * 5%, o mesmo que p95 &gt; 3 s, sem depender da exportação de percentis). WARN só com a duração.
     */
    void debtorTimeline(Duration elapsed) {
        Timer.builder("creditor_portal.debtor_timeline.duration").publishPercentiles(0.5, 0.95, 0.99)
                .register(registry).record(elapsed);
        if (elapsed.compareTo(DEBTOR_TIMELINE_SLOW) > 0) {
            Counter.builder("creditor_portal.debtor_timeline.slow").register(registry).increment();
        }
        if (elapsed.compareTo(SLOW) > 0) {
            LOG.atWarn().addKeyValue("durationMs", elapsed.toMillis()).log("Linha do tempo do devedor lenta");
        }
    }

    /** Orçamento total da linha do tempo esgotado: as fontes restantes ficaram indisponíveis sem rodar. */
    void debtorTimelineBudgetExhausted() {
        Counter.builder("creditor_portal.debtor_timeline.budget_exhausted").register(registry).increment();
    }

    /**
     * Fonte da ficha "Devedor" fora do ar ou sem rodar por orçamento esgotado
     * ({@code creditor_portal.sources.unavailable{source=debtor_*}}; o alarme do Início soma só as fontes dele).
     *
     * @param source {@code titles}, {@code cases} (atendimentos e contestações na linha do tempo; situação dos títulos
     *               na lista), {@code attendance} (último atendimento), {@code agreements}, {@code payments},
     *               {@code requests}, {@code legal}, {@code references} (referências dos títulos citados) ou
     *               {@code portfolio_titles} (títulos da carteira para filtrar os pedidos)
     */
    void debtorSourceUnavailable(String source) {
        Counter.builder("creditor_portal.sources.unavailable").tag("source", "debtor_" + source).register(registry)
                .increment();
    }
}
