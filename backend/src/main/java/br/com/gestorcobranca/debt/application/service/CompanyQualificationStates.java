package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.out.QualificationStateLock;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationState;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationTransition;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationTransition.Trigger;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.InsolvencyStatus;
import br.com.gestorcobranca.debt.domain.model.PersonType;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationStateRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationTransitionRepository;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.debt.domain.repository.InsolvencyProceedingRepository;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.RegistryContext;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator.Stored;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.events.debt.CompanyQualificationAvailabilityChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorQualificationChanged;
import br.com.gestorcobranca.shared.security.CurrentActor;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Estado guardado da qualificação do devedor PJ (F2.3c-1, ADR 0021): o único que grava
 * {@code debt.company_qualification_state}, sempre pelo {@link CompanyQualificationCalculator} (fonte única do resumo;
 * SEG-20261207-26 e -30). Recalcula na transação de quem chama — verificação manual ou automática, mudança do marcador
 * de insolvência — e na conferência diária (mês ativo da base, carga descartada, versão da regra e preenchimento
 * inicial). Nada é aceito de fora: o recálculo só lê o que está gravado. Sem dado pessoal em métrica ou log.
 */
@Component
class CompanyQualificationStates {

    static final int BATCH = 500;
    static final String METRIC_CHANGED = "debt.company_qualification.state_changed";
    /** Id que nunca existe: a lista de cargas descartadas da consulta nunca fica vazia. */
    private static final UUID NO_LOAD = new UUID(0, 0);

    private final CompanyQualificationStateRepository states;
    private final CompanyQualificationTransitionRepository transitions;
    private final CompanyVerificationRepository verifications;
    private final DebtorRepository debtors;
    private final InsolvencyProceedingRepository proceedings;
    private final CompanyQualificationSettingsRepository settings;
    private final QualificationStateLock lock;
    private final AuditTrail auditTrail;
    private final MeterRegistry meterRegistry;
    private final ApplicationEventPublisher events;
    private final CurrentActor currentActor;
    private final Clock clock;

