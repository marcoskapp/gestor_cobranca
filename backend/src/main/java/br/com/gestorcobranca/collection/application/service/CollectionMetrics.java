package br.com.gestorcobranca.collection.application.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Métricas do módulo (Micrometer → CloudWatch). Os nomes e tags são contrato com painéis e
 * alarmes, documentados em {@code docs/tecnico/logs-e-metricas.md} §5 — não renomear. Tags só com valores de
 * baixa cardinalidade (enums, faixas); nunca ids.
 */
@Component
class CollectionMetrics {

    private final MeterRegistry registry;

    CollectionMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Motivo de inelegibilidade ou canal gravado que esta versão não conhece (AQ-03; sem o valor na tag). */
    void unknownEligibilityValue() {
        registry.counter("collection.eligibility.unknown_reason").increment();
    }

    void caseOpened(String trigger) {
        registry.counter("collection.cases.opened", "trigger", trigger).increment();
    }

    void caseClosed(String reason) {
        registry.counter("collection.cases.closed", "reason", reason).increment();
    }

    void caseTransition(String from, String to) {
        registry.counter("collection.cases.transitions", "from", from, "to", to).increment();
    }

    void eligibilityEvaluated(boolean eligible, boolean changed) {
        registry.counter("collection.eligibility.evaluations", "outcome", eligible ? "eligible" : "ineligible",
                "changed", Boolean.toString(changed)).increment();
    }

    void ineligibleReason(String reason) {
        registry.counter("collection.eligibility.reasons", "reason", reason).increment();
    }

    void assignment(String mode, String ownerType) {
        registry.counter("collection.assignments", "mode", mode, "owner", ownerType).increment();
    }

    /** @param outcome own_callback, queue, empty, capacity */
    void nextCase(String outcome, Duration duration) {
        registry.counter("collection.next_case", "outcome", outcome).increment();
        Timer.builder("collection.next_case.duration").tag("outcome", outcome).publishPercentiles(0.5, 0.95, 0.99)
                .register(registry).record(duration);
    }

    void distribution(String strategy, int assigned, int unassigned) {
        registry.counter("collection.distribution.cases", "strategy", strategy, "outcome", "assigned").increment(assigned);
        registry.counter("collection.distribution.cases", "strategy", strategy, "outcome", "unassigned")
                .increment(unassigned);
    }

    /** Rodada de distribuição em lote: {@code trigger} MANUAL ou AUTOMATIC. */
    void distributionRun(String trigger, String strategy) {
        registry.counter("collection.distribution.runs", "trigger", trigger, "strategy", strategy).increment();
    }

    /** Caso atribuído na distribuição por nível: nível de quem recebeu × faixa de potencial (agregado, sem pessoa). */
    void tieredAssignment(String tier, String band) {
        registry.counter("collection.distribution.tiered", "tier", tier, "band", band).increment();
    }

    /** "Próximo caso" numa fila por nível: faixa entregue e se foi vez de desenvolvimento. */
    void tieredNextCase(String band, boolean development) {
        registry.counter("collection.next_case.tiered", "band", band, "development", String.valueOf(development))
                .increment();
    }

    /** Verificação da distribuição automática por fila: {@code executed}, {@code failed}. */
    void autoDistribution(String outcome) {
        registry.counter("collection.auto_distribution", "outcome", outcome).increment();
    }

    void interaction(String channel, String direction, boolean effective, String source) {
        registry.counter("collection.interactions", "channel", channel, "direction", direction,
                "effective", Boolean.toString(effective), "source", source).increment();
    }

    /** Ação automática da tabulação: {@code action} × {@code outcome} (DONE, ALREADY_IN_EFFECT, NO_TITLES). */
    void followUp(String action, String outcome) {
        registry.counter("collection.tabulation_follow_ups", "action", action, "outcome", outcome).increment();
    }

    void callback(String status) {
        registry.counter("collection.callbacks", "status", status).increment();
    }

    void promise(String status) {
        registry.counter("collection.promises", "status", status).increment();
    }

    void dispute(String status) {
        registry.counter("collection.disputes", "status", status).increment();
    }

    /** Contestação aberta pelo devedor no portal: OPENED, ALREADY_OPEN, NO_CASE ou NO_TITLES. */
    void portalDisputeIntake(String outcome) {
        registry.counter("collection.disputes.portal_intake", "outcome", outcome).increment();
    }

    void disputeOverdue(String type) {
        registry.counter("collection.disputes.overdue", "type", type).increment();
    }

