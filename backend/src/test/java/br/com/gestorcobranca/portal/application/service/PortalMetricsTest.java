package br.com.gestorcobranca.portal.application.service;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Nome e tags das métricas {@code portal.*} são contrato com os alarmes do CloudWatch (decisão 1715,
 * infra/terraform/modules/observability/alarms_debtor_portal.tf): a consulta do Metrics Insights lista no
 * {@code SCHEMA} exatamente estas dimensões (mais application/env). Uma tag a mais ou a menos deixa o alarme mudo
 * (sem dado = OK). Os valores de outcome/event que os alarmes filtram também ficam fixados aqui (SEG-20261204-35,
 * decisão 1810), pelo método que o serviço chama. Mudou aqui → mude o alarme e o seu teste na mesma mudança.
 */
class PortalMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PortalMetrics metrics = new PortalMetrics(registry);

    @Test
    void codeRequestsCarryOnlyChannelAndTheOutcomesTheAlarmsFilter() {
        metrics.codeSent("SMS");
        metrics.codeDecoy("SMS");
        metrics.codeNotDelivered("EMAIL");
        metrics.codeDailyCap("WHATSAPP");

        assertThat(tagKeys("portal.access.code_requests")).containsExactly("channel", "outcome");
        assertThat(count("portal.access.code_requests", "outcome", "SENT")).isEqualTo(1.0);
        assertThat(count("portal.access.code_requests", "outcome", "DECOY")).isEqualTo(1.0);
        assertThat(count("portal.access.code_requests", "outcome", "NOT_DELIVERED")).isEqualTo(1.0);
        assertThat(count("portal.access.code_requests", "outcome", "DAILY_CAP")).isEqualTo(1.0);
    }

    @Test
    void loginsCarryOnlyMethodAndOutcome() {
        metrics.loginInvalid("OTP");

        assertThat(tagKeys("portal.access.logins")).containsExactly("method", "outcome");
        assertThat(count("portal.access.logins", "outcome", "INVALID")).isEqualTo(1.0);
    }

    @Test
    void locksCarryOnlyKeyAndTheEventsTheAlarmsFilter() {
        metrics.lockApplied("REP_IP");
        metrics.lockRefused("ANY");

        assertThat(tagKeys("portal.access.locks")).containsExactly("event", "key");
        assertThat(count("portal.access.locks", "event", "APPLIED")).isEqualTo(1.0);
        assertThat(count("portal.access.locks", "event", "REFUSED")).isEqualTo(1.0);
    }

    @Test
    void sessionsCarryOnlyEvent() {
        metrics.session("REVOKED_REUSE");

        assertThat(tagKeys("portal.sessions")).containsExactly("event");
    }

    @Test
    void representativeCarriesOnlyOutcome() {
        metrics.representative("UNCONFIRMED");

        assertThat(tagKeys("portal.representative")).containsExactly("outcome");
        assertThat(count("portal.representative", "outcome", "UNCONFIRMED")).isEqualTo(1.0);
    }

    @Test
    void pixCarriesOnlyOutcome() {
        metrics.pix("FAILED");

        assertThat(tagKeys("portal.pix")).containsExactly("outcome");
        assertThat(count("portal.pix", "outcome", "FAILED")).isEqualTo(1.0);
    }

    @Test
    void serviceRequestsCarryOnlyReasonAndOutcome() {
        metrics.serviceRequest("CONTACT", "UNDELIVERED");

        assertThat(tagKeys("portal.service_requests")).containsExactly("outcome", "reason");
        assertThat(count("portal.service_requests", "outcome", "UNDELIVERED")).isEqualTo(1.0);
    }

    @Test
    void jobFailuresCarryOnlyJob() {
        metrics.jobFailure("portal.retention");

        assertThat(tagKeys("portal.job.failures")).containsExactly("job");
        assertThat(count("portal.job.failures", "job", "portal.retention")).isEqualTo(1.0);
    }

    /** Chaves das tags de todos os medidores com o nome (em ordem alfabética, como o Micrometer as guarda). */
    private List<String> tagKeys(String name) {
        List<Meter> meters = registry.find(name).meters().stream().toList();
        assertThat(meters).as("métrica %s registrada", name).isNotEmpty();
        List<List<String>> keys = meters.stream()
                .map(m -> m.getId().getTags().stream().map(Tag::getKey).toList())
                .distinct().toList();
        assertThat(keys).as("as mesmas tags em todas as séries de %s", name).hasSize(1);
        return keys.get(0);
    }

    private double count(String name, String tag, String value) {
        return registry.get(name).tag(tag, value).counter().count();
    }
}
