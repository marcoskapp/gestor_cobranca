package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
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
}
