package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.in.RegistrySnapshot;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RecordVerificationCommand;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RegistryCheckView;
import br.com.gestorcobranca.debt.application.port.out.RegistryCheckUsage;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryFacts;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationState;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.PersonType;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryAlertRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.CurrentActor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SEG-20261202-21/22: o registro trava o devedor (exclusiva, com releitura) antes de conferir a anonimização e de
 * contar o teto diário — sem a trava, a anonimização simultânea ou um registro paralelo passariam.
 */
class CompanyQualificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T15:00:00Z");

    private final CompanyVerificationRepository verifications = mock(CompanyVerificationRepository.class);
    private final CompanyQualificationSettingsRepository settings = mock(CompanyQualificationSettingsRepository.class);
    private final DebtorRepository debtors = mock(DebtorRepository.class);
    private final DebtorVisibility visibility = mock(DebtorVisibility.class);
    private final Debtor debtor = mock(Debtor.class);
    private final UUID debtorId = UUID.randomUUID();
    private final CompanyRegistryLookup registry = mock(CompanyRegistryLookup.class);
    private final RegistryCheckUsage usage = mock(RegistryCheckUsage.class);
    private final AuditTrail auditTrail = mock(AuditTrail.class);
    private final AccessLogger accessLogger = mock(AccessLogger.class);
    private final CurrentActor currentActor = mock(CurrentActor.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final CompanyRegistryCheckJob registryChecks = mock(CompanyRegistryCheckJob.class);
    private final CompanyQualificationStates states = states();
    private final CompanyQualificationService service = new CompanyQualificationService(verifications, settings,
            debtors, mock(InsolvencyUseCases.class), visibility, currentActor, auditTrail,
            accessLogger, mock(BusinessEventLogger.class), meters, Clock.fixed(NOW, ZoneOffset.UTC),
            registry, new CompanyRegistryVerifier(verifications, auditTrail, meters, registry,
                    mock(CompanyRegistryAlerts.class), new RegistryScopes(registry), states), usage,
            mock(CompanyRegistryAlertRepository.class), registryChecks, states);

    /** Estado guardado simulado: o recálculo é coberto pelo CompanyQualificationStateIT. */
    private static CompanyQualificationStates states() {
        CompanyQualificationStates states = mock(CompanyQualificationStates.class);
        CompanyQualificationState state = new CompanyQualificationState(java.util.UUID.randomUUID());
        state.apply(new CompanyQualificationCalculator.Stored(new CompanyQualificationCalculator.Summary(
                CompanyQualificationCalculator.Status.PARTIAL, java.util.List.of(), false), false, null, null, null,
                null), NOW);
        org.mockito.Mockito.when(states.recompute(any(), any(), any())).thenReturn(java.util.Optional.of(state));
        return states;
    }
    private static final Document CNPJ = Document.parse("11222333000181");
    private static final YearMonth MONTH = YearMonth.of(2026, 11);
    private static final UUID LOAD = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(visibility.requireVisible(debtorId)).thenReturn(debtor);
        when(debtor.getId()).thenReturn(debtorId);
        when(debtor.getPersonType()).thenReturn(PersonType.COMPANY);
        CompanyQualificationSettings enabled = new CompanyQualificationSettings();
        enabled.registerLegalBasis(CompanyQualificationSettings.CREDIT_PROTECTION, null, NOW, UUID.randomUUID());
        when(settings.findCurrent()).thenReturn(Optional.of(enabled));
        when(verifications.save(any())).thenAnswer(i -> i.getArgument(0));
        when(currentActor.get()).thenReturn(new Actor(Actor.ActorType.USER, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "OPERADOR", java.util.Set.of(), CreditorScope.ALL));
    }

    private RecordVerificationCommand command() {
        return new RecordVerificationCommand(debtorId, "PHONE", "COMPANY_WEBSITE", "MATCHES",
                LocalDate.of(2026, 12, 2), null, null, null);
    }

    @Test
    void anonymizationSeenOnlyAfterTheLockIsRefused() {
        // a releitura sob a trava revela a anonimização confirmada por outra transação
        AtomicBoolean anonymized = new AtomicBoolean(false);
        when(debtor.isAnonymized()).thenAnswer(i -> anonymized.get());
        doAnswer(i -> {
            anonymized.set(true);
            return null;
        }).when(debtors).refreshForUpdate(debtor);

        assertThatThrownBy(() -> service.record(command())).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("company_qualification.debtor_anonymized");
        verify(verifications, never()).save(any());
    }

    @Test
    void theDailyLimitIsCountedUnderTheLock() {
        when(verifications.countByDebtorIdAndCreatedAtAfter(eq(debtorId), any())).thenReturn(19L);
        assertThat(service.record(command()).kind()).isEqualTo("PHONE");
        InOrder order = inOrder(debtors, verifications);
        order.verify(debtors).refreshForUpdate(debtor);
        order.verify(verifications).countByDebtorIdAndCreatedAtAfter(eq(debtorId), any());
        order.verify(verifications).save(any());

        when(verifications.countByDebtorIdAndCreatedAtAfter(eq(debtorId), any())).thenReturn(20L);
        assertThatThrownBy(() -> service.record(command())).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("company_qualification.daily_limit");
    }

    // ------------------------------------------------------------------ consulta à base do CNPJ (F2.2)

    private void baseActive() {
        when(registry.currentSnapshot()).thenReturn(Optional.of(new RegistrySnapshot(MONTH, NOW, LOAD)));
        when(debtor.document()).thenReturn(Optional.of(CNPJ));
        when(usage.increment(any(), any(), any())).thenReturn(new RegistryCheckUsage.Usage(1, 1, 1));
    }

    private static CompanyRegistration registration(CompanyRegistration.Status status, boolean naturalPerson) {
        return new CompanyRegistration(CNPJ, status, LocalDate.of(2020, 1, 15), null, null, null,
                naturalPerson ? 2135 : 2062, naturalPerson, naturalPerson ? null : LocalDate.of(2010, 3, 1),
                naturalPerson ? null : 4711302, MONTH, LOAD);
    }

    @Test
    void theRegistryCheckRecordsTheAutomaticVerificationOfTheMonth() {
        baseActive();
        when(registry.find(anyCollection())).thenReturn(Map.of(CNPJ, registration(CompanyRegistration.Status.CLOSED, false)));

        RegistryCheckView view = service.checkRegistry(debtorId);

        assertThat(view.outcome()).isEqualTo("FOUND");
        assertThat(view.referenceMonth()).isEqualTo("2026-11");
        assertThat(view.verification().result()).isEqualTo("CLOSED");
        assertThat(view.verification().origin()).isEqualTo("AUTOMATIC");
        assertThat(view.verification().verifiedOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        InOrder order = inOrder(debtors, usage, registry, verifications);
        order.verify(debtors).refreshForUpdate(debtor);
        order.verify(usage).increment(any(), any(), any());
        order.verify(registry).find(anyCollection());
        order.verify(verifications).save(any());
    }

    @Test
    void aSecondCheckInTheSameMonthReturnsTheExistingOneWithoutLookingUp() {
        baseActive();
        CompanyVerification existing = CompanyVerification.automatic(debtorId, new RegistryFacts(
                VerificationResult.ACTIVE, null, null, null, 2062, false, null, null, MONTH, LOAD), LocalDate.of(2026, 12, 2));
        when(verifications.findAutomatic(debtorId, LOAD)).thenReturn(Optional.of(existing));

        assertThat(service.checkRegistry(debtorId).outcome()).isEqualTo("ALREADY_VERIFIED");
        // a resposta mostra a situação: acesso registrado mesmo sem consulta nova (SEG-20261205-03)
        verify(accessLogger).log(any());
        verify(registry, never()).find(anyCollection());
        verify(usage, never()).increment(any(), any(), any());
        verify(verifications, never()).save(any());
    }

    @Test
    void notFoundIsAuditedButNeverBecomesASituation() {
        baseActive();
        when(registry.find(anyCollection())).thenReturn(Map.of());

        assertThat(service.checkRegistry(debtorId).outcome()).isEqualTo("NOT_FOUND");
        verify(verifications, never()).save(any());
        verify(auditTrail).record(any());
    }

    @Test
    void theRegistryCheckLimitRefusesBeforeLookingUp() {
        baseActive();
        when(usage.increment(any(), any(), any())).thenReturn(new RegistryCheckUsage.Usage(
                CompanyQualificationService.REGISTRY_CHECKS_PER_MINUTE + 1, 31, 31));

        assertThatThrownBy(() -> service.checkRegistry(debtorId)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("company_qualification.registry_check_limit");
        verify(registry, never()).find(anyCollection());
    }

    @Test
    void anonymizationSeenAfterTheLockStopsTheRegistryCheck() {
        baseActive();
        AtomicBoolean anonymized = new AtomicBoolean(false);
        when(debtor.isAnonymized()).thenAnswer(i -> anonymized.get());
        doAnswer(i -> {
            anonymized.set(true);
            return null;
        }).when(debtors).refreshForUpdate(debtor);

        assertThatThrownBy(() -> service.checkRegistry(debtorId)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("company_qualification.debtor_anonymized");
        verify(registry, never()).find(anyCollection());
    }

    @Test
    void withoutAnActiveBaseTheCheckIsRefused() {
        when(registry.currentSnapshot()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.checkRegistry(debtorId)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("company_qualification.registry_unavailable");
    }

    @Test
    void naturalPersonConfirmedErasesManualPersonalVerificationsAndRefusesNewOnes() {
        baseActive();
        when(registry.find(anyCollection())).thenReturn(Map.of(CNPJ, registration(CompanyRegistration.Status.ACTIVE, true)));
        when(verifications.deleteManualNonRegistration(debtorId)).thenReturn(2L);

        service.checkRegistry(debtorId);
        verify(verifications).deleteManualNonRegistration(debtorId);

        CompanyVerification natural = CompanyVerification.automatic(debtorId, new RegistryFacts(
                VerificationResult.ACTIVE, null, null, null, 2135, true, null, null, MONTH, LOAD), LocalDate.of(2026, 12, 2));
        when(verifications.findLatestAutomatic(eq(debtorId), any())).thenReturn(Optional.of(natural));
        assertThatThrownBy(() -> service.record(command())).isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("company_qualification.natural_person");
    }

    @Test
    void registeringTheLegalBasisRequestsThePortfolioCheck() {
        when(settings.findCurrent()).thenReturn(Optional.empty());

        service.registerLegalBasis(CompanyQualificationSettings.CREDIT_PROTECTION, null);

        verify(registryChecks).request("legal_basis_registered");
    }

    @Test
    void clearingTheLegalBasisDoesNotRequestThePortfolioCheck() {
        service.clearLegalBasis();

        verify(registryChecks, never()).request(any());
    }
}
