package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.CloseReason;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert.Kind;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryAlertRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Abertura e fechamento dos alertas da Receita (qualificação F2.2b; docs/tecnico/desenho/debt.md §17.2). Roda na
 * transação de quem chama (a gravação da automática, com o devedor travado, ou a varredura diária). O registro do
 * marcador de insolvência e a devolução dos títulos fecham o alerta na varredura; até lá, a lista e a pendência já o
 * escondem. Nada é suspenso automaticamente (decisão 1761); só ids, enums e
 * datas em auditoria, evento e métrica.
 */
@Component
class CompanyRegistryAlerts {

    static final String METRIC = "debt.company_registry_alert";
    static final int NOTE_RETENTION_MONTHS = 12;
    static final int NOTE_RETENTION_BATCH = 500;

    private final CompanyRegistryAlertRepository alerts;
    private final InsolvencyUseCases insolvency;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    CompanyRegistryAlerts(CompanyRegistryAlertRepository alerts, InsolvencyUseCases insolvency, AuditTrail auditTrail,
                          BusinessEventLogger businessEvents, MeterRegistry meterRegistry, Clock clock) {
        this.alerts = alerts;
        this.insolvency = insolvency;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    /**
     * Avalia a automática que acabou de valer para o devedor: abre, mantém ou fecha os alertas de situação cadastral e
     * de insolvência. Uma dispensa do mesmo fato (situação e data) não volta (decisão 1772).
     *
     * @param headquartersActive o devedor é filial e a matriz está ativa na mesma base: só conferência (decisão 1838)
     */
    void evaluate(CompanyVerification v, boolean headquartersActive) {
        UUID debtorId = v.getDebtorId();
        List<CompanyRegistryAlert> open = alerts.findOpenByDebtorId(debtorId);
        String registration = v.getResult() == VerificationResult.ACTIVE ? null : v.getResult().name();
        apply(debtorId, Kind.REGISTRATION, registration, v.getStatusDate(), registration != null && headquartersActive,
                v, open);
        String special = v.getSpecialStatus() != null && v.getSpecialStatus().insolvency()
                ? v.getSpecialStatus().name() : null;
        if (special != null && insolvency.isUnderInsolvency(debtorId)) {
            // o fato já está no marcador de insolvência: não há o que revisar
            open.stream().filter(a -> a.getKind() == Kind.INSOLVENCY)
                    .forEach(a -> close(a, CloseReason.INSOLVENCY_REGISTERED));
            return;
        }
        apply(debtorId, Kind.INSOLVENCY, special, v.getSpecialStatusDate(), false, v, open);
    }

    private void apply(UUID debtorId, Kind kind, String situation, LocalDate date, boolean branchOnly,
                       CompanyVerification source, List<CompanyRegistryAlert> open) {
        LocalDate snapshot = source.getSourceSnapshot();
        Optional<CompanyRegistryAlert> current = open.stream().filter(a -> a.getKind() == kind).findFirst();
        if (situation == null) {
            current.ifPresent(a -> close(a, CloseReason.SITUATION_CHANGED));
            return;
        }
        if (current.isPresent()) {
            if (current.get().sameFact(situation, date) && current.get().isBranchOnly() == branchOnly) {
                return;
            }
            close(current.get(), CloseReason.SITUATION_CHANGED);
        }
        // a dispensa de uma conferência de filial não cobre o alerta completo (a matriz deixou de estar ativa)
        if (alerts.findLastDismissed(debtorId, kind)
                .filter(d -> d.sameFact(situation, date) && (branchOnly || !d.isBranchOnly())).isPresent()) {
            return;
        }
        CompanyRegistryAlert a = alerts.save(new CompanyRegistryAlert(debtorId, kind, situation, date, branchOnly,
                snapshot, source.getSourceLoadId()));
        auditTrail.record(AuditEntry.of("company_registry_alert.opened", "company_registry_alert", a.getId())
                .created("debtorId", debtorId)
                .created("kind", kind)
                .created("situation", situation)
                .created("situationDate", date)
                .created("branchOnly", branchOnly)
                .created("sourceSnapshot", snapshot));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.COMPANY_REGISTRY_ALERT_OPENED)
                .debtor(debtorId).reference("company_registry_alert", a.getId())
                .attr("kind", kind)
                .attr("situation", situation)
                .attr("branchOnly", branchOnly));
        meterRegistry.counter(METRIC, "action", "opened", "kind", kind.name()).increment();
    }

    /**
     * Varredura diária: fecha os alertas de mês posterior ao ativo ou de carga descartada (a base voltou ao mês
     * anterior; decisões 1837 e 1967), de devedor sem título em cobrança e de insolvência já no marcador.
     *
     * @return devedores cujos alertas caíram com o mês descartado (o job reavalia a automática que voltou a valer)
     */
    Set<UUID> sweep(RegistryScope scope) {
        Set<UUID> discarded = new LinkedHashSet<>();
        if (scope.activeSnapshot() != null) {
            List<CompanyRegistryAlert> stale = new java.util.ArrayList<>(alerts.findOpenAfter(scope.activeSnapshot()));
            if (!scope.discardedLoads().isEmpty()) {
                stale.addAll(alerts.findOpenFromLoads(scope.discardedLoads()));
            }
            for (CompanyRegistryAlert a : stale) {
                if (a.isOpen()) {
                    close(a, CloseReason.MONTH_DISCARDED);
                    discarded.add(a.getDebtorId());
                }
            }
            // o mês descartado também pode ter fechado o alerta que a automática de volta sustenta
            discarded.addAll(alerts.findDebtorsClosedByDiscardedMonth(scope.activeSnapshot()));
            if (!scope.discardedLoads().isEmpty()) {
                discarded.addAll(alerts.findDebtorsClosedByLoads(scope.discardedLoads()));
            }
        }
        alerts.findOpenWithoutActiveTitles().forEach(a -> close(a, CloseReason.NO_ACTIVE_TITLES));
        alerts.findOpenInsolvencyUnderMarker().forEach(a -> close(a, CloseReason.INSOLVENCY_REGISTERED));
        return discarded;
    }

    /**
     * Um lote da retenção do motivo da dispensa (SEG-20261207-03, decisão 1902; na transação de quem chama): o texto sai
     * {@value #NOTE_RETENTION_MONTHS} meses depois da dispensa; a situação e a data dispensadas ficam, para o mesmo fato
     * não reabrir (decisão 1772).
     *
     * @return alertas do lote (menos que {@value #NOTE_RETENTION_BATCH}: acabou)
     */
    int purgeDismissNoteBatch() {
        Instant now = Instant.now(clock);
        Instant cutoff = now.atZone(TimeConfig.BUSINESS_ZONE).minusMonths(NOTE_RETENTION_MONTHS).toInstant();
        List<UUID> ids = alerts.findIdsWithDismissNoteClosedBefore(cutoff, NOTE_RETENTION_BATCH);
        if (ids.isEmpty()) {
            return 0;
        }
        int purged = alerts.purgeDismissNotes(ids, now);
        if (purged != ids.size()) {
            // busca e update com o mesmo filtro na mesma transação: diferença é defeito (e evita laço sem saída)
            throw new IllegalStateException("Retenção do motivo da dispensa apagou " + purged + " de " + ids.size());
        }
        ids.forEach(id -> auditTrail.record(
                AuditEntry.of("company_registry_alert.note_retention_purged", "company_registry_alert", id)
                        .meta("retentionMonths", NOTE_RETENTION_MONTHS)));
        return ids.size();
    }

    private void close(CompanyRegistryAlert a, CloseReason reason) {
        if (!a.isOpen()) {
            return;
        }
        a.close(reason, Instant.now(clock), null);
        alerts.save(a);
        auditTrail.record(AuditEntry.of("company_registry_alert.closed", "company_registry_alert", a.getId())
                .change("status", CompanyRegistryAlert.Status.OPEN, CompanyRegistryAlert.Status.CLOSED)
                .meta("debtorId", a.getDebtorId())
                .meta("reason", reason));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.COMPANY_REGISTRY_ALERT_CLOSED)
                .debtor(a.getDebtorId()).reference("company_registry_alert", a.getId())
                .attr("kind", a.getKind())
                .attr("reason", reason)
                .attr("daysOpen", java.time.Duration.between(a.getCreatedAt() == null ? Instant.now(clock)
                        : a.getCreatedAt(), Instant.now(clock)).toDays()));
        meterRegistry.counter(METRIC, "action", "closed_" + reason.name().toLowerCase(java.util.Locale.ROOT),
                "kind", a.getKind().name()).increment();
    }
}
