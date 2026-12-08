package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations.MonthView;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations.OperationCommand;
import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader;
import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader.SnapshotRow;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.events.companyregistry.CompanyRegistryOperationRequested;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.PlatformActorGuard;
import br.com.gestorcobranca.shared.security.StaffStepUp;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Conferências de tela da Base do CNPJ (o job refaz todas sob as travas; companyregistry.md §7). */
class CompanyRegistryOperationsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T14:00:00Z");
    private static final String JUSTIFICATION = "Receita publicou o mês com o arquivo 7 truncado; conferido no portal.";

    private final RegistryReader reader = mock(RegistryReader.class);
    private final OperationRequests requests = mock(OperationRequests.class);
    private final PlatformActorGuard guard = mock(PlatformActorGuard.class);
    private final StaffStepUp stepUp = mock(StaffStepUp.class);
    private final AuditTrail audit = mock(AuditTrail.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final List<SnapshotRow> rows = new ArrayList<>();
    private final Actor actor = new Actor(Actor.ActorType.USER, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "Equipe", Set.of(Permission.PLATFORM_COMPANY_REGISTRY_MANAGE), null);
    private CompanyRegistryOperationsService service;

    @BeforeEach
    void setUp() {
        when(reader.recent(anyInt())).thenAnswer(i -> List.copyOf(rows));
        when(reader.snapshot(any())).thenAnswer(i -> rows.stream().filter(r -> r.id().equals(i.getArgument(0)))
                .findFirst());
        when(guard.requirePlatform(any())).thenReturn(actor);
        when(stepUp.verify(anyString(), any(), anyString())).thenReturn(NOW);
        when(requests.insert(any())).thenReturn(true);
        when(requests.recent(anyInt())).thenReturn(List.of());
        service = service(ENABLED);
    }

    private static final CompanyRegistryProperties ENABLED = new CompanyRegistryProperties(
            new CompanyRegistryProperties.Refresh(true, null, null, null, null),
            new CompanyRegistryProperties.Source(CompanyRegistryProperties.Provider.FIXTURE, null, null, null, null,
                    null, null, null),
            null, new CompanyRegistryProperties.Loader(null, null, "senha-ficticia"));

    private CompanyRegistryOperationsService service(CompanyRegistryProperties properties) {
        return new CompanyRegistryOperationsService(reader, requests, guard, stepUp, audit, mock(AccessLogger.class),
                properties, new SimpleMeterRegistry(), events, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private SnapshotRow row(YearMonth month, String status, long loaded, long active) {
        // tabelas alternadas como na carga real (cada mês carrega na tabela que não está ativa)
        SnapshotRow r = new SnapshotRow(UUID.randomUUID(), month, month.getMonthValue() % 2 == 0 ? "A" : "B", status,
                Map.of("establishments_read", loaded, "loaded", loaded, "loaded_active", active),
                loaded == 0 ? null : loaded, null, null, NOW.minusSeconds(3600), NOW,
                loaded == 0 ? null : staged(month), null,
                null, null, null);
        rows.add(r);
        return r;
    }

    /** Cada mês chega ao staging depois do anterior, como na carga real. */
    private static Instant staged(YearMonth month) {
        return NOW.minus(java.time.Duration.ofDays(30L * (2027 * 12 - (month.getYear() * 12 + month.getMonthValue()))));
    }

    private MonthView month(SnapshotRow r) {
        return service.overview().months().stream().filter(m -> m.id().equals(r.id())).findFirst().orElseThrow();
    }

    private OperationCommand command(SnapshotRow r, OperationAction action) {
        return new OperationCommand(r.id(), action.name(), r.updatedAt(), JUSTIFICATION, "123456");
    }

    @Test
    void offersOnlyTheActionsTheJobWouldAccept() {
        SnapshotRow previous = row(YearMonth.of(2026, 9), "RETIRED", 60_000_000, 25_000_000);
        SnapshotRow active = row(YearMonth.of(2026, 10), "ACTIVE", 60_000_000, 25_000_000);
        assertThat(month(previous).actions()).isEmpty();
        assertThat(month(active).actions()).containsExactly("ROLLBACK");

        // o mês recusado foi carregado na tabela do anterior: voltar não acha mais o anterior inteiro
        SnapshotRow rejected = row(YearMonth.of(2026, 11), "REJECTED", 58_000_000, 24_000_000);
        assertThat(month(active).actions()).isEmpty();
        assertThat(month(rejected).actions()).containsExactly("RELEASE", "RETRY");
        assertThat(month(rejected).releaseBlocked()).isNull();

        // mês em andamento: nada a pedir
        row(YearMonth.of(2026, 12), "DOWNLOADED", 0, 0);
        assertThat(service.overview().months()).allSatisfy(m -> assertThat(m.actions()).isEmpty());
    }

    @Test
    void releaseBeyondTheHardLimitsIsNotOfferedNorAccepted() {
        row(YearMonth.of(2026, 10), "ACTIVE", 60_000_000, 25_000_000);
        SnapshotRow tooSmall = row(YearMonth.of(2026, 11), "REJECTED", 40_000_000, 16_000_000);
        assertThat(month(tooSmall).actions()).containsExactly("RETRY");
        assertThat(month(tooSmall).releaseBlocked()).isEqualTo("TOO_FEW_ROWS");
        assertThatThrownBy(() -> service.request(command(tooSmall, OperationAction.RELEASE)))
                .isInstanceOf(ConflictException.class).hasFieldOrPropertyWithValue("code", "company_registry.action_unavailable");
        verify(stepUp, never()).verify(anyString(), any(), anyString());
    }

    @Test
    void requestNeedsAFreshViewAJustificationAndTheAuthenticatorCode() {
        row(YearMonth.of(2026, 9), "RETIRED", 60_000_000, 25_000_000);
        SnapshotRow active = row(YearMonth.of(2026, 10), "ACTIVE", 60_000_000, 25_000_000);

        assertThatThrownBy(() -> service.request(new OperationCommand(active.id(), "ROLLBACK", active.updatedAt(),
                "curta", "123456"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.request(new OperationCommand(active.id(), "ROLLBACK",
                active.updatedAt().minusSeconds(1), JUSTIFICATION, "123456")))
                .isInstanceOf(ConflictException.class).hasFieldOrPropertyWithValue("code", "company_registry.stale");
        when(requests.hasPending()).thenReturn(true);
        assertThatThrownBy(() -> service.request(command(active, OperationAction.ROLLBACK)))
                .isInstanceOf(ConflictException.class).hasFieldOrPropertyWithValue("code", "company_registry.busy");
        verify(stepUp, never()).verify(anyString(), any(), anyString());

        when(requests.hasPending()).thenReturn(false);
        var view = service.request(command(active, OperationAction.ROLLBACK));
        assertThat(view.status()).isEqualTo("PENDING");
        verify(stepUp).verify(eq("123456"), eq(StepUpPurpose.COMPANY_REGISTRY_ROLLBACK), anyString());
        ArgumentCaptor<OperationRequest> saved = ArgumentCaptor.forClass(OperationRequest.class);
        verify(requests).insert(saved.capture());
        assertThat(saved.getValue().expectedUpdatedAt()).isEqualTo(active.updatedAt());
        assertThat(saved.getValue().expiresAt()).isEqualTo(NOW.plus(OperationRequest.VALIDITY));
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit).record(entry.capture());
        assertThat(entry.getValue().toString()).doesNotContain("123456");
        verify(events).publishEvent(any(CompanyRegistryOperationRequested.class));
        verify(guard, org.mockito.Mockito.atLeastOnce()).requirePlatform(Permission.PLATFORM_COMPANY_REGISTRY_MANAGE);
    }

    @Test
    void aConcurrentPendingRequestWinsAtTheDatabase() {
        row(YearMonth.of(2026, 9), "RETIRED", 60_000_000, 25_000_000);
        SnapshotRow active = row(YearMonth.of(2026, 10), "ACTIVE", 60_000_000, 25_000_000);
        when(requests.insert(any())).thenReturn(false);
        assertThatThrownBy(() -> service.request(command(active, OperationAction.ROLLBACK)))
                .isInstanceOf(ConflictException.class).hasFieldOrPropertyWithValue("code", "company_registry.busy");
        verify(audit, never()).record(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    void withTheJobOffNothingIsOfferedAndARequestIsRefusedBeforeTheAuthenticatorCode() {
        row(YearMonth.of(2026, 9), "RETIRED", 60_000_000, 25_000_000);
        SnapshotRow active = row(YearMonth.of(2026, 10), "ACTIVE", 60_000_000, 25_000_000);
        service = service(new CompanyRegistryProperties(null, null, null, null));
        assertThat(service.overview().jobEnabled()).isFalse();
        assertThat(service.overview().months()).allSatisfy(m -> assertThat(m.actions()).isEmpty());
        assertThatThrownBy(() -> service.request(command(active, OperationAction.ROLLBACK)))
                .isInstanceOf(ConflictException.class).hasFieldOrPropertyWithValue("code", "company_registry.job_disabled");
        verify(stepUp, never()).verify(anyString(), any(), anyString());
        verify(requests, never()).insert(any());
    }

    @Test
    void releaseIsNotOfferedWhenALaterDiscardedLoadReusedTheTable() {
        row(YearMonth.of(2026, 10), "ACTIVE", 60_000_000, 25_000_000);
        SnapshotRow rejected = row(YearMonth.of(2026, 11), "REJECTED", 58_000_000, 24_000_000);
        row(YearMonth.of(2027, 1), "DISCARDED", 59_000_000, 24_000_000); // mesma tabela (B), staging depois
        assertThat(month(rejected).releaseBlocked()).isEqualTo("TABLE_REUSED");
        assertThat(month(rejected).actions()).containsExactly("RETRY");
    }
}
