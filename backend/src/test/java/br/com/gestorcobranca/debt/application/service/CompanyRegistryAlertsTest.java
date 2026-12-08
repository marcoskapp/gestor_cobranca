package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.CloseReason;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Kind;
import br.com.gestorcobranca.debt.domain.model.CompanySpecialStatus;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryFacts;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryAlertRepository;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Regra de abertura e fechamento dos alertas da Receita (F2.2b; decisões 1772, 1838 e 1840). */
class CompanyRegistryAlertsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final YearMonth MONTH = YearMonth.of(2026, 12);
    private static final UUID LOAD = UUID.randomUUID();
    private static final LocalDate DATE = LocalDate.of(2026, 11, 20);

    private final CompanyRegistryAlertRepository repo = mock(CompanyRegistryAlertRepository.class);
    private final InsolvencyUseCases insolvency = mock(InsolvencyUseCases.class);
    private final AuditTrail auditTrail = mock(AuditTrail.class);
    private final CompanyRegistryAlerts alerts = new CompanyRegistryAlerts(repo, insolvency, auditTrail,
            mock(BusinessEventLogger.class), new SimpleMeterRegistry(),
            Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC));
    private final UUID debtorId = UUID.randomUUID();
    private final List<CompanyRegistryAlert> open = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(repo.findOpenByDebtorId(debtorId)).thenAnswer(i -> List.copyOf(open));
        when(repo.findLastDismissed(any(), any())).thenReturn(Optional.empty());
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private CompanyVerification automatic(VerificationResult result, CompanySpecialStatus special) {
        return CompanyVerification.automatic(debtorId, new RegistryFacts(result, DATE, special,
                special == null ? null : DATE, 2062, false, null, null, MONTH, LOAD), TODAY);
    }

    private List<CompanyRegistryAlert> saved() {
        ArgumentCaptor<CompanyRegistryAlert> captor = ArgumentCaptor.forClass(CompanyRegistryAlert.class);
        verify(repo, org.mockito.Mockito.atLeast(0)).save(captor.capture());
        return captor.getAllValues();
    }

    @Test
    void closedRegistrationOpensAnAlertThatSuggestsReview() {
        alerts.evaluate(automatic(VerificationResult.CLOSED, null), false);
        assertThat(saved()).singleElement().satisfies(a -> {
            assertThat(a.getKind()).isEqualTo(Kind.REGISTRATION);
            assertThat(a.getSituation()).isEqualTo("CLOSED");
            assertThat(a.isBranchOnly()).isFalse();
            assertThat(a.getSourceSnapshot()).isEqualTo(MONTH.atDay(1));
        });
    }

    @Test
    void branchWithActiveHeadquartersIsOnlyAReview() {
        alerts.evaluate(automatic(VerificationResult.UNFIT, null), true);
        assertThat(saved()).singleElement().satisfies(a -> assertThat(a.isBranchOnly()).isTrue());
    }

    @Test
    void activeCompanyOpensNothingAndClosesTheOpenAlert() {
        CompanyRegistryAlert previous = new CompanyRegistryAlert(debtorId, Kind.REGISTRATION, "CLOSED", DATE, false,
                MONTH.minusMonths(1).atDay(1), UUID.randomUUID());
        open.add(previous);
        alerts.evaluate(automatic(VerificationResult.ACTIVE, null), false);
        assertThat(previous.getClosedReason()).isEqualTo(CloseReason.SITUATION_CHANGED);
        assertThat(saved()).containsExactly(previous);
    }

    @Test
    void theSameFactKeepsTheOpenAlert() {
        open.add(new CompanyRegistryAlert(debtorId, Kind.REGISTRATION, "CLOSED", DATE, false,
                MONTH.minusMonths(1).atDay(1), UUID.randomUUID()));
        alerts.evaluate(automatic(VerificationResult.CLOSED, null), false);
        verify(repo, never()).save(any());
    }

    @Test
    void aDismissedFactDoesNotComeBackButANewOneDoes() {
        CompanyRegistryAlert dismissed = new CompanyRegistryAlert(debtorId, Kind.REGISTRATION, "CLOSED", DATE, false,
                MONTH.minusMonths(1).atDay(1), UUID.randomUUID());
        dismissed.dismiss("Credor confirmou que a empresa opera com outro CNPJ", Instant.now(), UUID.randomUUID());
        when(repo.findLastDismissed(debtorId, Kind.REGISTRATION)).thenReturn(Optional.of(dismissed));

        alerts.evaluate(automatic(VerificationResult.CLOSED, null), false);
        verify(repo, never()).save(any());

        // a Receita mudou o fato (outra situação): o alerta volta
        alerts.evaluate(automatic(VerificationResult.UNFIT, null), false);
        assertThat(saved()).singleElement().satisfies(a -> assertThat(a.getSituation()).isEqualTo("UNFIT"));
    }

    @Test
    void judicialRecoveryOpensAnInsolvencyAlertUnlessTheMarkerIsActive() {
        alerts.evaluate(automatic(VerificationResult.ACTIVE, CompanySpecialStatus.JUDICIAL_RECOVERY), true);
        assertThat(saved()).singleElement().satisfies(a -> {
            assertThat(a.getKind()).isEqualTo(Kind.INSOLVENCY);
            assertThat(a.isBranchOnly()).isFalse();
        });

        CompanyRegistryAlert existing = saved().getFirst();
        open.add(existing);
        when(insolvency.isUnderInsolvency(debtorId)).thenReturn(true);
        alerts.evaluate(automatic(VerificationResult.ACTIVE, CompanySpecialStatus.JUDICIAL_RECOVERY), false);
        assertThat(existing.getClosedReason()).isEqualTo(CloseReason.INSOLVENCY_REGISTERED);
    }

    @Test
    void liquidationIsInformativeOnly() {
        alerts.evaluate(automatic(VerificationResult.ACTIVE, CompanySpecialStatus.LIQUIDATION), false);
        verify(repo, never()).save(any());
    }

    @Test
    void sweepClosesDiscardedMonthAndReturnsTheDebtorsToReevaluate() {
        CompanyRegistryAlert discarded = new CompanyRegistryAlert(debtorId, Kind.REGISTRATION, "UNFIT", DATE, false,
                MONTH.atDay(1), UUID.randomUUID());
        when(repo.findOpenAfter(MONTH.minusMonths(1).atDay(1))).thenReturn(List.of(discarded));
        assertThat(alerts.sweep(new RegistryScope(MONTH.minusMonths(1).atDay(1), java.util.Set.of())))
                .containsExactly(debtorId);
        assertThat(discarded.getClosedReason()).isEqualTo(CloseReason.MONTH_DISCARDED);
        verify(repo).findOpenWithoutActiveTitles();
        verify(repo).findOpenInsolvencyUnderMarker();
        verify(repo, never()).findLastDismissed(eq(debtorId), any());
        verify(repo, never()).findOpenFromLoads(any());
    }

    @Test
    void sweepClosesAlertsOfADiscardedLoadEvenWhenTheMonthCameBack() {
        // decisão 1967: a Receita republicou o mês descartado e ele voltou a valer como carga nova
        UUID discardedLoad = UUID.randomUUID();
        CompanyRegistryAlert stale = new CompanyRegistryAlert(debtorId, Kind.REGISTRATION, "UNFIT", DATE, false,
                MONTH.atDay(1), discardedLoad);
        when(repo.findOpenFromLoads(java.util.Set.of(discardedLoad))).thenReturn(List.of(stale));
        when(repo.findDebtorsClosedByLoads(java.util.Set.of(discardedLoad))).thenReturn(List.of());
        assertThat(alerts.sweep(new RegistryScope(MONTH.atDay(1), java.util.Set.of(discardedLoad))))
                .containsExactly(debtorId);
        assertThat(stale.getClosedReason()).isEqualTo(CloseReason.MONTH_DISCARDED);
    }

    @Test
    void aDismissedBranchReviewDoesNotHideTheFullAlertWhenTheHeadquartersStopsBeingActive() {
        // decisão 1884: a dispensa da conferência de filial não cobre o alerta completo
        CompanyRegistryAlert review = new CompanyRegistryAlert(debtorId, Kind.REGISTRATION, "UNFIT", DATE, true,
                MONTH.minusMonths(1).atDay(1), UUID.randomUUID());
        review.dismiss("Credor confirmou que a matriz opera normalmente", Instant.now(), UUID.randomUUID());
        when(repo.findLastDismissed(debtorId, Kind.REGISTRATION)).thenReturn(Optional.of(review));

        alerts.evaluate(automatic(VerificationResult.UNFIT, null), true);
        verify(repo, never()).save(any());

        alerts.evaluate(automatic(VerificationResult.UNFIT, null), false);
        assertThat(saved()).singleElement().satisfies(a -> assertThat(a.isBranchOnly()).isFalse());
    }

    @Test
    void aRetentionBatchPurgesTheNotesOfDismissalsOlderThanTwelveMonths() {
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        when(repo.findIdsWithDismissNoteClosedBefore(Instant.parse("2025-12-07T12:00:00Z"),
                CompanyRegistryAlerts.NOTE_RETENTION_BATCH)).thenReturn(ids);
        when(repo.purgeDismissNotes(any(), any())).thenReturn(2);

        assertThat(alerts.purgeDismissNoteBatch()).isEqualTo(2);
        verify(repo).purgeDismissNotes(eq(ids), eq(Instant.parse("2026-12-07T12:00:00Z")));
        verify(auditTrail, org.mockito.Mockito.times(2)).record(any());
    }

    @Test
    void aRetentionBatchThatPurgesLessThanFoundFails() {
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        when(repo.findIdsWithDismissNoteClosedBefore(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(ids);
        when(repo.purgeDismissNotes(any(), any())).thenReturn(1);

        org.assertj.core.api.Assertions.assertThatThrownBy(alerts::purgeDismissNoteBatch)
                .isInstanceOf(IllegalStateException.class);
        verify(auditTrail, never()).record(any());
    }

    @Test
    void anEmptyRetentionBatchTouchesNothing() {
        when(repo.findIdsWithDismissNoteClosedBefore(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of());

        assertThat(alerts.purgeDismissNoteBatch()).isZero();
        verify(repo, never()).purgeDismissNotes(any(), any());
    }
}
