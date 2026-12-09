package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries.CaseStanding;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorDebtorCaseQueries;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.Portfolio;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.Situation;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleListItem;
import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.creditorportal.domain.service.DebtorTimelineMerge;
import br.com.gestorcobranca.creditorportal.domain.service.TitleSituationRule;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorDebtorRequestQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries.DebtorAnchor;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries.DebtorTitles;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries.TitleRef;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries.CreditorTitle;
import br.com.gestorcobranca.legal.application.port.in.creditor.CreditorLegalQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries.AgreementProgress;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.crypto.FieldEncryptor;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.domain.RetryLaterException;
import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import br.com.gestorcobranca.shared.persistence.ReadDeadline;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020). <b>Sem transação própria</b>, como a consulta de títulos: cada porta
 * {@code :: creditor} roda na própria transação somente leitura com o tempo limite das fontes do portal, e a falha
 * técnica de uma deixa só a sua parte indisponível.
 * <p>
 * Abertura ({@link #open}): permissão (403), título âncora visível e titular não eliminado (o mesmo 404 para outro
 * credor, inexistente ou eliminado; {@code SCOPE_DENIED} para outro credor), a cota diária da pessoa e a do credor numa
 * transação curta só delas (teto na própria instrução; sem vaga em qualquer uma nada é contado; espera curta pela linha,
 * 429 {@code creditor_portal.busy}), e então a leitura, o {@code SENSITIVE_DATA_VIEWED} e o passe da abertura. Falha
 * técnica na leitura obrigatória (o devedor no debt) devolve as duas vagas.
 * <p>
 * Linha do tempo ({@link #timeline}): montada na leitura, uma fonte por tipo, com orçamento total
 * ({@code app.creditor-portal.debtor-timeline-budget}, padrão 4 s; decisão 2022): a página roda dentro de
 * {@link ReadDeadline#within}, então cada consulta das portas tem como teto o que resta do orçamento (consulta que
 * passa dele é cancelada pelo banco e a fonte fica {@code unavailable}); esgotado, as fontes restantes ficam
 * {@code unavailable} sem rodar. Com qualquer fonte fora do ar a página não traz cursor (a tela oferece "Tentar
 * novamente" com o mesmo cursor). O cursor é cifrado e amarrado à pessoa e ao título âncora (SEG-20261208-21). Nada de
 * dado pessoal em log, métrica ou evento: só fonte, classe do erro e duração.
 */
@Service
class CreditorDebtorAnalysisService implements CreditorDebtorAnalysisUseCases {

    private static final Logger LOG = LoggerFactory.getLogger(CreditorDebtorAnalysisService.class);
    static final String QUOTA = "DEBTOR_ANALYSIS";
    static final String VIEW_PURPOSE = "creditor_portal.debtor_view";
    static final String RESOURCE = "debtor_analysis";
    /** Prefixo do conteúdo cifrado do cursor da linha do tempo (versão do formato). */
    private static final String CURSOR_VERSION = "c1";
    /** Finalidade do token selado do cursor ({@code FieldEncryptor#seal}; SEG-20261208-22). */
    static final String CURSOR_PURPOSE = "creditor_portal.debtor_timeline_cursor";

    /** Fontes da linha do tempo, na ordem em que rodam (e o tipo de cada uma). */
    enum Source {
        TITLES("TITLES"), CASES("ATTENDANCE", "DISPUTES"), AGREEMENTS("AGREEMENTS"), PAYMENTS("PAYMENTS"),
        REQUESTS("REQUESTS"), LEGAL("LEGAL");

        final Set<String> types;

        Source(String... types) {
            this.types = Set.of(types);
        }
    }

    private final CreditorDebtorQueries debtors;
    private final CreditorCaseQueries cases;
    private final CreditorDebtorCaseQueries debtorCases;
    private final CreditorAgreementQueries agreements;
    private final CreditorDebtorAgreementQueries debtorAgreements;
    private final CreditorDebtorPaymentQueries payments;
    private final CreditorDebtorRequestQueries requests;
    private final CreditorLegalQueries legal;
    private final UsageQuotas quotas;
    private final AccessScope accessScope;
    private final AccessLogger accessLogger;
    private final CurrentActor currentActor;
    private final CreditorPortalMetrics metrics;
    private final BlindIndex blindIndex;
    private final FieldEncryptor encryptor;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final int personDailyLimit;
    private final int creditorDailyLimit;
    private final Duration budget;
    private LongSupplier nanoTime = System::nanoTime;

    @Autowired
    CreditorDebtorAnalysisService(CreditorDebtorQueries debtors, CreditorCaseQueries cases,
                                  CreditorDebtorCaseQueries debtorCases, CreditorAgreementQueries agreements,
                                  CreditorDebtorAgreementQueries debtorAgreements, CreditorDebtorPaymentQueries payments,
                                  CreditorDebtorRequestQueries requests, CreditorLegalQueries legal, UsageQuotas quotas,
                                  AccessScope accessScope, AccessLogger accessLogger, CurrentActor currentActor,
                                  CreditorPortalMetrics metrics, BlindIndex blindIndex, FieldEncryptor encryptor,
                                  Clock clock,
                                  PlatformTransactionManager transactionManager,
                                  @Value("${app.creditor-portal.debtor-analysis-daily-limit:50}") int personDailyLimit,
                                  @Value("${app.creditor-portal.debtor-analysis-creditor-daily-limit:300}")
                                  int creditorDailyLimit,
                                  @Value("${app.creditor-portal.debtor-timeline-budget:PT4S}") Duration budget) {
        if (personDailyLimit < 1 || creditorDailyLimit < 1) {
            throw new IllegalArgumentException("Cotas da ficha do devedor precisam ser positivas");
        }
        if (budget.isNegative() || budget.isZero()) {
            throw new IllegalArgumentException("app.creditor-portal.debtor-timeline-budget precisa ser positivo");
        }
        this.debtors = debtors;
        this.cases = cases;
        this.debtorCases = debtorCases;
        this.agreements = agreements;
        this.debtorAgreements = debtorAgreements;
        this.payments = payments;
        this.requests = requests;
        this.legal = legal;
        this.quotas = quotas;
        this.accessScope = accessScope;
        this.accessLogger = accessLogger;
        this.currentActor = currentActor;
        this.metrics = metrics;
        this.blindIndex = blindIndex;
        this.encryptor = encryptor;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.personDailyLimit = personDailyLimit;
        this.creditorDailyLimit = creditorDailyLimit;
        this.budget = budget;
    }

    /** Relógio da medição do orçamento (testes). */
    void useNanoTime(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    // ------------------------------------------------------------------ abertura

    @Override
    public DebtorAnalysis open(UUID titleId) {
        // dentro de uma transação externa a "transação curta" das cotas se juntaria a ela e as linhas ficariam travadas
        // durante as leituras (SEG-20261207-61): falha alto em vez de degradar
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("open não pode rodar dentro de transação externa");
        }
        Actor actor = requireActor();
        DebtorAnchor anchor = anchor(titleId);
        UUID creditorId = creditorOf(actor);
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        LocalDate today = now.toLocalDate();
        consumeQuotas(actor, creditorId, today, now);

        DebtorTitles titles;
        try {
            titles = debtors.titles(anchor.debtorId(), null);
        } catch (RuntimeException e) {
            refund(actor, creditorId, today);
            throw e;
        }
        metrics.titleRead(RESOURCE);
        // o registro nunca leva nome, documento ou o devedor interno: só origem, recurso, o título âncora e o credor
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, actor, Map.of(
                "origin", "creditor_portal", "resource", RESOURCE, "resourceId", titleId.toString(),
                "creditorId", creditorId.toString())));

        List<String> unavailable = new ArrayList<>();
        DebtorTitlePage page = page(titles, unavailable, anchor.visibleUntil() != null);
        Optional<CreditorDebtorAgreementQueries.ActiveAgreement> active = source("AGREEMENTS", "agreements",
                unavailable, () -> debtorAgreements.activeOf(anchor.debtorId(), anchor.visibleUntil()));
        Optional<LocalDate> lastAttended = source("ATTENDANCE", "attendance", unavailable,
                () -> debtorCases.lastAttendedOn(anchor.debtorId(), anchor.visibleUntil()));
        Indicators indicators = new Indicators(titles.openBalance(), titles.inCollection(), titles.total(),
                active == null ? null : active.map(a -> new ActiveAgreement(a.installmentCount(), a.paidCount(),
                        a.titleId())).orElse(null),
                lastAttended == null ? null : lastAttended.orElse(null));
        return new DebtorAnalysis(titleId, anchor.documentMasked(), anchor.company(),
                actor.has(Permission.CREDITOR_DEBTOR_NAME_VIEW), indicators, page, anchor.visibleUntil(),
                List.copyOf(new LinkedHashSet<>(unavailable)), viewToken(actor, titleId, today), anchor.reference(),
                anchor.referenceMasked());
    }

    @Override
    public DebtorTitlePage titles(UUID titleId, String viewToken, String cursor) {
        Actor actor = requireActor();
        requireViewToken(actor, titleId, viewToken);
        DebtorAnchor anchor = anchor(titleId);
        metrics.titleRead("debtor_titles");
        return page(debtors.titles(anchor.debtorId(), cursor), new ArrayList<>(), anchor.visibleUntil() != null);
    }

    // ------------------------------------------------------------------ linha do tempo

    @Override
    public DebtorTimeline timeline(UUID titleId, String viewToken, TimelineFilter filter, String cursor) {
        long started = nanoTime.getAsLong();
        Actor actor = requireActor();
        requireViewToken(actor, titleId, viewToken);
        // cada consulta das portas tem como teto o que resta do orçamento (decisão 2022)
        return ReadDeadline.within(budget, () -> timeline(started, actor, titleId, filter, cursor));
    }

    private DebtorTimeline timeline(long started, Actor actor, UUID titleId, TimelineFilter filter, String cursor) {
        TimelineFilter f = filter == null ? new TimelineFilter(null, null, null, null, null) : filter;
        Set<String> types = f.types() == null || f.types().isEmpty() ? TYPES : Set.copyOf(f.types());
        Guard.require(TYPES.containsAll(types), "debtor_timeline.type_invalid", "Tipo de evento inválido");
        String period = f.period() == null || f.period().isBlank() ? "LAST_12_MONTHS" : f.period();
        Guard.require(PERIODS.contains(period), "debtor_timeline.period_invalid", "Período inválido");
        DebtorTimelineMerge.Position after = position(actor, titleId, cursor);
        LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        LocalDate from;
        LocalDate until = today;
        if ("CUSTOM".equals(period)) {
            Guard.require(f.from() != null, "debtor_timeline.from_required", "Informe o início do período");
            until = f.to() == null ? today : f.to();
            Guard.require(!f.from().isAfter(until), "debtor_timeline.period_order",
                    "O início do período precisa ser antes do fim");
            Guard.require(!until.isAfter(today), "debtor_timeline.period_future",
                    "O fim do período não pode ser depois de hoje");
        }

        DebtorAnchor anchor = anchor(titleId);
        UUID debtorId = anchor.debtorId();
        // títulos todos devolvidos ao credor: os fatos param na última devolução (decisão do responsável, item 7)
        if (anchor.visibleUntil() != null && anchor.visibleUntil().isBefore(until)) {
            until = anchor.visibleUntil();
        }
        from = switch (period) {
            case "ALL" -> null;
            case "CUSTOM" -> f.from();
            // 12 meses até o fim visível: com o corte da devolução, os 12 meses que antecedem o corte (decisão 2023)
            default -> until.minusMonths(12);
        };
        metrics.titleRead("debtor_timeline");
        if (from != null && from.isAfter(until)) {
            return new DebtorTimeline(List.of(), null, List.of(), from, until);
        }

        List<String> unavailable = new ArrayList<>();
        List<List<Fact>> sources = new ArrayList<>();
        Set<UUID> titleIds = null;
        if (f.portfolioId() != null && types.contains("REQUESTS")) {
            // o creditorrequest não tem carteira: os pedidos filtram pelos títulos do devedor na carteira
            titleIds = timed(started, "REQUESTS", "portfolio_titles", unavailable, () -> debtors.titleIdsIn(debtorId,
                    f.portfolioId()));
        }
        boolean exhausted = false;
        for (Source s : Source.values()) {
            Set<String> wanted = s.types.stream().filter(types::contains).collect(Collectors.toSet());
            if (wanted.isEmpty()) {
                continue;
            }
            if (exhausted || elapsed(started).compareTo(budget) >= 0) {
                if (!exhausted) {
                    metrics.debtorTimelineBudgetExhausted();
                    exhausted = true;
                }
                wanted.forEach(unavailable::add);
                metrics.debtorSourceUnavailable(s.name().toLowerCase(Locale.ROOT));
                continue;
            }
            if (s == Source.REQUESTS && f.portfolioId() != null && titleIds == null) {
                // os títulos da carteira não vieram (já marcados indisponíveis): sem eles o filtro não vale
                continue;
            }
            TimelineQuery query = new TimelineQuery(from, until, after == null ? null
                    : new TimelineQuery.Position(after.occurredOn(), after.kindRank(), after.itemId()),
                    kinds(s, wanted), f.portfolioId(), s == Source.REQUESTS ? titleIds : null, TIMELINE_PAGE + 1);
            List<Fact> facts = readSource(s, debtorId, query, wanted, unavailable);
            if (facts != null) {
                sources.add(facts);
            }
        }

        DebtorTimelineMerge.Page<Fact> merged = DebtorTimelineMerge.merge(sources, TIMELINE_PAGE);
        List<TimelineItem> items = withReferences(started, debtorId, merged.items());
        metrics.debtorTimeline(elapsed(started));
        List<String> down = List.copyOf(new LinkedHashSet<>(unavailable));
        return new DebtorTimeline(items, down.isEmpty() && merged.next() != null
                ? sealCursor(actor, titleId, merged.next()) : null, down, from, until);
    }

    /** Item lido de uma fonte, com a posição na linha do tempo. */
    record Fact(LocalDate occurredOn, int kindRank, UUID itemId, TimelineItem item)
            implements DebtorTimelineMerge.Key {
    }

    private List<Fact> readSource(Source s, UUID debtorId, TimelineQuery q, Set<String> wanted,
                                  List<String> unavailable) {
        try {
            return switch (s) {
                case TITLES -> debtors.timeline(debtorId, q).stream().map(e -> new Fact(e.occurredOn(), e.kindRank(),
                        e.itemId(), item(e.occurredOn(), "TITLES", e.kind(), e.titleId(), e.reference(), e.masked(),
                        null, null, null, e.suspension(), null, null, null, null, null, false))).toList();
                case CASES -> debtorCases.timeline(debtorId, q).stream().map(e -> new Fact(e.occurredOn(),
                        e.kindRank(), e.itemId(), item(e.occurredOn(),
                        "ATTENDED".equals(e.kind()) ? "ATTENDANCE" : "DISPUTES", e.kind(), e.titleId(), null, false,
                        null, null, null, null, null, null, null, null, e.disputeId(), false))).toList();
                case AGREEMENTS -> debtorAgreements.timeline(debtorId, q).stream().map(e -> new Fact(e.occurredOn(),
                        e.kindRank(), e.itemId(), item(e.occurredOn(), "AGREEMENTS", e.kind(), e.titleId(), null,
                        false, e.total(), e.installmentNumber(), e.installmentCount(), null, null, null, null, null,
                        null, false))).toList();
                case PAYMENTS -> payments.timeline(debtorId, q).stream().map(e -> new Fact(e.occurredOn(),
                        e.kindRank(), e.itemId(), item(e.occurredOn(), "PAYMENTS", e.kind(), e.titleId(), null, false,
                        e.amount(), null, null, "PAYMENT_REPORTED".equals(e.kind()) ? e.reportStatus()
                                : e.receivedBy(), null, null, null, null, null, false))).toList();
                case REQUESTS -> requests.timeline(debtorId, q).stream().map(e -> new Fact(e.occurredOn(),
                        e.kindRank(), e.itemId(), item(e.occurredOn(), "REQUESTS", e.kind(), e.titleId(), null, false,
                        null, null, null, e.location(), e.requestId(), e.protocol(), e.theme(), e.situation(), null,
                        e.sentByYou()))).toList();
                case LEGAL -> legal.timeline(debtorId, q).stream().map(e -> new Fact(e.occurredOn(), e.kindRank(),
                        e.itemId(), item(e.occurredOn(), "LEGAL", e.kind(), e.titleId(), null, false, null, null, null,
                        null, null, null, null, null, null, false))).toList();
            };
        } catch (TemporarilyUnavailableException | DataAccessException | TransactionException e) {
            LOG.atWarn().addKeyValue("source", s.name()).addKeyValue("error", e.getClass().getSimpleName())
                    .log("Fonte da ficha do devedor no portal do credor indisponível");
            metrics.debtorSourceUnavailable(s.name().toLowerCase(Locale.ROOT));
            unavailable.addAll(wanted);
            return null;
        }
    }

    private static TimelineItem item(LocalDate on, String type, String kind, UUID titleId, String reference,
                                     boolean masked, BigDecimal amount, Integer number, Integer count, String detail,
                                     UUID requestId, String protocol, String theme, String situation, UUID disputeId,
                                     boolean byYou) {
        return new TimelineItem(on, type, kind, titleId, reference, masked, amount, number, count, detail, requestId,
                protocol, theme, situation, disputeId, byYou);
    }

    /** Tipos do dono pedidos: o collection responde por atendimentos e contestações; os demais, por tudo. */
    private static Set<String> kinds(Source s, Set<String> wanted) {
        return switch (s) {
            case TITLES -> EnumSet.allOf(CreditorDebtorQueries.Kind.class).stream().map(Enum::name)
                    .collect(Collectors.toSet());
            case CASES -> {
                Set<String> k = new HashSet<>();
                if (wanted.contains("ATTENDANCE")) {
                    k.add(CreditorDebtorCaseQueries.Kind.ATTENDED.name());
                }
                if (wanted.contains("DISPUTES")) {
                    k.add(CreditorDebtorCaseQueries.Kind.DISPUTE_OPENED.name());
                    k.add(CreditorDebtorCaseQueries.Kind.DISPUTE_CLOSED.name());
                }
                yield k;
            }
            case AGREEMENTS -> EnumSet.allOf(CreditorDebtorAgreementQueries.Kind.class).stream().map(Enum::name)
                    .collect(Collectors.toSet());
            case PAYMENTS -> EnumSet.allOf(CreditorDebtorPaymentQueries.Kind.class).stream().map(Enum::name)
                    .collect(Collectors.toSet());
            case REQUESTS -> EnumSet.allOf(CreditorDebtorRequestQueries.Kind.class).stream().map(Enum::name)
                    .collect(Collectors.toSet());
            case LEGAL -> EnumSet.allOf(CreditorLegalQueries.Kind.class).stream().map(Enum::name)
                    .collect(Collectors.toSet());
        };
    }

    /**
     * Referência dos títulos citados pelos itens de outras fontes (uma leitura no debt, dentro do orçamento); sem ela o
     * item fica sem a referência, mas com o link ao título.
     */
    private List<TimelineItem> withReferences(long started, UUID debtorId, List<Fact> facts) {
        Set<UUID> missing = facts.stream().map(Fact::item).filter(i -> i.titleId() != null && i.reference() == null)
                .map(TimelineItem::titleId).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<UUID, TitleRef> refs = Map.of();
        if (!missing.isEmpty() && elapsed(started).compareTo(budget) < 0) {
            Map<UUID, TitleRef> read = timed(started, "TITLES", "references", new ArrayList<>(),
                    () -> debtors.references(debtorId, missing));
            refs = read == null ? Map.of() : read;
        }
        List<TimelineItem> out = new ArrayList<>(facts.size());
        for (Fact fact : facts) {
            TimelineItem i = fact.item();
            TitleRef ref = i.titleId() == null || i.reference() != null ? null : refs.get(i.titleId());
            out.add(ref == null ? i : new TimelineItem(i.occurredOn(), i.type(), i.kind(), i.titleId(),
                    ref.reference(), ref.masked(), i.amount(), i.installmentNumber(), i.installmentCount(),
                    i.detail(), i.requestId(), i.protocol(), i.theme(), i.situation(), i.disputeId(), i.byYou()));
        }
        return List.copyOf(out);
    }

    // ------------------------------------------------------------------ apoio

    private Actor requireActor() {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        // a ficha é parte da consulta de títulos: sem a visão geral do portal não abre (nem gasta a cota)
        accessScope.requirePermission(Permission.CREDITOR_PORTAL_OVERVIEW);
        accessScope.requirePermission(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        return actor;
    }

    private static UUID creditorOf(Actor actor) {
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /** Âncora visível e titular não eliminado; senão o mesmo 404 (o dono registra {@code SCOPE_DENIED}). */
    private DebtorAnchor anchor(UUID titleId) {
        return debtors.anchor(titleId).filter(a -> !a.anonymized())
                .orElseThrow(() -> new ResourceNotFoundException("Título", titleId));
    }

    /**
     * As duas cotas numa transação curta só delas: primeiro a da pessoa, depois a do credor (ordem fixa das travas).
     * Sem vaga em qualquer uma, a transação é desfeita (nada é contado) e a resposta é 429 até a meia-noite.
     */
    private void consumeQuotas(Actor actor, UUID creditorId, LocalDate today, ZonedDateTime now) {
        String refused;
        try {
            refused = transaction.execute(status -> {
                if (quotas.consume(actor.tenantId(), actor.id(), QUOTA, today, personDailyLimit).isEmpty()) {
                    status.setRollbackOnly();
                    return "person";
                }
                if (quotas.consumeForCreditor(actor.tenantId(), creditorId, QUOTA, today, creditorDailyLimit)
                        .isEmpty()) {
                    status.setRollbackOnly();
                    return "creditor";
                }
                return null;
            });
        } catch (RetryLaterException e) {
            metrics.quotaBusy("debtor_analysis");
            throw e;
        }
        if (refused == null) {
            return;
        }
        boolean person = "person".equals(refused);
        metrics.quotaRefused(person ? "debtor_analysis" : "debtor_analysis_creditor");
        accessLogger.log(AccessEvent.of(AccessEventType.RATE_LIMITED, actor, Map.of("operation", RESOURCE,
                "limit", String.valueOf(person ? personDailyLimit : creditorDailyLimit),
                "scope", person ? "creditor_quota" : "creditor_quota_shared")));
        long seconds = Duration.between(now, today.plusDays(1).atStartOfDay(TimeConfig.BUSINESS_ZONE)).toSeconds();
        throw new LimitExceededException(person ? "creditor_portal.debtor_analysis_quota"
                : "creditor_portal.debtor_analysis_creditor_quota", person
                ? "Você chegou ao limite diário de fichas de devedor abertas. Tente de novo amanhã."
                : "Seu time chegou ao limite diário de fichas de devedor abertas. Tente de novo amanhã.", seconds);
    }

    /** Devolve as duas vagas quando a ficha não chegou a ser mostrada; falha na devolução não muda a resposta. */
    private void refund(Actor actor, UUID creditorId, LocalDate today) {
        try {
            transaction.execute(status -> {
                quotas.refund(actor.tenantId(), actor.id(), QUOTA, today);
                quotas.refundForCreditor(actor.tenantId(), creditorId, QUOTA, today);
                return null;
            });
        } catch (RuntimeException e) {
            LOG.atWarn().addKeyValue("error", e.getClass().getSimpleName())
                    .log("Consumo da cota da ficha do devedor no portal do credor não devolvido");
        }
    }

    /** Passe da abertura: HMAC da pessoa, do título âncora e do dia (vale até a meia-noite; nada guardado). */
    private String viewToken(Actor actor, UUID titleId, LocalDate day) {
        return blindIndex.of(actor.tenantId(), VIEW_PURPOSE, actor.id() + "|" + titleId + "|" + day);
    }

    private void requireViewToken(Actor actor, UUID titleId, String token) {
        LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        String expected = viewToken(actor, titleId, today);
        if (token == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                token.getBytes(StandardCharsets.US_ASCII))) {
            throw new ConflictException("creditor_portal.debtor_view_expired",
                    "Abra a ficha do devedor de novo para continuar.");
        }
    }

    /**
     * Cursor opaco da linha do tempo (SEG-20261208-21): a posição ({@code dia|tipo|id}, que pode ser o id de uma
     * contestação ou de um pedido) vai selada com AES-GCM ({@link FieldEncryptor#seal}, finalidade própria, amarrada à assessoria) junto com a
     * pessoa e o título âncora; em base64url para caber na URL.
     */
    private String sealCursor(Actor actor, UUID titleId, DebtorTimelineMerge.Position next) {
        String sealed = encryptor.seal(CURSOR_PURPOSE,
                CURSOR_VERSION + "|" + actor.id() + "|" + titleId + "|" + next.encode());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sealed.getBytes(StandardCharsets.UTF_8));
    }

    /** Cursor adulterado, de outra pessoa, de outro título âncora ou de outra assessoria → 422. */
    private DebtorTimelineMerge.Position position(Actor actor, UUID titleId, String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String sealed = new String(Base64.getUrlDecoder().decode(cursor.strip()), StandardCharsets.UTF_8);
            String[] parts = encryptor.open(CURSOR_PURPOSE, sealed).split("\\|", 4);
            if (parts.length != 4 || !CURSOR_VERSION.equals(parts[0]) || !actor.id().toString().equals(parts[1])
                    || !titleId.toString().equals(parts[2])) {
                throw new IllegalArgumentException("cursor de outra ficha");
            }
            return DebtorTimelineMerge.Position.decode(parts[3]);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BusinessRuleException("debtor_timeline.cursor_invalid",
                    "Posição da linha do tempo inválida. Abra a ficha de novo.");
        }
    }

    /**
     * Página de títulos com a situação de cada um (as mesmas fontes e a mesma regra da consulta de títulos). Com todos os
     * títulos devolvidos ({@code allReturned}) a situação é a do próprio título ("Devolvido") e nem o acordo nem o caso
     * são lidos: nada posterior à devolução chega à lista (o mesmo corte da linha do tempo e dos indicadores).
     */
    private DebtorTitlePage page(DebtorTitles titles, List<String> unavailable, boolean allReturned) {
        Set<UUID> ids = titles.items().stream().map(CreditorTitle::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<UUID, AgreementProgress> progress = ids.isEmpty() || allReturned ? Map.of()
                : source("AGREEMENTS", "agreements", unavailable, () -> agreements.progressOf(ids));
        Map<UUID, CaseStanding> standing = ids.isEmpty() || allReturned ? Map.of()
                : source("CASES", "cases", unavailable, () -> cases.standingOf(ids));
        Map<UUID, TitleListItem> items = new LinkedHashMap<>();
        for (CreditorTitle t : titles.items()) {
            AgreementProgress p = progress == null ? null : progress.get(t.id());
            items.put(t.id(), new TitleListItem(t.id(), t.displayReference(), t.masked(), t.contractReference(),
                    t.installmentNumber(), t.documentMasked(), situation(t, standing, progress), t.openBalance(),
                    t.dueDate(), t.portfolio() == null ? null : new Portfolio(t.portfolio().id(), t.portfolio().name()),
                    p != null));
        }
        List<String> down = unavailable.stream().filter(u -> u.equals("AGREEMENTS") || u.equals("CASES")).distinct()
                .toList();
        return new DebtorTitlePage(List.copyOf(items.values()), titles.nextCursor(), down);
    }

    private static Situation situation(CreditorTitle t, Map<UUID, CaseStanding> standing,
                                       Map<UUID, AgreementProgress> progress) {
        String hold = standing == null ? null
                : Optional.ofNullable(standing.get(t.id())).map(CaseStanding::hold).orElse("NO_ACTIVE_COLLECTION");
        AgreementProgress p = progress == null ? null : progress.get(t.id());
        TitleSituationRule.Situation s = TitleSituationRule.of(new TitleSituationRule.Facts(t.status(),
                t.cancellationReason(), t.suspension(), t.disputeBlocked(), hold,
                p == null ? null : new TitleSituationRule.Agreement(p.paidCount(), p.installmentCount()),
                progress != null));
        return new Situation(s.code().name(), s.cancellationReason(), s.reportedKind(), s.paidInstallments(),
                s.installmentCount());
    }

    private Duration elapsed(long started) {
        return Duration.ofNanos(nanoTime.getAsLong() - started);
    }

    /** Leitura auxiliar dentro do orçamento: esgotado ou fora do ar → nulo (e a fonte indisponível). */
    private <T> T timed(long started, String name, String metric, List<String> unavailable, Supplier<T> read) {
        if (elapsed(started).compareTo(budget) >= 0) {
            unavailable.add(name);
            metrics.debtorSourceUnavailable(metric);
            return null;
        }
        return source(name, metric, unavailable, read);
    }

    /**
     * Lê uma fonte: só falha técnica vira parte indisponível; recusa de acesso, regra e erro de programação sobem como
     * estão. O WARN leva só a fonte e a classe do erro.
     */
    private <T> T source(String name, String metric, List<String> unavailable, Supplier<T> read) {
        try {
            return read.get();
        } catch (TemporarilyUnavailableException | DataAccessException | TransactionException e) {
            LOG.atWarn().addKeyValue("source", name).addKeyValue("error", e.getClass().getSimpleName())
                    .log("Fonte da ficha do devedor no portal do credor indisponível");
            metrics.debtorSourceUnavailable(metric);
            unavailable.add(name);
            return null;
        }
    }
}
