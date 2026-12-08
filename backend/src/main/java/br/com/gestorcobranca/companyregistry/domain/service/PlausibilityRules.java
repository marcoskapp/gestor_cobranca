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
     * Limites duros da liberação de um mês recusado pela plataforma (decisão 1969; SEG-20261207-14): nem a liberação
     * passa deles — fora deles só uma nova tentativa resolve. Constantes do domínio de propósito: um limite
     * configurável deixaria de ser duro.
     *
     * @return o critério que impede a liberação, se houver
     */
    public static Optional<Failure> releaseLimit(LoadCounts counts, Optional<Long> previousLoaded, long firstLoadMinimum) {
        long reference = previousLoaded.orElse(firstLoadMinimum);
        if (counts.loaded() * 100 < reference * RELEASE_MIN_ROWS_PERCENT) {
            return Optional.of(Failure.TOO_FEW_ROWS);
        }
        if (previousLoaded.isPresent() && counts.loaded() * 100 > reference * RELEASE_MAX_ROWS_PERCENT) {
            return Optional.of(Failure.TOO_MANY_ROWS);
        }
        if (counts.rejected() * 100 > counts.read() * RELEASE_MAX_REJECTED_PERCENT) {
            return Optional.of(Failure.TOO_MANY_REJECTED);
        }
        if (counts.active() * 100 < counts.loaded() * RELEASE_MIN_ACTIVE_PERCENT
                || counts.active() * 100 > counts.loaded() * RELEASE_MAX_ACTIVE_PERCENT) {
            return Optional.of(Failure.ACTIVE_SHARE);
        }
        if (counts.withoutNature() * 100 > counts.loaded() * RELEASE_MAX_WITHOUT_NATURE_PERCENT) {
            return Optional.of(Failure.WITHOUT_NATURE);
        }
        return Optional.empty();
    }

    /** Liberação: ao menos 85% das linhas do mês ativo (ou do mínimo da primeira carga). */
    public static final int RELEASE_MIN_ROWS_PERCENT = 85;
    /** Liberação: no máximo 115% das linhas do mês ativo. */
    public static final int RELEASE_MAX_ROWS_PERCENT = 115;
    /** Liberação: estabelecimentos ativos entre 15% e 75% dos carregados. */
    public static final int RELEASE_MIN_ACTIVE_PERCENT = 15;
    public static final int RELEASE_MAX_ACTIVE_PERCENT = 75;
    /** Liberação: no máximo 1% de linhas recusadas pelo layout e 1% sem natureza jurídica. */
    public static final int RELEASE_MAX_REJECTED_PERCENT = 1;
    public static final int RELEASE_MAX_WITHOUT_NATURE_PERCENT = 1;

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
