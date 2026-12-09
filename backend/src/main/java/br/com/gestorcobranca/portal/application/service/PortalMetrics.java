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

    // Os valores de outcome/event abaixo são filtrados pelos alarmes de alarms_debtor_portal.tf (decisões 1715 e
    // 1810) e fixados em PortalMetricsTest: um método por valor, sem literal no chamador. Renomear um valor deixa o
    // alarme mudo (sem dado = OK) — mude o alarme e o teste dele na mesma mudança.

    /** Código entregue ao communication para envio (alarme debtor-codes-sent). */
    void codeSent(String channel) {
        codeRequested(channel, "SENT");
    }

    /** Pedido para documento sem cadastro: desafio fictício, nada enviado (alarme debtor-code-decoy). */
    void codeDecoy(String channel) {
        codeRequested(channel, "DECOY");
    }

    /** Código recusado antes do envio ou fila de envio cheia (alarme debtor-codes-not-delivered). */
    void codeNotDelivered(String channel) {
        codeRequested(channel, "NOT_DELIVERED");
    }

    /** Teto diário de códigos do documento atingido, com ou sem cadastro (alarme debtor-code-daily-cap). */
    void codeDailyCap(String channel) {
        codeRequested(channel, "DAILY_CAP");
    }

    private void codeRequested(String channel, String outcome) {
        registry.counter("portal.access.code_requests", "channel", channel, "outcome", outcome).increment();
    }

    /** Código, link ou resposta de conhecimento recusado (alarme debtor-login-invalid). */
    void loginInvalid(String method) {
        login(method, "INVALID");
    }

    /**
     * Resultado da verificação: {@code method} OTP/LINK; {@code outcome} SUCCESS, KNOWLEDGE_REQUIRED
     * (INVALID: {@link #loginInvalid}).
     */
    void login(String method, String outcome) {
        registry.counter("portal.access.logins", "method", method, "outcome", outcome).increment();
    }

    /** Bloqueio progressivo aplicado: {@code key} IP, DOCUMENT, REP_DEBTOR ou REP_IP (alarme debtor-locks-applied). */
    void lockApplied(String key) {
        locked(key, "APPLIED");
    }

    /**
     * Requisição recusada por bloqueio vigente: {@code key} ANY, REPRESENTATIVE ou TERM_PREVIEW (alarme
     * debtor-locks-refused).
     */
    void lockRefused(String key) {
        locked(key, "REFUSED");
    }

    private void locked(String key, String event) {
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

    /** Confirmação do representante da empresa: CONFIRMED, UNCONFIRMED ou LOCKED (sem dado pessoal). */
    void representative(String outcome) {
        registry.counter("portal.representative", "outcome", outcome).increment();
    }

    /** {@code outcome}: ISSUED, REUSED, FAILED. */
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