    /** @param mode MANUAL, TAKE, AUTOMATIC, REDISTRIBUTION, RELEASE */
    void disputeAssignment(String mode) {
        registry.counter("collection.disputes.assignments", "mode", mode).increment();
    }

    /** @param purpose REQUEST, REMINDER, OVERDUE; @param outcome sent, rejected, transient, exhausted */
    void disputeMail(String purpose, String outcome) {
        registry.counter("collection.disputes.creditor_mails", "purpose", purpose, "outcome", outcome).increment();
    }

    void disputeMailDuration(Duration duration) {
        Timer.builder("collection.disputes.creditor_mail.duration").publishPercentiles(0.5, 0.95, 0.99)
                .register(registry).record(duration);
    }

    void disputeCreditorRequestOverdue(String type) {
        registry.counter("collection.disputes.creditor_overdue", "type", type).increment();
    }

    /** @param source MANUAL ou PUBLIC_API */
    void disputeCreditorResponse(String source) {
        registry.counter("collection.disputes.creditor_responses", "source", source).increment();
    }

    /** @param outcome desfecho comercial do credor na contestação de produto (REFUSED, RETURN_ACCEPTED, ...) */
    void disputeCommercialOutcome(String outcome) {
        registry.counter("collection.disputes.commercial_outcomes", "outcome", outcome).increment();
    }

    /** Contestação de produto reincidente (decisão 1854). @param origin OPERATOR, DEBTOR, CREDITOR ou LEGAL */
    void disputeRepeatFlagged(String origin) {
        registry.counter("collection.disputes.repeat_flagged", "origin", origin).increment();
    }

    /**
     * Etapa "aguardando devolução" (decisões 1860–1862).
     *
     * @param event awaited, extended, overdue, received, not_returned, cancelled; declaração do credor (fase C1):
     *              reported, report_confirmed, report_declined
     */
    void disputeReturn(String event) {
        registry.counter("collection.disputes.product_returns", "event", event).increment();
    }

    /** @param outcome queued, blocked, registered */
    void disputeDebtorNotice(String channel, String outcome) {
        registry.counter("collection.disputes.debtor_notices", "channel", channel, "outcome", outcome).increment();
    }

    /** @param status PENDING (sugerido), DONE, DISMISSED */
    void disputeAdjustment(String action, String status) {
        registry.counter("collection.disputes.adjustments", "action", action, "status", status).increment();
    }

    /** @param outcome served, expired, exhausted, unknown, malformed, rate_limited */
    void disputeLinkDownload(String outcome) {
        registry.counter("collection.disputes.evidence_link", "outcome", outcome).increment();
    }

    void sync(String trigger, int cases, Duration duration) {
        registry.counter("collection.sync.cases", "trigger", trigger).increment(cases);
        Timer.builder("collection.sync.duration").tag("trigger", trigger).register(registry).record(duration);
    }

    void eventConsumed(String type) {
        registry.counter("collection.events.consumed", "type", type).increment();
    }

    void jobFailure(String job) {
        registry.counter("collection.jobs.failures", "job", job).increment();
    }

    /** @param outcome clean, not_scanned, infected, unavailable */
    void disputeDocumentScan(String engine, String outcome) {
        registry.counter("collection.disputes.document_scans", "engine", engine, "outcome", outcome).increment();
    }

    void disputeDocumentScanDuration(String engine, Duration duration) {
        Timer.builder("collection.disputes.document_scan.duration").tag("engine", engine)
                .publishPercentiles(0.5, 0.95, 0.99).register(registry).record(duration);
    }

    /**
     * E-mail recebido no subdomínio de entrada.
     *
     * @param outcome accepted, quarantined, unrouted ou duplicate
     * @param reason  motivo da quarentena ou da falta de rota (none quando aceito)
     */
    void disputeMailReceived(String outcome, String reason) {
        registry.counter("collection.disputes.mail_replies.received", "outcome", outcome, "reason", reason).increment();
    }

    /** @param outcome accepted, rejected_type, rejected_size, rejected_limit ou rejected_active_content */
    void disputeMailAttachment(String outcome) {
        registry.counter("collection.disputes.mail_replies.attachments", "outcome", outcome).increment();
    }

    /** @param outcome confirmed, dismissed ou released */
    void disputeMailDecision(String outcome) {
        registry.counter("collection.disputes.mail_replies.decisions", "outcome", outcome).increment();
    }

    /** Tempo do recebimento do e-mail à confirmação da posição pelo analista. */
    void disputeMailConfirmationTime(Duration duration) {
        Timer.builder("collection.disputes.mail_replies.time_to_confirmation")
                .publishPercentiles(0.5, 0.95).register(registry).record(duration);
    }
}
