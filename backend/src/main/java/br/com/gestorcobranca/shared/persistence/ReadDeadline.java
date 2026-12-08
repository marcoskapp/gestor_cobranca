package br.com.gestorcobranca.shared.persistence;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Prazo total de uma leitura composta (ex.: a linha do tempo da ficha "Devedor", decisão 2022), na thread corrente.
 * {@link #within} abre o escopo e, no fim, restaura o prazo anterior (escopos aninhados valem pelo mais curto); as
 * portas que chamam {@link CreditorPortalReadTimeout#apply()} usam o que resta como teto do {@code statement_timeout}.
 * Fora de um escopo não há prazo. Só a thread que abriu o escopo o enxerga (leituras síncronas).
 * <p>
 * O prazo limita o tempo <b>no banco</b> (o {@code statement_timeout} de cada comando) e impede começar uma fonte com o
 * prazo esgotado; a espera por uma conexão do pool, antes do primeiro comando da fonte, fica fora dele (vale o
 * {@code connection-timeout} do pool). Com o pool saturado, a página pode passar do prazo por esse tempo.
 */
public final class ReadDeadline {

    /** Instante limite em {@link System#nanoTime()}; nulo fora de escopo. */
    private static final ThreadLocal<Long> DEADLINE = new ThreadLocal<>();

    private ReadDeadline() {
    }

    /** Roda {@code work} com o prazo {@code budget} a partir de agora (ou o anterior, se for mais curto). */
    public static <T> T within(Duration budget, Supplier<T> work) {
        if (budget == null || budget.isNegative() || budget.isZero()) {
            throw new IllegalArgumentException("Prazo da leitura precisa ser positivo");
        }
        Long previous = DEADLINE.get();
        long deadline = System.nanoTime() + budget.toNanos();
        DEADLINE.set(previous != null && previous - deadline < 0 ? previous : deadline);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                DEADLINE.remove();
            } else {
                DEADLINE.set(previous);
            }
        }
    }

    /** O que resta do prazo (zero ou negativo = esgotado); vazio fora de escopo. */
    public static Optional<Duration> remaining() {
        Long deadline = DEADLINE.get();
        return deadline == null ? Optional.empty() : Optional.of(Duration.ofNanos(deadline - System.nanoTime()));
    }
}
