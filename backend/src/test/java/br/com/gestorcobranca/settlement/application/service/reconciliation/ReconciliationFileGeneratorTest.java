package br.com.gestorcobranca.settlement.application.service.reconciliation;

import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.persistence.StatementTimeout;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Teto de linhas antes de ler (RS-134, SEG-20261202-14) e arquivo vazio só com cabeçalho e totais. */
class ReconciliationFileGeneratorTest {

    private final ReconciliationMovements movements = mock(ReconciliationMovements.class);
    private final MovementReader reader = mock(MovementReader.class);
    private final StatementTimeout timeout = mock(StatementTimeout.class);
    private final ReconciliationFileGenerator generator = new ReconciliationFileGenerator(movements, reader, timeout,
            10, 1_000_000, Duration.ofSeconds(15), Duration.ofSeconds(60),
            Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC));
    private final UUID creditor = UUID.randomUUID();

    @Test
    void aboveTheRowCeilingIsRefusedWithoutReadingTheMovements() {
        when(movements.countAvailable(eq(creditor), any(), any(), eq(11L))).thenReturn(11L);

        assertThatThrownBy(() -> generator.generate(creditor, "Banco", LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), Instant.now()))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "reconciliation.too_large");
        verify(timeout).apply(Duration.ofSeconds(15));
        verify(movements, never()).availableBatch(any(), any(), any(), any(), anyInt());
    }

    @Test
    void emptyPeriodGivesHeaderAndTotalsOnly() {
        when(movements.countAvailable(eq(creditor), any(), any(), anyLong())).thenReturn(0L);
        when(movements.availableBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of());
        when(reader.complete(any(), any())).thenReturn(List.of());

        ReconciliationFileGenerator.GeneratedFile file = generator.generate(creditor, "Banco",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), Instant.now());

        assertThat(file.rows()).isZero();
        assertThat(file.fileName()).isEqualTo("conciliacao-2026-11-01-a-2026-11-30.csv");
        assertThat(new String(file.content()).lines()).hasSize(6);
        assertThat(file.sha256()).hasSize(64);
    }

    /** Relógio que avança 61 s a cada leitura: toda conferência de prazo já passou dele. */
    private static Clock advancing() {
        return new Clock() {
            private Instant now = Instant.parse("2026-12-02T12:00:00Z");

            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                now = now.plusSeconds(61);
                return now;
            }
        };
    }

    private static ReconciliationMovements.MovementRow row() {
        return new ReconciliationMovements.MovementRow(UUID.randomUUID(), UUID.randomUUID(), "PAYMENT", null,
                LocalDate.of(2026, 11, 2), null, null, UUID.randomUUID(), List.of(), null, null, null, null, null,
                java.math.BigDecimal.TEN, false, null, "AGENCY", null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    /** RC2-02: o prazo só é conferido quando há próximo lote — um lote único que passou do prazo é entregue. */
    @Test
    void singleBatchPastTheDeadlineIsDelivered() {
        ReconciliationFileGenerator slow = new ReconciliationFileGenerator(movements, reader, timeout, 10, 1_000_000,
                Duration.ofSeconds(15), Duration.ofSeconds(60), advancing(), 2);
        when(movements.countAvailable(eq(creditor), any(), any(), anyLong())).thenReturn(1L);
        when(movements.availableBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of(row()));
        when(reader.complete(any(), any())).thenReturn(List.of());

        assertThat(slow.generate(creditor, "Banco", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                Instant.now()).content()).isNotEmpty();
    }

    @Test
    void secondBatchPastTheDeadlineIsRefusedWith503() {
        ReconciliationFileGenerator slow = new ReconciliationFileGenerator(movements, reader, timeout, 10, 1_000_000,
                Duration.ofSeconds(15), Duration.ofSeconds(60), advancing(), 1);
        when(movements.countAvailable(eq(creditor), any(), any(), anyLong())).thenReturn(2L);
        when(movements.availableBatch(any(), any(), any(), any(), anyInt())).thenReturn(List.of(row()), List.of());
        when(reader.complete(any(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> slow.generate(creditor, "Banco", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                Instant.now())).isInstanceOf(br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException.class)
                .hasFieldOrPropertyWithValue("code", "reconciliation.timeout");
    }
}
