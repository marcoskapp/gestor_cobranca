package br.com.gestorcobranca.companyregistry.domain.service;

import br.com.gestorcobranca.companyregistry.domain.model.LoadCounts;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static br.com.gestorcobranca.companyregistry.domain.service.PlausibilityRules.Failure.*;
import static org.assertj.core.api.Assertions.assertThat;

class PlausibilityRulesTest {

    private static LoadCounts counts(long loaded, long rejected, long active, long withoutNature) {
        return new LoadCounts(loaded + rejected, rejected, loaded, active, withoutNature);
    }

    @Test
    void acceptsAMonthCloseToThePreviousOne() {
        assertThat(PlausibilityRules.check(counts(70_500_000, 1_000, 25_000_000, 100), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .isEmpty();
    }

    @Test
    void refusesTruncatedOrInflatedBases() {
        assertThat(PlausibilityRules.check(counts(67_000_000, 0, 25_000_000, 0), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(TOO_FEW_ROWS);
        assertThat(PlausibilityRules.check(counts(78_000_000, 0, 25_000_000, 0), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(TOO_MANY_ROWS);
        assertThat(PlausibilityRules.check(counts(1_000_000, 0, 400_000, 0), Optional.empty(), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(TOO_FEW_ROWS);
    }

    @Test
    void refusesMalformedOrImplausibleContent() {
        assertThat(PlausibilityRules.check(counts(70_000_000, 80_000, 25_000_000, 0), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(TOO_MANY_REJECTED);
        assertThat(PlausibilityRules.check(counts(70_000_000, 0, 60_000_000, 0), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(ACTIVE_SHARE);
        assertThat(PlausibilityRules.check(counts(70_000_000, 0, 10_000_000, 0), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(ACTIVE_SHARE);
        assertThat(PlausibilityRules.check(counts(70_000_000, 0, 25_000_000, 80_000), Optional.of(70_000_000L), PlausibilityRules.FIRST_LOAD_MINIMUM))
                .contains(WITHOUT_NATURE);
    }

    @Test
    void releaseHasHardLimitsThatEvenThePlatformCannotPass() {
        Optional<Long> previous = Optional.of(70_000_000L);
        long min = PlausibilityRules.FIRST_LOAD_MINIMUM;
        // recusado pela validação (97%), mas dentro do limite duro: liberável
        assertThat(PlausibilityRules.check(counts(65_000_000, 0, 25_000_000, 0), previous, min)).contains(TOO_FEW_ROWS);
        assertThat(PlausibilityRules.releaseLimit(counts(65_000_000, 0, 25_000_000, 0), previous, min)).isEmpty();
        assertThat(PlausibilityRules.releaseLimit(counts(70_000_000, 0, 50_000_000, 0), previous, min)).isEmpty();
        // fora do limite duro: nem a liberação passa
        assertThat(PlausibilityRules.releaseLimit(counts(59_000_000, 0, 25_000_000, 0), previous, min)).contains(TOO_FEW_ROWS);
        assertThat(PlausibilityRules.releaseLimit(counts(81_000_000, 0, 25_000_000, 0), previous, min)).contains(TOO_MANY_ROWS);
        assertThat(PlausibilityRules.releaseLimit(counts(70_000_000, 0, 9_000_000, 0), previous, min)).contains(ACTIVE_SHARE);
        assertThat(PlausibilityRules.releaseLimit(counts(70_000_000, 0, 56_000_000, 0), previous, min)).contains(ACTIVE_SHARE);
        assertThat(PlausibilityRules.releaseLimit(counts(70_000_000, 800_000, 25_000_000, 0), previous, min))
                .contains(TOO_MANY_REJECTED);
        assertThat(PlausibilityRules.releaseLimit(counts(70_000_000, 0, 25_000_000, 800_000), previous, min))
                .contains(WITHOUT_NATURE);
        // primeira carga: ao menos 85% do mínimo absoluto
        assertThat(PlausibilityRules.releaseLimit(counts(35_000_000, 0, 12_000_000, 0), Optional.empty(), min)).isEmpty();
        assertThat(PlausibilityRules.releaseLimit(counts(30_000_000, 0, 12_000_000, 0), Optional.empty(), min))
                .contains(TOO_FEW_ROWS);
    }
}
