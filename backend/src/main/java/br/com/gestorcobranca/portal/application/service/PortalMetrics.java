package br.com.gestorcobranca.portal.application.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Métricas {@code portal.*} (catálogo em docs/tecnico/logs-e-metricas.md §5). Rótulos de baixa
 * cardinalidade: nunca credor, devedor ou slug.
 */
@Component
class PortalMetrics {

    /** Etapas do funil, contadas uma vez por sessão (pagamento: uma vez por acordo). */
    enum Step { ACCESS, SIMULATION, ACCEPTANCE, PIX_ISSUED, PAYMENT_CONFIRMED }

    private final MeterRegistry registry;

    PortalMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Pedido de código: {@code outcome} = SENT, DECOY, NOT_DELIVERED. */
    void codeRequested(String channel, String outcome) {
        registry.counter("portal.access.code_requests", "channel", channel, "outcome", outcome).increment();
    }

    /** Resultado da verificação: {@code method} OTP/LINK; {@code outcome} SUCCESS, INVALID, KNOWLEDGE_REQUIRED. */
    void login(String method, String outcome) {
        registry.counter("portal.access.logins", "method", method, "outcome", outcome).increment();
    }

    /** Bloqueio progressivo aplicado ({@code key} DOCUMENT/IP) ou requisição recusada por bloqueio vigente. */
    void locked(String key, String event) {
        registry.counter("portal.access.locks", "key", key, "event", event).increment();
    }

    void linkIssued(String channel, String outcome) {
        registry.counter("portal.access.links", "channel", channel, "outcome", outcome).increment();
    }

    /**
     * {@code event}: OPENED, REFRESHED (token de acesso trocado perto do vencimento), LOGOUT, REVOKED, EXPIRED; retomada
     * pelo cookie (decisão 1683): RESUMED, RESUME_NO_COOKIE, RESUME_REFUSED, REVOKED_REUSE (reuso do token de renovação)
     * e REPLACED (nova entrada no mesmo navegador encerrou a sessão anterior).
     */
    void session(String event) {
        registry.counter("portal.sessions", "event", event).increment();
    }

    void funnel(Step step) {
        registry.counter("portal.funnel", "step", step.name()).increment();
    }

    /** Dívida exibida sem condição: {@code reason} = AGREEMENT_ACTIVE, NO_POLICY, LEGAL_HOLD, NOT_ELIGIBLE. */
    void debtUnavailable(String reason) {
        registry.counter("portal.debts.unavailable", "reason", reason).increment();
    }

    /** Oferta pedida no aceite que não é válida/dentro da alçada do canal (recusada no servidor). */
    void offerRefused(String reason) {
        registry.counter("portal.offers.refused", "reason", reason).increment();
    }

    /** {@code plan}: CASH (à vista) ou INSTALLMENTS. */
    void agreementFormalized(String plan) {
        registry.counter("portal.agreements.formalized", "plan", plan).increment();
    }

    /** {@code outcome}: ISSUED, REUSED, FAILED. */
    /** Confirmação do representante da empresa: CONFIRMED, UNCONFIRMED ou LOCKED (sem dado pessoal). */
    void representative(String outcome) {
        registry.counter("portal.representative", "outcome", outcome).increment();
    }

    void pix(String outcome) {
        registry.counter("portal.pix", "outcome", outcome).increment();
    }

    /** {@code outcome}: CREATED, FORWARDED, UNDELIVERED. */
    void serviceRequest(String reason, String outcome) {
        registry.counter("portal.service_requests", "reason", reason, "outcome", outcome).increment();
    }

    /** Contestação do portal registrada no collection: OPENED, ALREADY_OPEN, NO_CASE ou NO_TITLES. */
    void disputeIntake(String outcome) {
        registry.counter("portal.dispute_intake", "outcome", outcome).increment();
    }

    /** Descarte de dados de acesso: {@code kind} CHALLENGE, THROTTLE, SESSION_CLIENT_DATA. */
    void retention(String kind, int purged) {
        if (purged > 0) {
            registry.counter("portal.retention.purged", "kind", kind).increment(purged);
        }
    }

    void jobFailure(String job) {
        Counter.builder("portal.job.failures").tag("job", job).register(registry).increment();
    }
}
