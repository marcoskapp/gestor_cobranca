package br.com.gestorcobranca.companyregistry.domain.service;

import br.com.gestorcobranca.companyregistry.domain.model.LoadCounts;

import java.util.Optional;

/**
 * Validação de plausibilidade antes da troca de mês ({@code docs/tecnico/desenho/companyregistry.md} §6). A Receita
 * não publica hash nem assinatura (R-14): uma base truncada, corrompida ou fora do padrão não é ativada e a anterior
 * continua valendo.
 */
public final class PlausibilityRules {

    /** Sem mês ativo para comparar (primeira carga): mínimo absoluto de estabelecimentos da base real. */
    public static final long FIRST_LOAD_MINIMUM = 40_000_000L;

    private PlausibilityRules() {
    }

    /** Critério que recusou o mês, em código fechado. */
    public enum Failure {
        TOO_FEW_ROWS, TOO_MANY_ROWS, TOO_MANY_REJECTED, ACTIVE_SHARE, WITHOUT_NATURE
    }

    /**
     * @param previousLoaded   linhas do mês ativo, ou vazio na primeira carga
     * @param firstLoadMinimum mínimo da primeira carga ({@link #FIRST_LOAD_MINIMUM}; menor só na fonte fictícia do
     *                         sandbox e dos testes)
     */
    public static Optional<Failure> check(LoadCounts counts, Optional<Long> previousLoaded, long firstLoadMinimum) {
        if (previousLoaded.isPresent()) {
            long previous = previousLoaded.get();
            if (counts.loaded() * 100 < previous * 97) {
                return Optional.of(Failure.TOO_FEW_ROWS);
            }
            if (counts.loaded() * 100 > previous * 110) {
                return Optional.of(Failure.TOO_MANY_ROWS);
            }
        } else if (counts.loaded() < firstLoadMinimum) {
            return Optional.of(Failure.TOO_FEW_ROWS);
        }
        if (counts.rejected() * 1000 > counts.read()) {
            return Optional.of(Failure.TOO_MANY_REJECTED);
        }
        if (counts.active() * 100 < counts.loaded() * 25 || counts.active() * 100 > counts.loaded() * 60) {
            return Optional.of(Failure.ACTIVE_SHARE);
        }
        if (counts.withoutNature() * 1000 > counts.loaded()) {
            return Optional.of(Failure.WITHOUT_NATURE);
        }
        return Optional.empty();
    }
}
