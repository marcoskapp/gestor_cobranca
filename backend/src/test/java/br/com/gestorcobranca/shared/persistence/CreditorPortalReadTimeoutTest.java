package br.com.gestorcobranca.shared.persistence;

import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Tempo limite de cada comando das fontes do portal do credor, dentro e fora de um prazo total (decisão 2022). */
class CreditorPortalReadTimeoutTest {

    private final StatementTimeout statementTimeout = mock(StatementTimeout.class);
    private final CreditorPortalReadTimeout timeout = new CreditorPortalReadTimeout(statementTimeout, Duration.ofSeconds(2));

    @Test
    void semEscopoUsaOTempoLimiteDaFonte() {
        timeout.apply();
        verify(statementTimeout).apply(Duration.ofSeconds(2));
    }

    @Test
    void dentroDoEscopoUsaOMenorEntreOLimiteEOQueResta() {
        ReadDeadline.within(Duration.ofSeconds(10), () -> {
            timeout.apply();
            return null;
        });
        verify(statementTimeout).apply(Duration.ofSeconds(2));

        ReadDeadline.within(Duration.ofMillis(800), () -> {
            timeout.apply();
            return null;
        });
        ArgumentCaptor<Duration> applied = ArgumentCaptor.forClass(Duration.class);
        verify(statementTimeout, times(2)).apply(applied.capture());
        assertThat(applied.getAllValues().get(1)).isPositive().isLessThanOrEqualTo(Duration.ofMillis(800));
    }

    @Test
    void prazoEsgotadoLancaSemAplicar() {
        assertThatThrownBy(() -> ReadDeadline.within(Duration.ofMillis(1), () -> {
            long until = System.nanoTime() + Duration.ofMillis(5).toNanos();
            while (System.nanoTime() < until) {
                Thread.onSpinWait();
            }
            timeout.apply();
            return null;
        })).isInstanceOf(TemporarilyUnavailableException.class)
                .extracting("code").isEqualTo("creditor_portal.read_deadline");
        verify(statementTimeout, never()).apply(any());
    }
}
