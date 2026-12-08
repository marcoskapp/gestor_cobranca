package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations;
import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader;
import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader.SnapshotRow;
import br.com.gestorcobranca.companyregistry.domain.model.LoadCounts;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.SnapshotStatus;
import br.com.gestorcobranca.companyregistry.domain.service.PlausibilityRules;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.events.companyregistry.CompanyRegistryOperationRequested;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.PlatformActorGuard;
import br.com.gestorcobranca.shared.security.StaffStepUp;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Tela "Base do CNPJ" da plataforma ({@code companyregistry.md} §7, ADR 0019). A requisição só registra o pedido, já
 * autorizado (tenant da plataforma, permissão, justificativa e nova verificação do MFA) e com as conferências de tela
 * (estado e versão do mês, mês mais recente, limites duros); quem muda a base é o job, que confere tudo de novo sob as
 * travas (SEG-20261207-11/-13/-14). A justificativa vai só para a auditoria do tenant da plataforma.
 */
@Service
class CompanyRegistryOperationsService implements CompanyRegistryOperations {

    static final String METRIC_REQUESTED = "companyregistry.operation.requested";

    private static final Logger LOG = LoggerFactory.getLogger(CompanyRegistryOperationsService.class);

    private final RegistryReader reader;
    private final OperationRequests requests;
    private final PlatformActorGuard platformGuard;
    private final StaffStepUp stepUp;
    private final AuditTrail auditTrail;
    private final AccessLogger accessLogger;
    private final CompanyRegistryProperties properties;
    private final MeterRegistry meterRegistry;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    CompanyRegistryOperationsService(RegistryReader reader, OperationRequests requests,
                                     PlatformActorGuard platformGuard, StaffStepUp stepUp, AuditTrail auditTrail,
                                     AccessLogger accessLogger, CompanyRegistryProperties properties,
                                     MeterRegistry meterRegistry, ApplicationEventPublisher events, Clock clock) {
        this.reader = reader;
        this.requests = requests;
        this.platformGuard = platformGuard;
        this.stepUp = stepUp;
        this.auditTrail = auditTrail;
        this.accessLogger = accessLogger;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Overview overview() {
        Actor actor = platformGuard.requirePlatform(Permission.PLATFORM_COMPANY_REGISTRY_VIEW);
        accessLogger.log(AccessEvent.of(AccessEventType.PLATFORM_TENANT_DATA_VIEWED, actor,
                Map.of("resource", "company_registry")));
        List<SnapshotRow> rows = reader.recent(MONTHS);
        boolean jobEnabled = jobEnabled();
        List<MonthView> months = months(rows, jobEnabled);
        Map<UUID, String> monthById = new java.util.HashMap<>();
        rows.forEach(r -> monthById.put(r.id(), r.referenceMonth().toString()));
        List<RequestView> recent = requests.recent(REQUESTS).stream()
                .map(r -> view(r, monthById, actor)).toList();
        RequestView pending = recent.stream().filter(r -> OperationRequests.Status.PENDING.name().equals(r.status()))
                .findFirst().orElse(null);
        CompanyRegistryProperties.Refresh refresh = properties.refresh();
        return new Overview(jobEnabled, refresh.windowStart().toString(), refresh.windowEnd().toString(), months,
                pending, recent);
    }

    @Override
    @Transactional
    public RequestView request(OperationCommand command) {
        Actor actor = platformGuard.requirePlatform(Permission.PLATFORM_COMPANY_REGISTRY_MANAGE);
        Guard.require(command != null && command.snapshotId() != null && command.expectedUpdatedAt() != null,
                "company_registry.request_invalid", "Informe o mês e a ação");
        OperationAction action = parseAction(command.action());
        String justification = command.justification() == null ? "" : command.justification().strip();
        Guard.require(justification.length() >= JUSTIFICATION_MIN && justification.length() <= JUSTIFICATION_MAX,
                "company_registry.justification_invalid",
                "Justifique com " + JUSTIFICATION_MIN + " a " + JUSTIFICATION_MAX + " caracteres");
        if (!jobEnabled()) {
            // sem carga configurada o pedido nunca seria aplicado: recusado antes de gastar o código do autenticador
            throw new ConflictException("company_registry.job_disabled",
                    "A carga da base não está configurada nesta instalação; o pedido não seria aplicado.");
        }
        SnapshotRow target = reader.snapshot(command.snapshotId()).orElseThrow(() -> new ConflictException(
                "company_registry.stale", "O mês mudou desde que a tela foi aberta. Atualize e confira de novo."));
        if (!target.updatedAt().equals(command.expectedUpdatedAt())) {
            throw new ConflictException("company_registry.stale",
                    "O mês mudou desde que a tela foi aberta. Atualize e confira de novo.");
        }
        MonthView month = months(reader.recent(MONTHS), true).stream().filter(m -> m.id().equals(target.id())).findFirst()
                .orElseThrow(() -> new ConflictException("company_registry.action_unavailable",
                        "Esta ação não está disponível para o mês."));
        if (!month.actions().contains(action.name())) {
            throw new ConflictException("company_registry.action_unavailable",
                    month.releaseBlocked() != null && action == OperationAction.RELEASE
                            ? "O mês passa dos limites que nem a plataforma pode liberar."
                            : "Esta ação não está disponível para o mês.");
        }
        if (requests.hasPending()) {
            throw new ConflictException("company_registry.busy",
                    "Já há um pedido esperando o job. Aguarde o resultado dele.");
        }
        // por último: o código só é consumido quando o pedido vai ser gravado (e volta a valer se a transação desfaz)
        Instant mfaVerifiedAt = stepUp.verify(command.code(), purpose(action),
                action.name() + ":" + target.referenceMonth() + ":" + target.id());
        Instant now = clock.instant();
        OperationRequest request = new OperationRequest(Ids.newId(), action, target.id(), target.updatedAt(),
                actor.id(), now, mfaVerifiedAt, now.plus(OperationRequest.VALIDITY));
        if (!requests.insert(request)) {
            throw new ConflictException("company_registry.busy",
                    "Já há um pedido esperando o job. Aguarde o resultado dele.");
        }
        auditTrail.record(AuditEntry.of("company_registry.operation_requested", "company_registry_operation",
                        request.id())
                .reason(justification)
                .meta("action", action)
                .meta("snapshotId", target.id())
                .meta("referenceMonth", target.referenceMonth().toString())
                .meta("snapshotStatus", target.status())
                .meta("failureStep", target.failureStep())
                .meta("failureCode", target.failureCode())
                .meta("expectedUpdatedAt", target.updatedAt())
                .meta("mfaVerifiedAt", mfaVerifiedAt)
                .meta("expiresAt", request.expiresAt()));
        // aviso aos outros administradores da plataforma, depois do commit (SEG-20261207-10)
        events.publishEvent(new CompanyRegistryOperationRequested(Ids.newId(), actor.tenantId(), now, request.id(),
                action.name(), target.referenceMonth().toString(), actor.id()));
        meterRegistry.counter(METRIC_REQUESTED, "action", action.name().toLowerCase(Locale.ROOT)).increment();
        LOG.atWarn().addKeyValue("event", "companyregistry.operation.requested")
                .addKeyValue("action", action.name()).addKeyValue("requestId", request.id())
                .addKeyValue("month", target.referenceMonth().toString())
                .addKeyValue("securityAlert", action != OperationAction.RETRY)
                .log("Base do CNPJ: pedido da plataforma registrado; o job aplica na próxima execução");
        return new RequestView(request.id(), action.name(), target.id(), target.referenceMonth().toString(),
                request.requestedAt(), request.expiresAt(), OperationRequests.Status.PENDING.name(), null, null, true);
    }

    /**
     * Ações que a tela oferece para cada mês (as mesmas conferências que o job refaz sob as travas): liberar e tentar
     * de novo só valem para o mês mais recente; voltar só para o ativo com um mês anterior inteiro; nada com mês em
     * andamento; nenhuma com a carga desligada (o pedido nunca seria aplicado).
     */
    private List<MonthView> months(List<SnapshotRow> rows, boolean jobEnabled) {
        Optional<YearMonth> latest = rows.stream().filter(r -> !SnapshotStatus.DISCARDED.name().equals(r.status()))
                .map(SnapshotRow::referenceMonth).max(YearMonth::compareTo);
        boolean open = jobEnabled && rows.stream().noneMatch(r -> SnapshotStatus.valueOf(r.status()).inProgress());
        Optional<SnapshotRow> active = rows.stream().filter(r -> SnapshotStatus.ACTIVE.name().equals(r.status()))
                .findFirst();
        List<MonthView> months = new ArrayList<>();
        for (SnapshotRow r : rows) {
            SnapshotStatus status = SnapshotStatus.valueOf(r.status());
            boolean isLatest = latest.filter(r.referenceMonth()::equals).isPresent();
            List<String> actions = new ArrayList<>();
            String releaseBlocked = null;
            if (open && isLatest && status == SnapshotStatus.REJECTED) {
                releaseBlocked = PlausibilityRules.releaseLimit(counts(r),
                                active.map(SnapshotRow::loadedRows), properties.limits().firstLoadMinimum())
                        .map(Enum::name).orElse(r.loadedRows() == null ? "NOT_LOADED"
                                : reusedSince(rows, r) ? "TABLE_REUSED" : null);
                if (releaseBlocked == null) {
                    actions.add(OperationAction.RELEASE.name());
                }
            }
            if (open && status == SnapshotStatus.ACTIVE) {
                previousOf(rows, r).filter(p -> !reusedAfter(rows, p))
                        .ifPresent(p -> actions.add(OperationAction.ROLLBACK.name()));
            }
            if (open && isLatest && (status == SnapshotStatus.FAILED || status == SnapshotStatus.REJECTED)) {
                actions.add(OperationAction.RETRY.name());
            }
            LoadCounts c = counts(r);
            months.add(new MonthView(r.id(), r.referenceMonth().toString(), r.status(),
                    new Counts(c.read(), c.rejected(), c.loaded(), c.active(), c.withoutNature()), r.failureStep(),
                    r.failureCode(), r.updatedAt(), r.discoveredAt(), r.validatedAt(), r.activatedAt(), r.retiredAt(),
                    r.discardedAt(), r.stats().getOrDefault("released", 0L) > 0, List.copyOf(actions),
                    releaseBlocked));
        }
        return months;
    }

    /** A carga está ligada, com fonte e credencial do loader: só assim um pedido é aplicado. */
    private boolean jobEnabled() {
        return properties.refresh().enabled()
                && properties.source().provider() != CompanyRegistryProperties.Provider.NONE
                && properties.loader().configured();
    }

    /** Mês anterior inteiro para voltar: o aposentado mais recente antes do ativo. */
    private static Optional<SnapshotRow> previousOf(List<SnapshotRow> rows, SnapshotRow active) {
        return rows.stream().filter(p -> SnapshotStatus.RETIRED.name().equals(p.status())
                        && p.referenceMonth().isBefore(active.referenceMonth()))
                .max(java.util.Comparator.comparing(SnapshotRow::referenceMonth));
    }

    /** Outra carga, em qualquer estado, chegou ao staging na tabela do mês depois dele (mesma conferência do job). */
    private static boolean reusedSince(List<SnapshotRow> rows, SnapshotRow target) {
        return rows.stream().anyMatch(o -> !o.id().equals(target.id()) && o.target().equals(target.target())
                && o.stagedAt() != null && (target.stagedAt() == null || !o.stagedAt().isBefore(target.stagedAt())));
    }

    /** Outra carga passou pela tabela do mês depois dele (mesma conferência do job). */
    private static boolean reusedAfter(List<SnapshotRow> rows, SnapshotRow snapshot) {
        return rows.stream().anyMatch(o -> !o.id().equals(snapshot.id()) && o.target().equals(snapshot.target())
                && o.referenceMonth().isAfter(snapshot.referenceMonth()) && o.stagedAt() != null);
    }

    /** Mesmas contagens da validação ({@link RegistryRefreshService#countsOf}). */
    private static LoadCounts counts(SnapshotRow r) {
        Map<String, Long> s = r.stats();
        return new LoadCounts(s.getOrDefault("establishments_read", 0L),
                s.getOrDefault("establishments_rejected", 0L) + s.getOrDefault("establishments_duplicate", 0L),
                s.getOrDefault("loaded", 0L), s.getOrDefault("loaded_active", 0L),
                s.getOrDefault("loaded_without_nature", 0L));
    }

    private static RequestView view(OperationRequests.Record r, Map<UUID, String> monthById, Actor actor) {
        return new RequestView(r.id(), r.action().name(), r.snapshotId(), monthById.get(r.snapshotId()),
                r.requestedAt(), r.expiresAt(), r.status().name(), r.result() == null ? null : r.result().name(),
                r.appliedAt(), r.requestedBy().equals(actor.id()));
    }

    private static OperationAction parseAction(String value) {
        try {
            return OperationAction.valueOf(value == null ? "" : value);
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("company_registry.request_invalid", "Ação desconhecida");
        }
    }

    private static StepUpPurpose purpose(OperationAction action) {
        return switch (action) {
            case RELEASE -> StepUpPurpose.COMPANY_REGISTRY_RELEASE;
            case ROLLBACK -> StepUpPurpose.COMPANY_REGISTRY_ROLLBACK;
            case RETRY -> StepUpPurpose.COMPANY_REGISTRY_RETRY;
        };
    }
}
