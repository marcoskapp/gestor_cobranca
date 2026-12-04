package br.com.gestorcobranca.payment.application.service;

import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code payment.instructions} é contrato com o alarme {@code payment-provider-failed} (decisão 1716,
 * infra/terraform/modules/observability/alarms_providers.tf): o {@code SCHEMA} do Metrics Insights lista exatamente
 * type e outcome (mais application/env), e o filtro compara {@code outcome = 'failed'}. Mudou aqui → mude o alarme e o
 * seu teste na mesma mudança.
 */
class PaymentMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PaymentMetrics metrics = new PaymentMetrics(registry);

    @Test
    void instructionsCarryOnlyTypeAndOutcome() {
        metrics.instruction("PIX", "failed");
        metrics.instruction("PIX", "registered");

        List<List<String>> keys = registry.find("payment.instructions").meters().stream()
                .map(m -> m.getId().getTags().stream().map(Tag::getKey).toList())
                .distinct().toList();
        assertThat(keys).containsExactly(List.of("outcome", "type"));
        assertThat(registry.get("payment.instructions").tags("type", "PIX", "outcome", "failed").counter().count())
                .isEqualTo(1.0);
    }
}
