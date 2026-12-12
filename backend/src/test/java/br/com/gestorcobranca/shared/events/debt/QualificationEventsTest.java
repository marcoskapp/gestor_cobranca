package br.com.gestorcobranca.shared.events.debt;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Eventos da qualificação do devedor PJ (F2.3c-2) sem o resumo, a situação nem o gatilho: o consumidor relê na porta
 * do debt (SEG-20261207-31, SEG-20261209-11).
 */
class QualificationEventsTest {

    private static String[] components(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toArray(String[]::new);
    }

    @Test
    void theEventsCarryOnlyIdentifiers() {
        assertThat(components(DebtorQualificationChanged.class))
                .containsExactly("eventId", "tenantId", "occurredAt", "debtorId");
        assertThat(components(CompanyQualificationAvailabilityChanged.class))
                .containsExactly("eventId", "tenantId", "occurredAt", "available");
    }
}