    CompanyQualificationStates(CompanyQualificationStateRepository states,
                               CompanyQualificationTransitionRepository transitions,
                               CompanyVerificationRepository verifications, DebtorRepository debtors,
                               InsolvencyProceedingRepository proceedings,
                               CompanyQualificationSettingsRepository settings, QualificationStateLock lock,
                               AuditTrail auditTrail, MeterRegistry meterRegistry,
                               ApplicationEventPublisher events, CurrentActor currentActor, Clock clock) {
        this.states = states;
        this.transitions = transitions;
        this.verifications = verifications;
        this.debtors = debtors;
        this.proceedings = proceedings;
        this.settings = settings;
        this.lock = lock;
        this.auditTrail = auditTrail;
        this.meterRegistry = meterRegistry;
        this.events = events;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    /**
     * Recalcula e grava o estado do devedor (na transação de quem chama, com a trava do devedor). Pessoa física e
     * anonimizado ficam de fora. @return o estado gravado, se houver
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<CompanyQualificationState> recompute(UUID debtorId, RegistryScope scope, Trigger trigger) {
        if (trigger != Trigger.MANUAL_VERIFICATION && legalBasisSince().isEmpty()) {
            // base legal retirada: o estado fica como está e não é relido (decisão 2052); a conferência recalcula
            // quando a base voltar
            return states.findByDebtorId(debtorId);
        }
        lock.lock(debtorId);
        Debtor debtor = debtors.findById(debtorId).orElse(null);
        if (debtor == null || debtor.getPersonType() != PersonType.COMPANY || debtor.isAnonymized()) {
            return Optional.empty();
        }
        Stored stored = CompanyQualificationCalculator.stored(effective(debtorId, scope), underInsolvency(debtor),
                new RegistryContext(verifications.findLatestAutomatic(debtorId, scope).orElse(null),
                        scope.activeSnapshot()), DebtViews.today(clock));
        CompanyQualificationState state = states.findByDebtorId(debtorId)
                .orElseGet(() -> new CompanyQualificationState(debtorId));
        CompanyQualificationCalculator.Status from = state.getStatus();
        VerificationResult fromResult = state.getRegistrationResult();
        Boolean fromInsolvency = from == null ? null : state.isInsolvencyActive();
        Instant now = Instant.now(clock);
        boolean changed = state.apply(stored, now);
        states.save(state);
        if (changed) {
            transitions.save(new CompanyQualificationTransition(debtorId, from, state, trigger, now));
            auditTrail.record(AuditEntry.of("company_qualification.state_changed", "debtor", debtorId)
                    .change("status", from, state.getStatus())
                    .change("registrationResult", fromResult, state.getRegistrationResult())
                    .change("insolvencyActive", fromInsolvency, state.isInsolvencyActive())
                    .meta("trigger", trigger));
            // sem assessoria nem devedor: só o gatilho e o resumo novo
            meterRegistry.counter(METRIC_CHANGED, "trigger", trigger.name(), "to", state.getStatus().name())
                    .increment();
            if (from != state.getStatus()) {
                // critério de fila (collection): só o id; o consumidor relê o resumo pela porta (SEG-20261207-31)
                events.publishEvent(new DebtorQualificationChanged(Ids.newId(), currentActor.tenantId(), now, debtorId));
            }
        }
        return Optional.of(state);
    }

    /**
     * Um lote da conferência diária da assessoria corrente (na transação de quem chama): até {@value #BATCH} devedores
     * depois de {@code afterId}, com a trava compartilhada e a releitura do documento (a anonimização espera).
     * @return os ids do lote (vazio = terminou)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> reconcile(RegistryScope scope, UUID afterId) {
        Optional<Instant> legalBasisSince = legalBasisSince();
        if (legalBasisSince.isEmpty()) {
            return List.of();
        }
        Set<UUID> discarded = scope.discardedLoads().isEmpty() ? Set.of(NO_LOAD) : scope.discardedLoads();
        List<UUID> ids = states.findStale(scope.activeSnapshot(), discarded, CompanyQualificationCalculator.VERSION,
                legalBasisSince.get(), afterId, BATCH);
        if (ids.isEmpty()) {
            return ids;
        }
        debtors.lockRegistryDocuments(ids);
        ids.forEach(id -> recompute(id, scope, Trigger.REGISTRY_RECONCILIATION));
        return ids;
    }

    Optional<CompanyQualificationState> find(UUID debtorId) {
        return states.findByDebtorId(debtorId);
    }

    /** Do mais antigo ao mais recente. */
    List<CompanyQualificationTransition> history(UUID debtorId) {
        return transitions.findByDebtorIdOrderByChangedAtAscCreatedAtAsc(debtorId);
    }

    /** Anonimização (na transação do consumidor de {@code DebtorAnonymized}). @return linhas apagadas */
    long forget(UUID debtorId) {
        // mesma trava do recálculo: um recálculo em andamento (que leu o devedor antes da anonimização) termina antes
        // e o que ele gravou é apagado aqui
        lock.lock(debtorId);
        return transitions.deleteByDebtorId(debtorId) + states.deleteByDebtorId(debtorId);
    }

    /**
     * Resumo guardado dos devedores informados que têm estado (porta do critério de fila); quem não tem estado não
     * aparece.
     */
    Map<UUID, CompanyQualificationCalculator.Status> statusesOf(Collection<UUID> debtorIds) {
        Map<UUID, CompanyQualificationCalculator.Status> result = new HashMap<>();
        states.findByDebtorIdIn(debtorIds).forEach(s -> result.put(s.getDebtorId(), s.getStatus()));
        return result;
    }

    /**
     * Fim da conferência da assessoria: com a base legal registrada e ainda sem a marca, o resumo passa a valer como
     * critério (decisão 2059) e o collection relê os casos.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markReconciled(Instant startedAt) {
        settings.findCurrent().filter(s -> s.markStatesReconciled(startedAt, Instant.now(clock))).ifPresent(s -> {
            settings.save(s);
            availabilityChanged(true);
        });
    }

    /** O resumo guardado passou a valer ou deixou de valer como critério na assessoria. */
    void availabilityChanged(boolean available) {
        events.publishEvent(new CompanyQualificationAvailabilityChanged(Ids.newId(), currentActor.tenantId(),
                Instant.now(clock), available));
    }

    /** Desde quando vale a base legal da qualificação; vazio = retirada. */
    private Optional<Instant> legalBasisSince() {
        return settings.findCurrent().filter(CompanyQualificationSettings::legalBasisRegistered)
                .map(CompanyQualificationSettings::getLegalBasisRegisteredAt);
    }

    /** A que vale de cada tipo; mesmo critério da ficha ({@code CompanyQualificationService}). */
    private List<CompanyVerification> effective(UUID debtorId, RegistryScope scope) {
        return Arrays.stream(VerificationKind.values())
                .map(k -> verifications.findEffective(debtorId, k, scope))
                .flatMap(Optional::stream).toList();
    }

    /** Processo ativo na empresa inteira (mesma raiz do CNPJ), como o marcador lido pela ficha. */
    private boolean underInsolvency(Debtor debtor) {
        List<UUID> units = new ArrayList<>();
        units.add(debtor.getId());
        if (debtor.getDocumentRootHash() != null) {
            debtors.findIdsByDocumentRootHash(debtor.getDocumentRootHash()).stream()
                    .filter(id -> !units.contains(id)).forEach(units::add);
        }
        return proceedings.existsByDebtorIdInAndStatus(units, InsolvencyStatus.ACTIVE);
    }
}
