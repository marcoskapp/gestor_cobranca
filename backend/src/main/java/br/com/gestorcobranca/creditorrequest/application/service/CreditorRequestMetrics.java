package br.com.gestorcobranca.creditorrequest.application.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Métricas técnicas do módulo (docs/tecnico/logs-e-metricas.md): só direção, contexto, veredito e qual teto — nunca
 * assessoria, credor, pessoa, contestação ou texto (RS-93).
 */
@Component
class CreditorRequestMetrics {

    private final MeterRegistry registry;

    CreditorRequestMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** @param direction from_creditor ou to_creditor */
    void message(String direction, String context) {
        registry.counter("creditor_requests.messages", "direction", direction, "context", context).increment();
    }

    /** @param verdict clean, not_scanned, infected, unavailable ou failed */
    void documentScan(String engine, String verdict) {
        registry.counter("creditor_requests.documents", "engine", engine, "verdict", verdict).increment();
    }

    void documentScanDuration(String engine, Duration duration) {
        registry.timer("creditor_requests.documents.scan.duration", "engine", engine).record(duration);
    }

    void documentAttached() {
        registry.counter("creditor_requests.documents.attached").increment();
    }

    /** Pedidos apagados pelo prazo de retenção {@code CREDITOR_REQUESTS}. */
    void retentionErased(int requests) {
        registry.counter("creditor_requests.retention.erased").increment(requests);
    }

    /** Falha de um job do módulo numa assessoria. */
    void jobFailure(String job) {
        registry.counter("creditor_request.jobs.failures", "job", job).increment();
    }

    /** @param limit qual teto diário recusou o envio */
    void dailyLimit(String limit) {
        registry.counter("creditor_requests.daily_limit.rejected", "limit", limit).increment();
    }

    /** Instrução aberta (Portal 3). @param theme tema escolhido; @param effect information, immediate, operational, rule */
    void opened(String theme, String effect) {
        registry.counter("creditor_requests.opened", "theme", theme, "effect", effect).increment();
    }

    /**
     * Instrução encerrada pela assessoria.
     *
     * @param outcome completed, declined ou acknowledged
     * @param overdue encerrada depois do prazo da assessoria
     */
    void closed(String theme, String outcome, boolean overdue) {
        registry.counter("creditor_requests.closed", "theme", theme, "outcome", outcome, "overdue",
                String.valueOf(overdue)).increment();
    }

    /** Da abertura ao encerramento (ou ao "Ciente" da suspensão imediata). */
    void responseTime(String theme, Duration duration) {
        registry.timer("creditor_requests.response_time", "theme", theme).record(duration);
    }

    /** @param target title ou case */
    void immediateAction(String target) {
        registry.counter("creditor_requests.immediate_actions", "target", target).increment();
    }
}
