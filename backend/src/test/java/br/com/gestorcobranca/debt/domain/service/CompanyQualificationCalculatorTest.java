package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.debt.domain.model.CompanySpecialStatus;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryFacts;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.RegistryContext;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.model.VerificationSource;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.Reason;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.Status;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.Summary;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static br.com.gestorcobranca.debt.domain.model.VerificationKind.*;
import static br.com.gestorcobranca.debt.domain.model.VerificationResult.*;
import static br.com.gestorcobranca.debt.domain.model.VerificationSource.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Critério de qualificação da empresa (docs/negocio/qualificacao-devedor-pj.md §4, decisão 1765). */
class CompanyQualificationCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final UUID DEBTOR = UUID.randomUUID();
    private static final UUID LOAD = UUID.randomUUID();

    private static CompanyVerification v(VerificationKind kind, VerificationSource source, VerificationResult result,
                                         LocalDate on) {
        return new CompanyVerification(DEBTOR, kind, source, result, on, null, null, null, TODAY);
    }

    private static CompanyVerification v(VerificationKind kind, VerificationSource source, VerificationResult result) {
        return v(kind, source, result, TODAY);
    }

    @Test
    void withoutVerificationsIsNotVerified() {
        assertThat(CompanyQualificationCalculator.summarize(List.of(), false, TODAY))
                .isEqualTo(new Summary(Status.NOT_VERIFIED, List.of(), false));
    }

    @Test
    void activeRegistrationWithMatchingAddressOrPhoneIsVerified() {
        Summary s = CompanyQualificationCalculator.summarize(List.of(
                v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE),
                v(PHONE, GOOGLE_BUSINESS_PROFILE, MATCHES),
                v(ADDRESS, COMPANY_WEBSITE, DIVERGES)), false, TODAY);
        assertThat(s.status()).isEqualTo(Status.VERIFIED);
        assertThat(s.reasons()).containsExactly(Reason.REGISTRATION_ACTIVE, Reason.PHONE_MATCHES);
    }

    @Test
    void divergenceAndNotFoundAreNotAlerts() {
        Summary s = CompanyQualificationCalculator.summarize(List.of(
                v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE),
                v(ADDRESS, RECEITA_FEDERAL, DIVERGES),
                v(COMMERCIAL_PRESENCE, GOOGLE_BUSINESS_PROFILE, NOT_FOUND)), false, TODAY);
        assertThat(s.status()).isEqualTo(Status.PARTIAL);
    }

    @Test
    void inactiveRegistrationInsolvencyAndPermanentlyClosedAreAlerts() {
        Summary s = CompanyQualificationCalculator.summarize(List.of(
                v(REGISTRATION_STATUS, RECEITA_FEDERAL, UNFIT),
                v(PHONE, COMPANY_WEBSITE, MATCHES),
                v(COMMERCIAL_PRESENCE, GOOGLE_BUSINESS_PROFILE, PERMANENTLY_CLOSED)), true, TODAY);
        assertThat(s.status()).isEqualTo(Status.ALERT);
        assertThat(s.reasons()).containsExactly(Reason.REGISTRATION_UNFIT, Reason.INSOLVENCY_ACTIVE,
                Reason.PERMANENTLY_CLOSED);
        // insolvência sozinha já é alerta, mesmo sem verificação
        assertThat(CompanyQualificationCalculator.summarize(List.of(), true, TODAY).status()).isEqualTo(Status.ALERT);
    }

    @Test
    void theMostRecentVerificationOfEachKindWins() {
        Summary s = CompanyQualificationCalculator.summarize(List.of(
                v(REGISTRATION_STATUS, RECEITA_FEDERAL, CLOSED, TODAY.minusDays(30)),
                v(REGISTRATION_STATUS, COMMERCIAL_REGISTRY, ACTIVE, TODAY.minusDays(2)),
                v(ADDRESS, RECEITA_FEDERAL, MATCHES, TODAY.minusDays(2))), false, TODAY);
        assertThat(s.status()).isEqualTo(Status.VERIFIED);
    }

    @Test
    void verificationOlderThan180DaysMarksTheSummaryStale() {
        CompanyVerification old = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, TODAY.minusDays(100));
        LocalDate later = TODAY.plusDays(100);
        assertThat(CompanyQualificationCalculator.summarize(List.of(old), false, TODAY).stale()).isFalse();
        assertThat(CompanyQualificationCalculator.summarize(List.of(old), false, later).stale()).isTrue();
        assertThat(CompanyQualificationCalculator.isStale(old, later)).isTrue();
    }

    @Test
    void onlyValidCombinationsAndDatesAreAccepted() {
        assertThatThrownBy(() -> v(REGISTRATION_STATUS, GOOGLE_BUSINESS_PROFILE, ACTIVE))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.invalid_combination");
        assertThatThrownBy(() -> v(ADDRESS, RECEITA_FEDERAL, ACTIVE))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.invalid_combination");
        assertThatThrownBy(() -> v(REPUTATION, RECLAME_AQUI, RECORDED))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.reputation_required");
        assertThatThrownBy(() -> new CompanyVerification(DEBTOR, PHONE, RECEITA_FEDERAL, MATCHES, TODAY,
                BigDecimal.ONE, 3, null, TODAY)).isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.reputation_not_applicable");
        assertThatThrownBy(() -> new CompanyVerification(DEBTOR, REPUTATION, RECLAME_AQUI, RECORDED, TODAY,
                new BigDecimal("7.25"), 3, null, TODAY)).isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.reputation_score_invalid");
        assertThat(new CompanyVerification(DEBTOR, REPUTATION, RECLAME_AQUI, RECORDED, TODAY,
                new BigDecimal("7.5"), 12, "  ", TODAY).getNote()).isNull();
        assertThatThrownBy(() -> v(PHONE, RECEITA_FEDERAL, MATCHES, TODAY.plusDays(1)))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.verified_on_invalid");
        assertThatThrownBy(() -> v(PHONE, RECEITA_FEDERAL, MATCHES, TODAY.minusDays(181)))
                .isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.verified_on_invalid");
        assertThatThrownBy(() -> new CompanyVerification(DEBTOR, PHONE, RECEITA_FEDERAL, MATCHES, TODAY, null, null,
                "x".repeat(281), TODAY)).isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("company_qualification.note_too_long");
    }

    // ------------------------------------------------------------------ F2.2: automática, precedência e pessoa natural

    private static CompanyVerification auto(VerificationResult result, YearMonth month, boolean naturalPerson) {
        return CompanyVerification.automatic(DEBTOR, new RegistryFacts(result, null, null, null,
                naturalPerson ? 2135 : 2062, naturalPerson, null, null, month, LOAD), TODAY);
    }

    @Test
    void storedKeepsTheValidityDayTheRegistrationThatCountsAndTheRegistryInputs() {
        // F2.3c-1 (ADR 0021): o aviso vale do dia seguinte aos 180 dias da verificação mais antiga usada
        CompanyVerification old = v(ADDRESS, COMPANY_WEBSITE, MATCHES, TODAY.minusDays(10));
        CompanyVerification registration = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, TODAY.minusDays(2));
        var stored = CompanyQualificationCalculator.stored(List.of(old, registration), false, RegistryContext.NONE, TODAY);
        assertThat(stored.summary().status()).isEqualTo(Status.VERIFIED);
        assertThat(stored.staleFrom()).isEqualTo(TODAY.minusDays(10).plusDays(181));
        assertThat(stored.registrationResult()).isEqualTo(ACTIVE);
        assertThat(stored.registrySnapshot()).isNull();
        assertThat(stored.registryLoadId()).isNull();
        // o dia anterior ainda não venceu; o dia indicado, sim (mesma regra do summarize)
        LocalDate dayBefore = stored.staleFrom().minusDays(1);
        assertThat(CompanyQualificationCalculator.summarize(List.of(old, registration), false, dayBefore).stale())
                .isFalse();
        assertThat(CompanyQualificationCalculator.summarize(List.of(old, registration), false, stored.staleFrom())
                .stale()).isTrue();

        // divergência: vale a situação da Receita do mês ativo, que também conta no resumo
        CompanyVerification automatic = auto(UNFIT, YearMonth.of(2026, 12), false);
        CompanyVerification manualToday = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, TODAY);
        var divergent = CompanyQualificationCalculator.stored(List.of(automatic, manualToday), false,
                new RegistryContext(automatic, LocalDate.of(2026, 12, 1)), TODAY);
        assertThat(divergent.summary().divergent()).isTrue();
        assertThat(divergent.summary().status()).isEqualTo(Status.ALERT);
        assertThat(divergent.registrationResult()).isEqualTo(UNFIT);
        assertThat(divergent.registrySnapshot()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(divergent.registryLoadId()).isEqualTo(LOAD);

        // sem verificação: nada vence
        assertThat(CompanyQualificationCalculator.stored(List.of(), true, RegistryContext.NONE, TODAY).staleFrom())
                .isNull();
    }

    @Test
    void storedOfANaturalPersonIgnoresTheOtherChecksInTheValidity() {
        CompanyVerification automatic = auto(ACTIVE, YearMonth.of(2026, 12), true);
        CompanyVerification oldAddress = v(ADDRESS, COMPANY_WEBSITE, MATCHES, TODAY.minusDays(170));
        var stored = CompanyQualificationCalculator.stored(List.of(automatic, oldAddress), false,
                new RegistryContext(automatic, LocalDate.of(2026, 12, 1)), TODAY);
        assertThat(stored.summary().naturalPerson()).isTrue();
        assertThat(stored.summary().status()).isEqualTo(Status.PARTIAL);
        assertThat(stored.staleFrom()).isEqualTo(LocalDate.of(2026, 12, 1).plusDays(181));
    }

    @Test
    void onTheSameDateTheManualWinsOverTheAutomatic() {
        CompanyVerification automatic = auto(CLOSED, YearMonth.of(2026, 12), false);
        CompanyVerification manual = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, LocalDate.of(2026, 12, 1));
        assertThat(CompanyQualificationCalculator.latestByKind(List.of(automatic, manual)).get(REGISTRATION_STATUS))
                .isSameAs(manual);
        assertThat(CompanyQualificationCalculator.latestByKind(List.of(manual, automatic)).get(REGISTRATION_STATUS))
                .isSameAs(manual);
    }

    @Test
    void theAutomaticOfALaterMonthWinsOverAnOlderManual() {
        CompanyVerification manual = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, LocalDate.of(2026, 11, 15));
        CompanyVerification automatic = auto(CLOSED, YearMonth.of(2026, 12), false);
        Summary s = CompanyQualificationCalculator.summarize(List.of(manual, automatic), false,
                new RegistryContext(automatic, LocalDate.of(2026, 12, 1)), TODAY);
        assertThat(s.status()).isEqualTo(Status.ALERT);
        assertThat(s.reasons()).containsExactly(Reason.REGISTRATION_CLOSED);
        assertThat(s.divergent()).isFalse();
    }

    @Test
    void aNewerManualActiveAgainstTheReceitaOfTheMonthIsDivergentAndKeepsTheAlert() {
        // decisão do responsável de 05/12/2026 (SEG-20261204-59): a baixa da Receita não fica escondida
        CompanyVerification automatic = auto(UNFIT, YearMonth.of(2026, 12), false);
        CompanyVerification manual = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, LocalDate.of(2026, 12, 2));
        Summary s = CompanyQualificationCalculator.summarize(List.of(manual, v(PHONE, COMPANY_WEBSITE, MATCHES)),
                false, new RegistryContext(automatic, LocalDate.of(2026, 12, 1)), TODAY);
        assertThat(s.status()).isEqualTo(Status.ALERT);
        assertThat(s.divergent()).isTrue();
        assertThat(s.reasons()).containsExactly(Reason.REGISTRATION_UNFIT, Reason.REGISTRATION_DIVERGENT);
    }

    @Test
    void anAutomaticOfAnOlderMonthIsNotDivergence() {
        CompanyVerification automatic = auto(UNFIT, YearMonth.of(2026, 11), false);
        CompanyVerification manual = v(REGISTRATION_STATUS, RECEITA_FEDERAL, ACTIVE, LocalDate.of(2026, 12, 2));
        Summary s = CompanyQualificationCalculator.summarize(List.of(manual), false,
                new RegistryContext(automatic, LocalDate.of(2026, 12, 1)), TODAY);
        assertThat(s.divergent()).isFalse();
        assertThat(s.status()).isEqualTo(Status.PARTIAL);
    }

    @Test
    void naturalPersonCountsOnlyTheRegistrationAndNeverIsVerified() {
        CompanyVerification automatic = auto(ACTIVE, YearMonth.of(2026, 12), true);
        Summary s = CompanyQualificationCalculator.summarize(List.of(automatic,
                        v(PHONE, COMPANY_WEBSITE, MATCHES), v(COMMERCIAL_PRESENCE, GOOGLE_BUSINESS_PROFILE, PERMANENTLY_CLOSED)),
                false, new RegistryContext(automatic, LocalDate.of(2026, 12, 1)), TODAY);
        assertThat(s.status()).isEqualTo(Status.PARTIAL);
        assertThat(s.naturalPerson()).isTrue();
        assertThat(s.reasons()).containsExactly(Reason.REGISTRATION_ACTIVE);
    }

    @Test
    void theAutomaticCarriesOnlyTheMinimumForNaturalPerson() {
        assertThatThrownBy(() -> CompanyVerification.automatic(DEBTOR, new RegistryFacts(ACTIVE, null,
                CompanySpecialStatus.JUDICIAL_RECOVERY, LocalDate.of(2026, 1, 1), 2135, true, null, null,
                YearMonth.of(2026, 12), LOAD), TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> CompanyVerification.automatic(DEBTOR, new RegistryFacts(NOT_FOUND, null, null, null,
                2062, false, null, null, YearMonth.of(2026, 12), LOAD), TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> auto(ACTIVE, YearMonth.of(2027, 1), false)).isInstanceOf(BusinessRuleException.class);
    }
}
