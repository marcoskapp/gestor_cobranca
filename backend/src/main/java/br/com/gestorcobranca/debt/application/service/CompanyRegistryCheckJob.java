package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.in.RegistrySnapshot;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.CompanyRegistryWatermark;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryWatermarkRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.debt.domain.repository.RegistryDocument;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.jobs.JobContext;
import br.com.gestorcobranca.shared.jobs.JobHandler;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Verificação automática da carteira ativa pela base aberta do CNPJ, por assessoria (qualificação F2.2;
 * docs/tecnico/desenho/debt.md §17, decisões 1773a e 1830). Um job por assessoria ({@code dedup_key} fixa: carga ou
 * agendamento durante a execução não abre outra), sem transação longa: cada lote de {@value #BATCH} devedores roda na
 * própria transação, com a trava compartilhada dos devedores e a releitura do documento (SEG-20261204-53), a releitura
 * de quem já tem a automática do mês e a base legal conferida de novo (SEG-20261204-58).
 * <p>
 * Depois da primeira passada, até {@value #MAX_CATCH_UP_PASSES} passadas completas de conferência pegam quem virou
 * candidato durante a execução (carga que chegou com o job em andamento, título novo de devedor antigo), sem repetir
 * os já tentados sem gravação. A marca d'água significa "houve uma passada completa no mês, sem troca de mês nem
 * retirada da base legal"; o que entrar depois da última passada fica para o agendamento seguinte. Rastro por execução
 * (auditoria e evento de negócio só com contagens; decisão do responsável de 05/12/2026); a verificação gravada já leva
 * origem e mês. Nenhum CNPJ em payload, log, evento ou métrica (SEG-20261204-55).
 */
@Component
class CompanyRegistryCheckJob implements JobHandler<CompanyRegistryCheckJob.Payload> {

    static final String TYPE = "debt.company-registry-check";
    static final int BATCH = 500;
    /** Passadas completas de conferência depois da primeira (só com candidatos novos). */
    static final int MAX_CATCH_UP_PASSES = 3;
    static final String METRIC_RUN = "debt.company_registry.requalification";
    private static final Logger LOG = LoggerFactory.getLogger(CompanyRegistryCheckJob.class);

    /** @param trigger {@code portfolio_loaded}, {@code legal_basis_registered} ou {@code daily} */
    record Payload(String trigger) {
    }

    private final DebtorRepository debtors;
    private final CompanyVerificationRepository verifications;
    private final CompanyQualificationSettingsRepository settings;
    private final CompanyRegistryWatermarkRepository watermarks;
    private final CompanyRegistryLookup registry;
    private final CompanyRegistryVerifier verifier;
    private final JobQueue jobQueue;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final CompanyRegistryAlerts alerts;

    CompanyRegistryCheckJob(DebtorRepository debtors, CompanyVerificationRepository verifications,
                            CompanyQualificationSettingsRepository settings,
                            CompanyRegistryWatermarkRepository watermarks, CompanyRegistryLookup registry,
                            CompanyRegistryVerifier verifier, JobQueue jobQueue, AuditTrail auditTrail,
                            BusinessEventLogger businessEvents, MeterRegistry meterRegistry,
                            PlatformTransactionManager transactionManager, Clock clock,
                            CompanyRegistryAlerts alerts) {
        this.alerts = alerts;
        this.debtors = debtors;
        this.verifications = verifications;
        this.settings = settings;
        this.watermarks = watermarks;
        this.registry = registry;
        this.verifier = verifier;
        this.jobQueue = jobQueue;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.meterRegistry = meterRegistry;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<Payload> payloadType() {
        return Payload.class;
    }

    @Override
    public boolean transactional() {
        return false;
    }

    /**
     * Pede a verificação da carteira da assessoria corrente (na transação de quem chama). Sem base legal registrada,
     * nada é enfileirado.
     */
    void request(String trigger) {
        if (enabled()) {
            jobQueue.enqueue(TYPE, new Payload(trigger), null, TYPE);
        }
    }

    /**
     * Retenção das automáticas repetidas da assessoria corrente (decisão 1846; na transação de quem chama): guarda o mês
     * ativo, o anterior (a base pode voltar a ele, decisão 1837) e a primeira de cada mudança. @return apagadas
     */
    int purgeRepeated() {
        Optional<YearMonth> month = registry.currentSnapshot().map(RegistrySnapshot::referenceMonth);
        if (month.isEmpty()) {
            return 0;
        }
        int purged = verifications.deleteRepeatedAutomaticBefore(month.get().minusMonths(1).atDay(1),
                verifier.currentScope().discardedLoads());
        if (purged > 0) {
            auditTrail.record(AuditEntry.of("company_verification.retention_purged", "company_registry_watermark",
                            watermarks.findCurrent().map(CompanyRegistryWatermark::getId).orElse(null))
                    .meta("verifications", purged)
                    .meta("keepFrom", month.get().minusMonths(1).toString()));
        }
        return purged;
    }

    /**
     * Varredura diária dos alertas da Receita da assessoria corrente (na transação de quem chama; F2.2b): fecha os de
     * mês descartado, de devedor sem título em cobrança e de insolvência já no marcador, e reavalia, pela automática
     * que voltou a valer, os devedores cujo alerta caiu com o mês descartado (decisão 1837).
     */
    Set<UUID> sweepAlerts() {
        RegistryScope scope = verifier.currentScope();
        Set<UUID> discarded = alerts.sweep(scope);
        return scope.activeSnapshot() == null ? Set.of() : discarded;
    }

    /**
     * Reavalia, pela automática que voltou a valer, até {@value #BATCH} devedores cujos alertas caíram com o mês
     * descartado (na transação de quem chama, com a trava compartilhada e a releitura do documento).
     */
    void reevaluateDiscarded(java.util.Collection<UUID> debtorIds) {
        RegistryScope scope = verifier.currentScope();
        if (scope.activeSnapshot() == null || debtorIds.isEmpty()) {
            return;
        }
        for (RegistryDocument row : debtors.lockRegistryDocuments(debtorIds)) {
            verifications.findLatestAutomatic(row.debtorId(), scope)
                    .ifPresent(v -> verifier.reevaluate(v, Document.parse(row.document())));
        }
    }

    @Override
    public void handle(JobContext context, Payload payload) {
        Optional<RegistrySnapshot> current = tx.execute(s -> enabled()
                ? registry.currentSnapshot() : Optional.<RegistrySnapshot>empty());
        if (current == null || current.isEmpty()) {
            return;
        }
        Optional<YearMonth> month = current.map(RegistrySnapshot::referenceMonth);
        UUID snapshot = current.get().loadId();
        Counts counts = new Counts();
        // tentados sem gravação (não encontrados, não CNPJ, não travados): não voltam nas passadas de conferência
        Set<UUID> attempted = new HashSet<>();
        Outcome outcome = pass(month.get(), snapshot, attempted, counts);
        // passadas completas de conferência: pegam quem virou candidato durante a execução (carga, título novo de
        // devedor antigo), sem repetir os já tentados; param quando uma passada não traz ninguém novo
        for (int i = 0; outcome == Outcome.DONE && i < MAX_CATCH_UP_PASSES; i++) {
            int before = counts.candidates;
            outcome = pass(month.get(), snapshot, attempted, counts);
            if (counts.candidates == before) {
                break;
            }
        }
        Outcome finalOutcome = outcome;
        tx.executeWithoutResult(s -> finish(month.get(), finalOutcome, counts, payload));
    }

    private enum Outcome { DONE, STOPPED }

    /** Uma passada completa por cursor de id; os já tentados sem gravação ficam de fora. */
    private Outcome pass(YearMonth month, UUID snapshot, Set<UUID> attempted, Counts counts) {
        UUID after = null;
        while (true) {
            UUID cursor = after;
            // contagens e tentados do lote valem só depois do commit (lote desfeito não conta)
            Counts batchCounts = new Counts();
            Set<UUID> batchAttempted = new HashSet<>();
            BatchResult batch = tx.execute(s -> batch(month, snapshot, attempted, batchAttempted, cursor, batchCounts));
            if (batch == null || batch.stopped()) {
                return Outcome.STOPPED;
            }
            counts.add(batchCounts);
            attempted.addAll(batchAttempted);
            if (batch.size() < BATCH) {
                return Outcome.DONE;
            }
            after = batch.last();
        }
    }

    private record BatchResult(int size, UUID last, boolean stopped) {
    }

    private BatchResult batch(YearMonth month, UUID snapshot, Set<UUID> attempted, Set<UUID> newlyAttempted,
                              UUID afterId, Counts counts) {
        // base legal retirada ou base trocada de carga no meio: para sem gravar nem avançar a marca d'água
        if (!enabled() || !registry.currentSnapshot().map(RegistrySnapshot::loadId).filter(snapshot::equals)
                .isPresent()) {
            return new BatchResult(0, null, true);
        }
        List<UUID> page = debtors.findRegistryCandidates(snapshot, afterId, BATCH);
        if (page.isEmpty()) {
            return new BatchResult(0, null, false);
        }
        List<UUID> ids = page.stream().filter(id -> !attempted.contains(id)).toList();
        if (ids.isEmpty()) {
            return new BatchResult(page.size(), page.getLast(), false);
        }
        counts.candidates += ids.size();
        List<RegistryDocument> rows = debtors.lockRegistryDocuments(ids);
        Set<UUID> locked = new HashSet<>();
        rows.forEach(r -> locked.add(r.debtorId()));
        ids.stream().filter(id -> !locked.contains(id)).forEach(newlyAttempted::add);
        counts.skipped += ids.size() - rows.size();
        Set<UUID> already = verifications.findDebtorIdsWithAutomatic(ids, snapshot);
        Map<UUID, Document> documents = new LinkedHashMap<>();
        for (RegistryDocument row : rows) {
            if (already.contains(row.debtorId())) {
                counts.alreadyVerified++;
                continue;
            }
            Document document = Document.parse(row.document());
            if (document.type() != Document.DocumentType.CNPJ) {
                counts.skipped++;
                newlyAttempted.add(row.debtorId());
                continue;
            }
            documents.put(row.debtorId(), document);
        }
        Map<Document, CompanyRegistration> found = documents.isEmpty() ? Map.of()
                : registry.find(documents.values());
        LocalDate today = DebtViews.today(clock);
        for (Map.Entry<UUID, Document> e : documents.entrySet()) {
            CompanyRegistration registration = found.get(e.getValue());
            if (registration == null || !registration.loadId().equals(snapshot)) {
                counts.notFound++;
                newlyAttempted.add(e.getKey());
                continue;
            }
            CompanyRegistryVerifier.Recorded recorded = verifier.record(e.getKey(), registration, today);
            counts.recorded++;
            if (recorded.verification().getResult() != VerificationResult.ACTIVE) {
                counts.notActive++;
            }
            if (recorded.verification().isNaturalPerson()) {
                counts.naturalPerson++;
            }
            counts.personalDataErased += recorded.personalDataErased();
        }
        return new BatchResult(page.size(), page.getLast(), false);
    }

    private void finish(YearMonth month, Outcome outcome, Counts counts, Payload payload) {
        boolean completed = outcome == Outcome.DONE;
        if (completed) {
            Instant now = Instant.now(clock);
            CompanyRegistryWatermark w = watermarks.findCurrent().orElse(null);
            if (w == null) {
                watermarks.save(new CompanyRegistryWatermark(month, now));
            } else {
                w.advance(month, now);
                watermarks.save(w);
            }
        }
        String trigger = payload == null || payload.trigger() == null ? "unknown" : payload.trigger();
        Map<String, Object> summary = counts.asMap();
        AuditEntry audit = AuditEntry.of("company_verification.requalification_run", "company_registry_watermark",
                        watermarks.findCurrent().map(CompanyRegistryWatermark::getId).orElse(null))
                .meta("referenceMonth", month.toString())
                .meta("trigger", trigger)
                .meta("completed", completed);
        summary.forEach(audit::meta);
        auditTrail.record(audit);
        BusinessEvent event = BusinessEvent.of(BusinessEventTypes.COMPANY_REGISTRY_REQUALIFICATION_COMPLETED)
                .attr("referenceMonth", month.toString())
                .attr("trigger", trigger)
                .attr("completed", completed);
        summary.forEach(event::attr);
        businessEvents.log(event);
        meterRegistry.counter(METRIC_RUN, "outcome", completed ? "completed" : "stopped").increment();
        LOG.atInfo().addKeyValue("referenceMonth", month).addKeyValue("trigger", trigger)
                .addKeyValue("completed", completed).addKeyValue("candidates", counts.candidates)
                .addKeyValue("recorded", counts.recorded).addKeyValue("notFound", counts.notFound)
                .log("Verificação automática da carteira pela base do CNPJ");
    }

    private boolean enabled() {
        return settings.findCurrent().map(CompanyQualificationSettings::legalBasisRegistered).orElse(false);
    }

    /** Contagens da execução (nunca devedor nem documento). */
    static final class Counts {
        int candidates;
        int recorded;
        int notFound;
        int alreadyVerified;
        int skipped;
        int notActive;
        int naturalPerson;
        long personalDataErased;

        void add(Counts o) {
            candidates += o.candidates;
            recorded += o.recorded;
            notFound += o.notFound;
            alreadyVerified += o.alreadyVerified;
            skipped += o.skipped;
            notActive += o.notActive;
            naturalPerson += o.naturalPerson;
            personalDataErased += o.personalDataErased;
        }

        Map<String, Object> asMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("candidates", candidates);
            m.put("recorded", recorded);
            m.put("notFound", notFound);
            m.put("alreadyVerified", alreadyVerified);
            m.put("skipped", skipped);
            m.put("notActive", notActive);
            m.put("naturalPerson", naturalPerson);
            m.put("personalDataErased", personalDataErased);
            return m;
        }
    }
}
