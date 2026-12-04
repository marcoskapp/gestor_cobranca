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
}
