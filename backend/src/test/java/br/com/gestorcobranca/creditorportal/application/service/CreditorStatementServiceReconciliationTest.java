package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorStepUp;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Resultado do arquivo de baixas na métrica {@code creditor_portal.reconciliation.exports{outcome}} (AQ-07). */
class CreditorStatementServiceReconciliationTest {

    private final CreditorSettlementUseCases settlement = mock(CreditorSettlementUseCases.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final CreditorStatementService service = new CreditorStatementService(settlement, mock(CreditorStepUp.class),
            new CreditorPortalMetrics(registry), Clock.systemUTC());

    private double exports(String outcome) {
        return registry.counter("creditor_portal.reconciliation.exports", "format", "csv", "outcome", outcome).count();
    }

    @Test
    void timeoutHasItsOwnOutcome() {
        when(settlement.reconciliationFile(any(), any())).thenThrow(new TemporarilyUnavailableException(
                "reconciliation.timeout", "demorou", 60));
        assertThatThrownBy(() -> service.reconciliationFile(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(TemporarilyUnavailableException.class);
        assertThat(exports("timeout")).isEqualTo(1);
        assertThat(exports("failed")).isZero();
    }

    @Test
    void tooLargeAndUnexpectedFailureAreDistinct() {
        when(settlement.reconciliationFile(any(), any()))
                .thenThrow(new BusinessRuleException("reconciliation.too_large", "grande"))
                .thenThrow(new IllegalStateException("falhou"));
        assertThatThrownBy(() -> service.reconciliationFile(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.reconciliationFile(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(exports("too_large")).isEqualTo(1);
        assertThat(exports("failed")).isEqualTo(1);
    }
}
