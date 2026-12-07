package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.AlertView;
import br.com.gestorcobranca.debt.application.port.in.CompanyRegistryAlertUseCases;
import br.com.gestorcobranca.debt.application.port.out.CompanyRegistryAlertQueries;
import br.com.gestorcobranca.debt.application.port.out.CompanyRegistryAlertQueries.AlertRow;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryAlertRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.CurrentActor;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lista e dispensa dos alertas da Receita (F2.2b; docs/tecnico/desenho/debt.md §17.2). A lista filtra o escopo por
 * credor no SQL (SEG-20261204-51) e registra o acesso; a dispensa exige escopo sobre todos os credores do devedor,
 * trava o devedor e confere a anonimização (SEG-20261204-52). Auditoria e evento sem o motivo digitado.
 */
@Service
@Transactional
class CompanyRegistryAlertService implements CompanyRegistryAlertUseCases {

    static final int MAX_PAGE_SIZE = 100;

    private final CompanyRegistryAlertRepository alerts;
    private final CompanyRegistryAlertQueries queries;
    private final DebtorRepository debtors;
    private final DebtorVisibility visibility;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AuditTrail auditTrail;
    private final AccessLogger accessLogger;
    private final BusinessEventLogger businessEvents;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    CompanyRegistryAlertService(CompanyRegistryAlertRepository alerts, CompanyRegistryAlertQueries queries,
                                DebtorRepository debtors, DebtorVisibility visibility, AccessScope accessScope,
                                CurrentActor currentActor, AuditTrail auditTrail, AccessLogger accessLogger,
                                BusinessEventLogger businessEvents, MeterRegistry meterRegistry, Clock clock) {
        this.alerts = alerts;
        this.queries = queries;
        this.debtors = debtors;
        this.visibility = visibility;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.auditTrail = auditTrail;
        this.accessLogger = accessLogger;
        this.businessEvents = businessEvents;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AlertView> open(int page, int size) {
        Guard.require(page >= 0 && size >= 1 && size <= MAX_PAGE_SIZE, "company_registry_alert.page_invalid",
                "Página inválida");
        Set<UUID> scope = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        CompanyRegistryAlertQueries.AlertRows rows = queries.open(scope, page * size, size);
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(),
                Map.of("resource", "company_registry_alerts", "returned", String.valueOf(rows.rows().size()))));
        return new PageResponse<>(rows.rows().stream().map(CompanyRegistryAlertService::view).toList(), page, size,
                rows.total(), (int) ((rows.total() + size - 1) / size));
    }

    @Override
    public AlertView dismiss(UUID alertId, String note) {
        Guard.require(alertId != null, "company_registry_alert.invalid", "Alerta obrigatório");
        CompanyRegistryAlert alert = alerts.findById(alertId)
                .orElseThrow(() -> ResourceNotFoundException.of("company_registry_alert", alertId));
        // 404 fora do escopo, 403 com escopo parcial: a dispensa vale para o devedor em todos os credores
        Debtor debtor = visibility.requireFullScope(alert.getDebtorId());
        debtors.refreshForUpdate(debtor);
        Guard.requireState(!debtor.isAnonymized(), "company_qualification.debtor_anonymized", "Devedor anonimizado");
        Instant now = Instant.now(clock);
        alert.dismiss(note, now, currentActor.actorId());
        alerts.save(alert);
        auditTrail.record(AuditEntry.of("company_registry_alert.dismissed", "company_registry_alert", alert.getId())
                .change("status", CompanyRegistryAlert.Status.OPEN, CompanyRegistryAlert.Status.CLOSED)
                .meta("debtorId", alert.getDebtorId())
                .meta("kind", alert.getKind())
                .meta("situation", alert.getSituation())
                .meta("hasNote", true));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.COMPANY_REGISTRY_ALERT_CLOSED)
                .debtor(alert.getDebtorId()).reference("company_registry_alert", alert.getId())
                .attr("kind", alert.getKind())
                .attr("reason", CompanyRegistryAlert.CloseReason.DISMISSED)
                .attr("daysOpen", alert.getCreatedAt() == null ? 0
                        : Duration.between(alert.getCreatedAt(), now).toDays()));
        meterRegistry.counter(CompanyRegistryAlerts.METRIC, "action", "closed_dismissed",
                "kind", alert.getKind().name()).increment();
        return view(alert, null);
    }

    static AlertView view(CompanyRegistryAlert a, String debtorName) {
        return new AlertView(a.getId(), a.getDebtorId(), debtorName, a.getKind().name(), a.getSituation(),
                a.getSituationDate(), a.isBranchOnly(), YearMonth.from(a.getSourceSnapshot()).toString(),
                a.getCreatedAt());
    }

    private static AlertView view(AlertRow r) {
        return new AlertView(r.id(), r.debtorId(), r.debtorName(), r.kind(), r.situation(), r.situationDate(),
                r.branchOnly(), YearMonth.from(r.sourceSnapshot()).toString(), r.openedAt());
    }
}
