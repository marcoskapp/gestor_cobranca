package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.PersonType;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.model.VerificationSource;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.Summary;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Qualificação do devedor PJ, fase F1 (docs/negocio/qualificacao-devedor-pj.md). Cada verificação grava auditoria
 * ({@code company_verification.recorded}, sem a observação), evento de negócio (tipo, fonte, resultado e resumo) e
 * métrica sem devedor. A consulta registra o acesso no log de acesso. Recuperação judicial e falência não são
 * registradas aqui: o resumo lê o marcador de insolvência (empresa inteira).
 */
@Service
@Transactional
class CompanyQualificationService implements CompanyQualificationUseCases {

    /** Teto de registros por devedor em 24 horas (decisão 1768, SEG-20261202-22). */
    static final int DAILY_LIMIT = 20;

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

    CompanyQualificationService(CompanyVerificationRepository verifications,
                                CompanyQualificationSettingsRepository settingsRepository, DebtorRepository debtors,
                                InsolvencyUseCases insolvency,
                                DebtorVisibility visibility, CurrentActor currentActor, AuditTrail auditTrail,
                                AccessLogger accessLogger, BusinessEventLogger businessEvents,
                                MeterRegistry meterRegistry, Clock clock) {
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
                    new SummaryView(CompanyQualificationCalculator.Status.NOT_VERIFIED.name(), List.of(), false),
                    List.of(), List.of());
        }
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(),
                Map.of("resource", "company_qualification", "resourceId", debtorId.toString())));
        InsolvencyUseCases.DebtorInsolvency marker = insolvency.ofDebtor(debtorId);
        boolean insolvencyActive = marker.active() != null;
        LocalDate today = today();
        boolean freeText = currentActor.get().has(Permission.DEBTOR_VIEW);
        List<CompanyVerification> latestList = latest(debtorId);
        Map<VerificationKind, CompanyVerification> latest = CompanyQualificationCalculator.latestByKind(latestList);
        List<CheckView> checks = Arrays.stream(VerificationKind.values())
                .map(k -> new CheckView(k.name(), latest.containsKey(k) ? view(latest.get(k), today, freeText) : null))
                .toList();
        Summary summary = CompanyQualificationCalculator.summarize(latestList, insolvencyActive, today);
        boolean canRecord = enabled && currentActor.get().has(Permission.DEBTOR_QUALIFY);
        return new QualificationView(debtorId, true, enabled, canRecord, marker.canManage(), insolvencyActive,
                summaryView(summary), checks,
                verifications.findTop50ByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(debtorId).stream()
                        .map(v -> view(v, today, freeText)).toList());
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
        Instant now = Instant.now(clock);
        if (verifications.countByDebtorIdAndCreatedAtAfter(debtor.getId(), now.minus(Duration.ofDays(1))) >= DAILY_LIMIT) {
            throw new ConflictException("company_qualification.daily_limit",
                    "Limite de " + DAILY_LIMIT + " verificações por empresa em 24 horas atingido; tente amanhã");
        }
        LocalDate today = today();
        CompanyVerification v = verifications.save(new CompanyVerification(debtor.getId(),
                parse(VerificationKind.class, command.kind()), parse(VerificationSource.class, command.source()),
                parse(VerificationResult.class, command.result()), command.verifiedOn(), command.reputationScore(),
                command.complaintCount(), command.note(), today));
        List<CompanyVerification> forSummary = new ArrayList<>(latest(debtor.getId()));
        forSummary.add(v);
        Summary summary = CompanyQualificationCalculator.summarize(forSummary,
                insolvency.isUnderInsolvency(debtor.getId()), today);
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
                .attr("summary", summary.status()));
        meterRegistry.counter("debt.company_verification.recorded", "kind", v.getKind().name(),
                "result", v.getResult().name()).increment();
        return view(v, today, true);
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
        s.registerLegalBasis(legalBasis, reference, Instant.now(clock), currentActor.actorId());
        settingsRepository.save(s);
        // a referência identifica o documento da avaliação (evidência do art. 10), não é dado pessoal
        auditTrail.record(AuditEntry.of("company_qualification.legal_basis_registered",
                        "company_qualification_settings", s.getId())
                .change("legalBasis", previous, s.getLegalBasis())
                .change("legalBasisReference", previousReference, s.getLegalBasisReference()));
        legalBasisEvent("registered", s.getLegalBasis());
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
        s.clearLegalBasis();
        settingsRepository.save(s);
        auditTrail.record(AuditEntry.of("company_qualification.legal_basis_cleared",
                        "company_qualification_settings", s.getId())
                .change("legalBasis", previous, null)
                .change("legalBasisReference", previousReference, null));
        legalBasisEvent("cleared", previous);
        return settingsView(s);
    }

    /** Anonimização do devedor: apaga as verificações (consumidor de {@code DebtorAnonymized}). */
    void forget(UUID debtorId) {
        long deleted = verifications.deleteByDebtorId(debtorId);
        if (deleted > 0) {
            auditTrail.record(AuditEntry.of("company_verification.anonymized", "debtor", debtorId)
                    .meta("verifications", deleted));
        }
    }

    /** A mais recente de cada tipo (no máximo cinco linhas): o que o resumo precisa. */
    private List<CompanyVerification> latest(UUID debtorId) {
        return Arrays.stream(VerificationKind.values())
                .map(k -> verifications.findFirstByDebtorIdAndKindOrderByVerifiedOnDescCreatedAtDesc(debtorId, k))
                .flatMap(Optional::stream).toList();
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

    private static VerificationView view(CompanyVerification v, LocalDate today, boolean freeText) {
        return new VerificationView(v.getId(), v.getKind().name(), v.getSource().name(), v.getResult().name(),
                v.getVerifiedOn(), CompanyQualificationCalculator.isStale(v, today), freeText ? v.getNote() : null,
                v.getReputationScore(), v.getComplaintCount(), v.getCreatedAt());
    }

    private static SummaryView summaryView(Summary s) {
        return new SummaryView(s.status().name(), s.reasons().stream().map(Enum::name).toList(), s.stale());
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
