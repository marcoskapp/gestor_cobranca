package br.com.gestorcobranca.communication.application.service;

import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code communication.send.attempts} é contrato com os alarmes {@code messaging-provider-rejected} e
 * {@code messaging-provider-transient} (decisão 1716, infra/terraform/modules/observability/alarms_providers.tf): o
 * {@code SCHEMA} do Metrics Insights lista exatamente channel, provider e outcome (mais application/env), e o filtro
 * compara {@code outcome} em minúsculas. Mudou aqui → mude o alarme e o seu teste na mesma mudança.
 */
class CommunicationMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final CommunicationMetrics metrics = new CommunicationMetrics(registry);

    @Test
    void sendAttemptsCarryOnlyChannelProviderAndOutcome() {
        metrics.sendAttempt("WHATSAPP", "meta", "rejected");
        metrics.sendAttempt("EMAIL", "smtp", "transient");
        metrics.sendAttempt("EMAIL", "smtp", "accepted");

        List<List<String>> keys = registry.find("communication.send.attempts").meters().stream()
                .map(m -> m.getId().getTags().stream().map(Tag::getKey).toList())
                .distinct().toList();
        assertThat(keys).containsExactly(List.of("channel", "outcome", "provider"));
        assertThat(registry.get("communication.send.attempts").tag("outcome", "rejected").counter().count())
                .isEqualTo(1.0);
        assertThat(registry.get("communication.send.attempts").tag("outcome", "transient").counter().count())
                .isEqualTo(1.0);
    }
}
