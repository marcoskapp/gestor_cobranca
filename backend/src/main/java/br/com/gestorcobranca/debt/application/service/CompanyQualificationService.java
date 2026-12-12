package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.in.RegistrySnapshot;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.debt.application.port.out.RegistryCheckUsage;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationTransition;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.PersonType;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.model.VerificationSource;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyRegistryAlertRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.RegistryContext;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.Summary;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Qualificação do devedor PJ (docs/negocio/qualificacao-devedor-pj.md): registro manual (F1) e consulta sob demanda à
 * base aberta do CNPJ (F2.2). Cada verificação grava auditoria ({@code company_verification.recorded}, sem a
 * observação), evento de negócio (tipo, fonte, resultado, origem e resumo) e métrica sem devedor; a consulta à base que
 * não acha o CNPJ também é auditada ({@code company_verification.registry_checked}). A ficha registra o acesso no log
 * de acesso. Recuperação judicial e falência não são registradas aqui: o resumo lê o marcador de insolvência (empresa
 * inteira).
 */
@Service
@Transactional
class CompanyQualificationService implements CompanyQualificationUseCases {

    /** Teto de registros por devedor em 24 horas (decisão 1768, SEG-20261202-22). */
    static final int DAILY_LIMIT = 20;
    /** Consultas sob demanda à base do CNPJ por pessoa por minuto, por pessoa por dia e por assessoria por dia (SEG-20261204-54). */
    static final int REGISTRY_CHECKS_PER_MINUTE = 30;
    static final int REGISTRY_CHECKS_PER_DAY = 300;
    static final int REGISTRY_CHECKS_PER_TENANT_DAY = 3_000;
    static final String METRIC_REGISTRY_CHECK = "debt.company_registry.check";

    private final CompanyVerificationRepository verifications;
    private final CompanyQualificationSettingsRepository settingsRepository;
    private final DebtorRepository debtors;
    private final InsolvencyUseCases insolvency;
    private final DebtorVisibility visibility;
    private final CurrentActor currentActor;
    private final AuditTrail auditTrail;
    private final AccessLogger accessLogger;
    private final BusinessEventLogger businessEvents;
    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final CompanyRegistryLookup registry;
    private final CompanyRegistryVerifier verifier;
    private final RegistryCheckUsage registryUsage;
    private final CompanyRegistryAlertRepository alerts;
    private final CompanyRegistryCheckJob registryChecks;
    private final CompanyQualificationStates states;

