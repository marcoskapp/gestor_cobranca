package br.com.gestorcobranca.creditorrequest.domain.service;

import java.util.Optional;

/**
 * Tetos diários da suspensão imediata pelo credor (Portal 3, decisão 1937; SEG-20261205-68), contados no banco sob a
 * trava do credor, no fuso do negócio: {@value #PER_PERSON} por pessoa e {@value #PER_CREDITOR} por credor por dia
 * (título e caso juntos). Uma conta comprometida não suspende a carteira título a título.
 */
public final class InstructionLimits {

    public static final int PER_PERSON = 10;
    public static final int PER_CREDITOR = 30;

    private InstructionLimits() {
    }

    /**
     * @param target title ou case (vai na métrica e no evento da recusa)
     * @return qual teto recusou ({@code title_suspensions} ou {@code case_suspensions}) ou vazio
     */
    public static Optional<String> exceeded(long personToday, long creditorToday, String target) {
        if (personToday >= PER_PERSON || creditorToday >= PER_CREDITOR) {
            return Optional.of(target + "_suspensions");
        }
        return Optional.empty();
    }
}
