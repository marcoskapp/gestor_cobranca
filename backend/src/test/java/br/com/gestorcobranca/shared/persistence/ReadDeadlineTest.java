package br.com.gestorcobranca.shared.persistence;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Prazo total de uma leitura composta na thread corrente (decisão 2022). */
class ReadDeadlineTest {

    @Test
    void foraDeEscopoNaoHaPrazo() {
        assertThat(ReadDeadline.remaining()).isEmpty();
    }

    @Test
    void dentroDoEscopoRestaNoMaximoOOrcamento() {
        Duration left = ReadDeadline.within(Duration.ofSeconds(4), () -> ReadDeadline.remaining().orElseThrow());
        assertThat(left).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(4));
        assertThat(ReadDeadline.remaining()).isEmpty();
    }

    @Test
    void aninhadoValeOMaisCurtoERestauraOAnterior() {
        ReadDeadline.within(Duration.ofSeconds(4), () -> {
            // interno mais curto: vale o interno
            Duration inner = ReadDeadline.within(Duration.ofMillis(500), () -> ReadDeadline.remaining().orElseThrow());
            assertThat(inner).isLessThanOrEqualTo(Duration.ofMillis(500));
            // interno mais longo não estica o prazo de fora
            Duration longer = ReadDeadline.within(Duration.ofSeconds(60), () -> ReadDeadline.remaining().orElseThrow());
            assertThat(longer).isLessThanOrEqualTo(Duration.ofSeconds(4));
            // ao sair, volta o prazo de fora (mais que o interno de 500 ms)
            assertThat(ReadDeadline.remaining().orElseThrow()).isGreaterThan(Duration.ofSeconds(3));
            return null;
        });
        assertThat(ReadDeadline.remaining()).isEmpty();
    }

    @Test
    void excecaoRestauraOPrazoAnterior() {
        assertThatThrownBy(() -> ReadDeadline.within(Duration.ofSeconds(1), () -> {
            throw new IllegalStateException("falha da fonte");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(ReadDeadline.remaining()).isEmpty();

        ReadDeadline.within(Duration.ofSeconds(4), () -> {
            assertThatThrownBy(() -> ReadDeadline.within(Duration.ofMillis(100), () -> {
                throw new IllegalStateException("falha da fonte");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(ReadDeadline.remaining().orElseThrow()).isGreaterThan(Duration.ofSeconds(3));
            return null;
        });
    }

    @Test
    void prazoZeroNegativoOuNuloERecusado() {
        assertThatThrownBy(() -> ReadDeadline.within(Duration.ZERO, () -> null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReadDeadline.within(Duration.ofMillis(-1), () -> null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReadDeadline.within(null, () -> null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ReadDeadline.remaining()).isEmpty();
    }
}