    CompanyQualificationService(CompanyVerificationRepository verifications,
                                CompanyQualificationSettingsRepository settingsRepository, DebtorRepository debtors,
                                InsolvencyUseCases insolvency,
                                DebtorVisibility visibility, CurrentActor currentActor, AuditTrail auditTrail,
                                AccessLogger accessLogger, BusinessEventLogger businessEvents,
                                MeterRegistry meterRegistry, Clock clock, CompanyRegistryLookup registry,
                                CompanyRegistryVerifier verifier, RegistryCheckUsage registryUsage,
                                CompanyRegistryAlertRepository alerts, CompanyRegistryCheckJob registryChecks,
                                CompanyQualificationStates states) {
        this.states = states;
        this.alerts = alerts;
        this.registryChecks = registryChecks;
        this.registry = registry;
        this.verifier = verifier;
        this.registryUsage = registryUsage;
        this.verifications = verifications;
        this.settingsRepository = settingsRepository;
        this.debtors = debtors;
        this.insolvency = insolvency;
        this.visibility = visibility;
        this.currentActor = currentActor;
        this.auditTrail = auditTrail;
        this.accessLogger = accessLogger;
        this.businessEvents = businessEvents;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public QualificationView ofDebtor(UUID debtorId) {
        Guard.require(debtorId != null, "company_qualification.debtor_required", "Devedor obrigatório");
        Debtor debtor = visibility.requireVisible(debtorId);
        boolean enabled = enabled();
        boolean company = debtor.getPersonType() == PersonType.COMPANY;
        if (!company || debtor.isAnonymized()) {
            // pessoa física não é qualificada; anonimizado: nada a mostrar, mesmo antes de o consumidor apagar
            return new QualificationView(debtorId, company, enabled, false, false, false,
                    new SummaryView(CompanyQualificationCalculator.Status.NOT_VERIFIED.name(), List.of(), false,
                            false, false),
                    false, null, null, List.of(), false, List.of(), List.of());
        }
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(),
                Map.of("resource", "company_qualification", "resourceId", debtorId.toString())));
        InsolvencyUseCases.DebtorInsolvency marker = insolvency.ofDebtor(debtorId);
        boolean insolvencyActive = marker.active() != null;
        LocalDate today = today();
        boolean freeText = currentActor.get().has(Permission.DEBTOR_VIEW);
        Optional<RegistrySnapshot> snapshot = registry.currentSnapshot();
        RegistryScope bound = verifier.currentScope();
        LocalDate active = bound.activeSnapshot();
        RegistryContext context = new RegistryContext(
                verifications.findLatestAutomatic(debtorId, bound).orElse(null), active);
        boolean naturalPerson = context.latestAutomatic() != null && context.latestAutomatic().isNaturalPerson();
        List<CompanyVerification> effectiveList = effective(debtorId, bound);
        Map<VerificationKind, CompanyVerification> effective =
                CompanyQualificationCalculator.latestByKind(effectiveList);
        List<CheckView> checks = Arrays.stream(VerificationKind.values())
                .filter(k -> !naturalPerson || k == VerificationKind.REGISTRATION_STATUS)
                .map(k -> new CheckView(k.name(),
                        effective.containsKey(k) ? view(effective.get(k), today, freeText, bound) : null))
                .toList();
        Summary summary = CompanyQualificationCalculator.summarize(effectiveList, insolvencyActive, context, today);
        boolean canRecord = enabled && currentActor.get().has(Permission.DEBTOR_QUALIFY);
        CompanyVerification ofMonth = context.latestAutomatic() != null && snapshot.isPresent()
                && context.latestAutomatic().getSourceLoadId().equals(snapshot.get().loadId())
                ? context.latestAutomatic() : null;
        List<VerificationView> history = verifications.findTop50ByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(debtorId)
                .stream()
                .filter(v -> !naturalPerson || v.getKind() == VerificationKind.REGISTRATION_STATUS)
                .map(v -> view(v, today, freeText, bound)).toList();
        return new QualificationView(debtorId, true, enabled, canRecord, marker.canManage(), insolvencyActive,
                // já consultada no mês em uso: o botão some (a consulta repetida não traria nada novo)
                summaryView(summary), canRecord && active != null && ofMonth == null,
                snapshot.map(sn -> sn.referenceMonth().toString()).orElse(null),
                ofMonth == null ? null : view(ofMonth, today, freeText, bound),
                // mesmo critério da lista: sem título em cobrança ou insolvência no marcador sai na hora (a varredura
                // diária fecha o alerta)
                alerts.findReviewableByDebtorId(debtorId).stream()
                        .map(a -> CompanyRegistryAlertService.view(a, null)).toList(),
                currentActor.get().has(Permission.DEBTOR_MANAGE) && visibility.hasFullScope(debtorId),
                checks, history);
    }

    @Override
    public VerificationView record(RecordVerificationCommand command) {
        Guard.require(command != null && command.debtorId() != null, "company_qualification.debtor_required",
                "Devedor obrigatório");
        Debtor debtor = visibility.requireVisible(command.debtorId());
        Guard.require(debtor.getPersonType() == PersonType.COMPANY, "company_qualification.not_company",
                "A verificação pública é só para empresa (CNPJ)");
        // trava exclusiva com releitura (decisões 1481/1602; SEG-20261202-21/22): a anonimização simultânea espera este
        // registro (e o consumidor o apaga depois) ou já aparece aqui como anonimizada, e o teto diário é contado sem
        // que outro registro do mesmo devedor passe junto
        debtors.refreshForUpdate(debtor);
        Guard.requireState(!debtor.isAnonymized(), "company_qualification.debtor_anonymized", "Devedor anonimizado");
        if (!enabled()) {
            throw new ConflictException("company_qualification.disabled",
                    "A assessoria ainda não registrou a base legal da verificação de empresas");
        }
        VerificationKind kind = parse(VerificationKind.class, command.kind());
        RegistryScope bound = verifier.currentScope();
        CompanyVerification latestAutomatic = verifications.findLatestAutomatic(debtor.getId(), bound).orElse(null);
        // pessoa natural confirmada pela Receita: só a situação cadastral (decisão do responsável de 05/12/2026; §2)
        if (kind != VerificationKind.REGISTRATION_STATUS && latestAutomatic != null && latestAutomatic.isNaturalPerson()) {
            throw new BusinessRuleException("company_qualification.natural_person",
                    "Empresário individual ou MEI: registre só a situação cadastral");
        }
        Instant now = Instant.now(clock);
        if (verifications.countByDebtorIdAndCreatedAtAfter(debtor.getId(), now.minus(Duration.ofDays(1))) >= DAILY_LIMIT) {
            throw new ConflictException("company_qualification.daily_limit",
                    "Limite de " + DAILY_LIMIT + " verificações por empresa em 24 horas atingido; tente amanhã");
        }
        LocalDate today = today();
        CompanyVerification v = verifications.save(new CompanyVerification(debtor.getId(),
                kind, parse(VerificationSource.class, command.source()),
                parse(VerificationResult.class, command.result()), command.verifiedOn(), command.reputationScore(),
                command.complaintCount(), command.note(), today));
        // estado guardado na mesma transação (F2.3c-1): fonte única do resumo para fila, indicadores e portal
        CompanyQualificationCalculator.Status summary = states.recompute(debtor.getId(), bound,
                        CompanyQualificationTransition.Trigger.MANUAL_VERIFICATION)
                .orElseThrow().getStatus();
        auditTrail.record(AuditEntry.of("company_verification.recorded", "company_verification", v.getId())
                .created("debtorId", v.getDebtorId())
                .created("kind", v.getKind())
                .created("source", v.getSource())
                .created("result", v.getResult())
                .created("verifiedOn", v.getVerifiedOn())
                .created("reputationScore", v.getReputationScore())
                .created("complaintCount", v.getComplaintCount())
                .created("hasNote", v.getNote() != null));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.COMPANY_VERIFICATION_RECORDED)
                .debtor(v.getDebtorId()).reference("company_verification", v.getId())
                .attr("kind", v.getKind())
                .attr("source", v.getSource())
                .attr("result", v.getResult())
                .attr("origin", v.getOrigin())
                .attr("summary", summary));
        meterRegistry.counter(CompanyRegistryVerifier.METRIC_RECORDED, "kind", v.getKind().name(),
                "result", v.getResult().name(), "origin", v.getOrigin().name()).increment();
        return view(v, today, true, bound);
    }

    @Override
    public RegistryCheckView checkRegistry(UUID debtorId) {
        Guard.require(debtorId != null, "company_qualification.debtor_required", "Devedor obrigatório");
        Debtor debtor = visibility.requireVisible(debtorId);
        Guard.require(debtor.getPersonType() == PersonType.COMPANY, "company_qualification.not_company",
                "A consulta à Receita é só para empresa (CNPJ)");
        // mesma trava da F1 (SEG-20261204-53): a anonimização simultânea espera esta consulta ou já aparece aqui
        debtors.refreshForUpdate(debtor);
        Guard.requireState(!debtor.isAnonymized(), "company_qualification.debtor_anonymized", "Devedor anonimizado");
        if (!enabled()) {
            throw new ConflictException("company_qualification.disabled",
                    "A assessoria ainda não registrou a base legal da verificação de empresas");
        }
        // a resposta traz a situação da empresa (de MEI, dado de pessoa natural): acesso registrado como na ficha
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(),
                Map.of("resource", "company_qualification", "resourceId", debtorId.toString(),
                        "action", "registry_check")));
        RegistrySnapshot snapshot = registry.currentSnapshot().orElseThrow(() -> new ConflictException(
                "company_qualification.registry_unavailable", "A base da Receita ainda não está disponível"));
        LocalDate today = today();
        RegistryScope bound = verifier.currentScope();
        String month = snapshot.referenceMonth().toString();
        Optional<CompanyVerification> existing = verifications.findAutomatic(debtor.getId(), snapshot.loadId());
        if (existing.isPresent()) {
            // idempotente no mês, sem consultar de novo (SEG-20261204-49/-54)
            registryCheckMetric("already_verified");
            return new RegistryCheckView("ALREADY_VERIFIED", month, view(existing.get(), today, true, bound));
        }
        countRegistryCheck(today);
        Document document = debtor.document().orElseThrow(() -> new ConflictException(
                "company_qualification.debtor_anonymized", "Devedor anonimizado"));
        CompanyRegistration found = registry.find(List.of(document)).get(document);
        if (found == null || !found.loadId().equals(snapshot.loadId())) {
            // "não encontrado" não vira situação: nada é gravado, mas a consulta fica auditada (§10)
            auditTrail.record(AuditEntry.of("company_verification.registry_checked", "debtor", debtor.getId())
                    .meta("outcome", "NOT_FOUND")
                    .meta("referenceMonth", month));
            registryCheckMetric("not_found");
            return new RegistryCheckView("NOT_FOUND", month, null);
        }
        CompanyRegistryVerifier.Recorded recorded = verifier.record(debtor.getId(), found, today);
        CompanyVerification v = recorded.verification();
        RegistryContext context = new RegistryContext(v, bound.activeSnapshot());
        Summary summary = CompanyQualificationCalculator.summarize(effective(debtor.getId(), bound),
                insolvency.isUnderInsolvency(debtor.getId()), context, today);
        auditTrail.record(AuditEntry.of("company_verification.recorded", "company_verification", v.getId())
                .created("debtorId", v.getDebtorId())
                .created("kind", v.getKind())
                .created("source", v.getSource())
                .created("result", v.getResult())
                .created("verifiedOn", v.getVerifiedOn())
                .created("origin", v.getOrigin())
                .created("sourceSnapshot", v.getSourceSnapshot())
                .created("specialStatus", v.getSpecialStatus())
                .created("legalNature", v.getLegalNature())
                .created("naturalPerson", v.isNaturalPerson())
                .meta("trigger", "on_demand"));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.COMPANY_VERIFICATION_RECORDED)
                .debtor(v.getDebtorId()).reference("company_verification", v.getId())
                .attr("kind", v.getKind())
                .attr("source", v.getSource())
                .attr("result", v.getResult())
                .attr("origin", v.getOrigin())
                .attr("summary", summary.status()));
        registryCheckMetric("found");
        return new RegistryCheckView("FOUND", month, view(v, today, true, bound));
    }

    @Override
    @Transactional(readOnly = true)
    public List<VerificationView> forDataSubject(UUID debtorId) {
        Guard.require(debtorId != null, "company_qualification.debtor_required", "Devedor obrigatório");
        visibility.requireVisible(debtorId);
        LocalDate today = today();
        RegistryScope bound = verifier.currentScope();
        return verifications.findAllByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(debtorId).stream()
                .map(v -> view(v, today, true, bound)).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredStateView> storedStateForDataSubject(UUID debtorId) {
        Guard.require(debtorId != null, "company_qualification.debtor_required", "Devedor obrigatório");
        visibility.requireVisible(debtorId);
        LocalDate today = today();
        return states.find(debtorId).map(s -> new StoredStateView(s.getStatus().name(),
                s.getRegistrationResult() == null ? null : s.getRegistrationResult().name(), s.isInsolvencyActive(),
                s.isStale(today), s.getComputedAt(), states.history(debtorId).stream()
                .map(t -> new StateChangeView(t.getFromStatus() == null ? null : t.getFromStatus().name(),
                        t.getToStatus().name(),
                        t.getRegistrationResult() == null ? null : t.getRegistrationResult().name(),
                        t.isInsolvencyActive(), t.getTrigger().name(), t.getChangedAt()))
                .toList()));
    }

    @Override
    @Transactional(readOnly = true)
    public SettingsView settings() {
        return settingsView(settingsRepository.findCurrent().orElse(null));
    }

    @Override
    public SettingsView registerLegalBasis(String legalBasis, String reference) {
        CompanyQualificationSettings s = settingsRepository.findCurrent().orElseGet(CompanyQualificationSettings::new);
        String previous = s.getLegalBasis();
        String previousReference = s.getLegalBasisReference();
        boolean wasAvailable = s.statesAvailable();
        s.registerLegalBasis(legalBasis, reference, Instant.now(clock), currentActor.actorId());
        settingsRepository.save(s);
        if (wasAvailable) {
            // o resumo volta a valer como critério só depois da conferência seguinte (decisão 2059)
            states.availabilityChanged(false);
        }
        // a referência identifica o documento da avaliação (evidência do art. 10), não é dado pessoal
        auditTrail.record(AuditEntry.of("company_qualification.legal_basis_registered",
                        "company_qualification_settings", s.getId())
                .change("legalBasis", previous, s.getLegalBasis())
                .change("legalBasisReference", previousReference, s.getLegalBasisReference()));
        legalBasisEvent("registered", s.getLegalBasis());
        // a carteira ativa é verificada logo, sem esperar o agendamento do dia seguinte (F2.3; o lote ficou adiado)
        registryChecks.request("legal_basis_registered");
        return settingsView(s);
    }

    @Override
    public SettingsView clearLegalBasis() {
        CompanyQualificationSettings s = settingsRepository.findCurrent().orElse(null);
        if (s == null || !s.legalBasisRegistered()) {
            return settingsView(s);
        }
        String previous = s.getLegalBasis();
        String previousReference = s.getLegalBasisReference();
        boolean wasAvailable = s.statesAvailable();
        s.clearLegalBasis();
        settingsRepository.save(s);
        if (wasAvailable) {
            // sem base legal, os critérios não leem o resumo guardado (decisão 2052)
            states.availabilityChanged(false);
        }
        auditTrail.record(AuditEntry.of("company_qualification.legal_basis_cleared",
                        "company_qualification_settings", s.getId())
                .change("legalBasis", previous, null)
                .change("legalBasisReference", previousReference, null));
        legalBasisEvent("cleared", previous);
        return settingsView(s);
    }

    /** Anonimização do devedor: apaga as verificações (consumidor de {@code DebtorAnonymized}). */
    void forget(UUID debtorId) {
        long alertsDeleted = alerts.deleteByDebtorId(debtorId);
        long deleted = verifications.deleteByDebtorId(debtorId);
        long stateDeleted = states.forget(debtorId);
        if (deleted > 0 || alertsDeleted > 0 || stateDeleted > 0) {
            auditTrail.record(AuditEntry.of("company_verification.anonymized", "debtor", debtorId)
                    .meta("verifications", deleted)
                    .meta("alerts", alertsDeleted)
                    .meta("qualificationState", stateDeleted));
        }
    }

    /**
     * A que vale de cada tipo (no máximo cinco linhas): o que o resumo precisa. Automática de mês posterior ao ativo
     * (a base voltou ao mês anterior) não conta (decisão do responsável de 05/12/2026).
     */
    private List<CompanyVerification> effective(UUID debtorId, RegistryScope bound) {
        return Arrays.stream(VerificationKind.values())
                .map(k -> verifications.findEffective(debtorId, k, bound))
                .flatMap(Optional::stream).toList();
    }

    /** Conta a consulta e recusa acima do limite (a recusa desfaz a contagem com a transação). */
    private void countRegistryCheck(LocalDate today) {
        RegistryCheckUsage.Usage usage = registryUsage.increment(currentActor.actorId(),
                Instant.now(clock).truncatedTo(ChronoUnit.MINUTES), today);
        if (usage.actorMinute() > REGISTRY_CHECKS_PER_MINUTE || usage.actorDay() > REGISTRY_CHECKS_PER_DAY
                || usage.tenantDay() > REGISTRY_CHECKS_PER_TENANT_DAY) {
            registryCheckMetric("limited");
            throw new ConflictException("company_qualification.registry_check_limit",
                    "Limite de consultas à Receita atingido; tente mais tarde");
        }
    }

    private void registryCheckMetric(String outcome) {
        meterRegistry.counter(METRIC_REGISTRY_CHECK, "outcome", outcome).increment();
    }

    private boolean enabled() {
        return settingsRepository.findCurrent().map(CompanyQualificationSettings::legalBasisRegistered).orElse(false);
    }

    private void legalBasisEvent(String action, String basis) {
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.COMPANY_QUALIFICATION_LEGAL_BASIS_CHANGED)
                .attr("action", action).attr("legalBasis", basis));
    }

    private LocalDate today() {
        return DebtViews.today(clock);
    }

    private static VerificationView view(CompanyVerification v, LocalDate today, boolean freeText, RegistryScope bound) {
        RegistryDetails registry = !v.isAutomatic() ? null : new RegistryDetails(
                YearMonth.from(v.getSourceSnapshot()).toString(), v.getStatusDate(),
                v.getSpecialStatus() == null ? null : v.getSpecialStatus().name(), v.getSpecialStatusDate(),
                v.getLegalNature(), v.isNaturalPerson(), v.getOpenedOn(), v.getMainCnae(),
                !bound.counts(v));
        return new VerificationView(v.getId(), v.getKind().name(), v.getSource().name(), v.getResult().name(),
                v.getVerifiedOn(), CompanyQualificationCalculator.isStale(v, today), freeText ? v.getNote() : null,
                v.getReputationScore(), v.getComplaintCount(), v.getCreatedAt(), v.getOrigin().name(), registry);
    }

    private static SummaryView summaryView(Summary s) {
        return new SummaryView(s.status().name(), s.reasons().stream().map(Enum::name).toList(), s.stale(),
                s.divergent(), s.naturalPerson());
    }

    private static SettingsView settingsView(CompanyQualificationSettings s) {
        if (s == null) {
            return new SettingsView(false, null, null, null);
        }
        return new SettingsView(s.legalBasisRegistered(), s.getLegalBasis(), s.getLegalBasisReference(),
                s.getLegalBasisRegisteredAt());
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessRuleException("company_qualification.invalid_combination",
                    "Tipo, fonte ou resultado inválido");
        }
    }
}
