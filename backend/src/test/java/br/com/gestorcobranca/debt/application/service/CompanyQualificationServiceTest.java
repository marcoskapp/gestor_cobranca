package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RecordVerificationCommand;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.PersonType;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.security.CurrentActor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
    private final CompanyQualificationService service = new CompanyQualificationService(verifications, settings,
            debtors, mock(InsolvencyUseCases.class), visibility, mock(CurrentActor.class), mock(AuditTrail.class),
            mock(AccessLogger.class), mock(BusinessEventLogger.class), new SimpleMeterRegistry(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(visibility.requireVisible(debtorId)).thenReturn(debtor);
        when(debtor.getId()).thenReturn(debtorId);
        when(debtor.getPersonType()).thenReturn(PersonType.COMPANY);
        CompanyQualificationSettings enabled = new CompanyQualificationSettings();
        enabled.registerLegalBasis(CompanyQualificationSettings.CREDIT_PROTECTION, null, NOW, UUID.randomUUID());
        when(settings.findCurrent()).thenReturn(Optional.of(enabled));
        when(verifications.save(any())).thenAnswer(i -> i.getArgument(0));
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
}
