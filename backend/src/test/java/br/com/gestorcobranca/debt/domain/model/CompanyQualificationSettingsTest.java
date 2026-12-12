package br.com.gestorcobranca.debt.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Disponibilidade do resumo guardado como critério (decisão 2059; debt.md §17.4). */
class CompanyQualificationSettingsTest {

    static final Instant T0 = Instant.parse("2026-12-10T03:00:00Z");

    @Test
    void onlyAReconciliationStartedAfterTheLegalBasisMakesTheSummaryAvailable() {
        CompanyQualificationSettings settings = new CompanyQualificationSettings();
        assertThat(settings.markStatesReconciled(T0, T0.plusSeconds(60))).isFalse();

        settings.registerLegalBasis("CREDIT_PROTECTION", null, T0.plusSeconds(30), UUID.randomUUID());
        // base registrada durante a conferência: os lotes já conferidos são de antes do registro
        assertThat(settings.markStatesReconciled(T0, T0.plusSeconds(60))).isFalse();
        assertThat(settings.statesAvailable()).isFalse();

        Instant nextDay = T0.plusSeconds(86_400);
        assertThat(settings.markStatesReconciled(nextDay, nextDay.plusSeconds(60))).isTrue();
        assertThat(settings.statesAvailable()).isTrue();
        assertThat(settings.markStatesReconciled(nextDay, nextDay.plusSeconds(120))).isFalse();

        settings.clearLegalBasis();
        assertThat(settings.statesAvailable()).isFalse();
    }
}
