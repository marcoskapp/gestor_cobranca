package br.com.gestorcobranca.analytics.application.service;

import br.com.gestorcobranca.analytics.application.port.in.AnalyticsQueries;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.CasePositionRow;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.CohortRaw;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.EffortRaw;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.FreshnessRaw;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.PositionRow;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.RecoveryRaw;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.ReliabilityRaw;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.StatementCost;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.TeamRaw;
import br.com.gestorcobranca.analytics.application.port.out.AnalyticsReader.TimeToReceiptRaw;
import br.com.gestorcobranca.analytics.application.port.out.Slice;
import br.com.gestorcobranca.analytics.application.service.AnalyticsAccess.PeopleScope;
import br.com.gestorcobranca.analytics.domain.model.Dimension;
import br.com.gestorcobranca.analytics.domain.model.Ratio;
import br.com.gestorcobranca.analytics.domain.model.ReportFilter;
import br.com.gestorcobranca.analytics.domain.service.Indicators;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;

import static br.com.gestorcobranca.analytics.domain.service.Indicators.ratio;

/**
 * Montagem dos painéis: aplica escopo (credores e pessoas), lê medidas aditivas e calcula os
 * indicadores com denominador explícito (docs/negocio/indicadores.md).
 */
@Service
@Transactional(readOnly = true)
class AnalyticsQueryService implements AnalyticsQueries {

    static final Set<Dimension> RECOVERY_DIMENSIONS = EnumSet.allOf(Dimension.class);
    static final Set<Dimension> CONVERSION_DIMENSIONS = EnumSet.complementOf(EnumSet.of(Dimension.DELAY_BUCKET));
    static final Set<Dimension> PRODUCTIVITY_DIMENSIONS = EnumSet.of(Dimension.NONE, Dimension.OPERATOR, Dimension.TEAM);
    /** Chave de agrupamento sem valor (ex.: recebimento sem negociador humano). */
    static final String NO_KEY = "-";
    /** Rótulos do corte PF/PJ (o MEI conta como pessoa jurídica pelo cadastro, decisão 1987); sem tipo: "Não informado". */
    static final Map<String, String> PERSON_TYPE_LABELS = Map.of("INDIVIDUAL", "Pessoa física (CPF)",
            "COMPANY", "Pessoa jurídica (CNPJ, inclui MEI)");
    static final List<String> PERSON_TYPE_ORDER = List.of("INDIVIDUAL", "COMPANY", NO_KEY);
    static final List<Integer> BREAK_WINDOWS = List.of(30, 60, 90);

    /** Chave e rótulo das filas restritas somadas para quem não tem a permissão (SEG-20261209-04). */
    static final String RESTRICTED_KEY = "RESTRICTED";
    static final String RESTRICTED_LABEL = "Filas restritas";

    /**
     * Casos aguardando por fila; as filas restritas (critério de situação da empresa) aparecem somadas, sem nome, a
     * quem não tem {@code DEBTOR_QUALIFY_VIEW} — também na exportação, que usa a mesma consulta.
     */
    private List<QueueRow> pendingByQueue(Map<String, Long> queueCases, Map<String, BigDecimal> queueBalance) {
        Map<String, AnalyticsReader.QueueLabel> labels = reader.queueLabels(queueCases.keySet());
        boolean seesRestricted = access.actor().has(Permission.DEBTOR_QUALIFY_VIEW);
        Map<String, String> names = new java.util.LinkedHashMap<>();
        Map<String, Long> cases = new java.util.LinkedHashMap<>();
        Map<String, BigDecimal> balances = new java.util.LinkedHashMap<>();
        queueCases.forEach((key, count) -> {
            AnalyticsReader.QueueLabel label = labels.get(key);
            boolean hidden = label != null && label.restricted() && !seesRestricted;
            String k = hidden ? RESTRICTED_KEY : key;
            names.putIfAbsent(k, hidden ? RESTRICTED_LABEL : label == null ? "Sem fila" : label.name());
            cases.merge(k, count, Long::sum);
            balances.merge(k, queueBalance.get(key), BigDecimal::add);
        });
        return cases.entrySet().stream()
                .map(e -> new QueueRow(e.getKey(), names.get(e.getKey()), e.getValue(), balances.get(e.getKey())))
                .sorted(Comparator.comparingLong(QueueRow::cases).reversed()).toList();
    }

    /** Mesmas permissões que dão escopo de pessoas ({@link AnalyticsAccess#peopleScope()}); só relatório não basta. */
    private static final Permission[] PEOPLE_PERMISSIONS = {Permission.PERFORMANCE_VIEW_OWN,
            Permission.PERFORMANCE_VIEW_TEAM, Permission.PERFORMANCE_VIEW_ALL, Permission.COMMISSION_STATEMENT_MANAGE,
            Permission.COMMISSION_STATEMENT_APPROVE};

    private final AnalyticsReader reader;
    private final AnalyticsAccess access;
    private final AnalyticsMetrics metrics;
    private final Clock clock;

    AnalyticsQueryService(AnalyticsReader reader, AnalyticsAccess access, AnalyticsMetrics metrics, Clock clock) {
        this.reader = reader;
        this.access = access;
        this.metrics = metrics;
        this.clock = clock;
    }

    /** Recorte efetivo e contexto de pessoas de uma consulta. */
    private record Context(Slice slice, boolean peopleRestricted, List<TeamRaw> teams, Set<UUID> visibleTeams) {
    }

    // ================================================================ carteira

    @Override
    public PortfolioReport portfolio(ReportFilter filter) {
        access.requireAny("analytics_portfolio", Permission.DASHBOARD_VIEW, Permission.REPORT_VIEW);
        return metrics.query("portfolio", "NONE", () -> {
            Context ctx = context(filter, false, true);
            List<String> notApplicable = new ArrayList<>(List.of("from", "to"));
            notApplicableIfSet(notApplicable, filter);
            if (!filter.channels().isEmpty()) {
                notApplicable.add("channels");
            }
            List<PositionRow> titles = reader.titlePosition(ctx.slice());
            List<CasePositionRow> cases = reader.casePosition(ctx.slice());

            Map<String, String> creditorLabels = reader.labels(Dimension.CREDITOR,
                    keys(titles, cases, r -> r.creditorId().toString(), r -> r.creditorId().toString()));
            Map<String, String> portfolioLabels = reader.labels(Dimension.PORTFOLIO,
                    keys(titles, cases, r -> r.portfolioId().toString(), r -> r.portfolioId().toString()));
            List<PortfolioRow> byCreditor = portfolioRows(titles, cases, r -> r.creditorId().toString(),
                    r -> r.creditorId().toString(), creditorLabels);
            List<PortfolioRow> byPortfolio = portfolioRows(titles, cases, r -> r.portfolioId().toString(),
                    r -> r.portfolioId().toString(), portfolioLabels);
            List<PortfolioRow> byBucket = portfolioRows(titles, cases, PositionRow::delayBucket,
                    CasePositionRow::delayBucket, Map.of());
            byBucket.sort(Comparator.comparingInt(r -> BUCKET_ORDER.indexOf(r.key())));
            List<PortfolioRow> byPersonType = portfolioRows(titles, cases, r -> personKey(r.personType()),
                    r -> personKey(r.personType()), personTypeLabels());
            byPersonType.sort(Comparator.comparingInt(r -> PERSON_TYPE_ORDER.indexOf(r.key())));

            Map<String, long[]> statusCounts = new LinkedHashMap<>();
            Map<String, BigDecimal[]> statusAmounts = new LinkedHashMap<>();
            Map<String, Long> queueCases = new LinkedHashMap<>();
            Map<String, BigDecimal> queueBalance = new LinkedHashMap<>();
            for (CasePositionRow c : cases) {
                long[] count = statusCounts.computeIfAbsent(c.status(), k -> new long[2]);
                count[0] += c.cases();
                count[1] += c.eligible() ? c.cases() : 0;
                BigDecimal[] amount = statusAmounts.computeIfAbsent(c.status(),
                        k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                amount[0] = amount[0].add(c.openBalance());
                amount[1] = amount[1].add(c.eligibleBalance());
                if (c.eligible() && "QUEUE".equals(c.ownerType())) {
                    String q = c.queueId() == null ? NO_KEY : c.queueId().toString();
                    queueCases.merge(q, c.cases(), Long::sum);
                    queueBalance.merge(q, c.eligibleBalance(), BigDecimal::add);
                }
            }
            List<CaseStatusRow> byStatus = statusCounts.entrySet().stream()
                    .map(e -> new CaseStatusRow(e.getKey(), e.getValue()[0], statusAmounts.get(e.getKey())[0],
                            statusAmounts.get(e.getKey())[1], e.getValue()[1]))
                    .sorted(Comparator.comparingInt(r -> STATUS_ORDER.indexOf(r.status()))).toList();
            List<QueueRow> pending = pendingByQueue(queueCases, queueBalance);

            BigDecimal portfolioAmount = sum(titles, PositionRow::portfolioAmount);
            BigDecimal overdue = sum(titles, PositionRow::overdueAmount);
            BigDecimal caseOpen = sum(cases, CasePositionRow::openBalance);
            BigDecimal eligible = sum(cases, CasePositionRow::eligibleBalance);
            long openCases = cases.stream().mapToLong(CasePositionRow::cases).sum();
            long eligibleCases = cases.stream().filter(CasePositionRow::eligible).mapToLong(CasePositionRow::cases).sum();
            long pendingCases = queueCases.values().stream().mapToLong(Long::longValue).sum();
            PortfolioTotals totals = new PortfolioTotals(portfolioAmount,
                    titles.stream().mapToLong(PositionRow::openTitles).sum(), overdue,
                    titles.stream().mapToLong(PositionRow::overdueTitles).sum(), ratio(overdue, portfolioAmount),
                    caseOpen, eligible, ratio(eligible, caseOpen), openCases, eligibleCases, pendingCases,
                    sum(queueBalance.values()), ratio(pendingCases, eligibleCases));
            ReportMeta meta = meta(filter, "NONE", dataUntil("portfolio_position", "case_position"), notApplicable,
                    ctx.peopleRestricted(), List.of());
            return new PortfolioReport(meta, reader.positionReferenceDate(), totals, byCreditor, byPortfolio, byBucket,
                    byPersonType, byStatus, pending);
        });
    }

    static final List<String> BUCKET_ORDER = List.of("NOT_DUE", "D0_30", "D31_90", "D91_180", "D181_360", "D361_PLUS",
            "UNKNOWN");
    static final List<String> STATUS_ORDER = List.of("OPEN", "IN_NEGOTIATION", "PROMISE", "AGREEMENT", "DISPUTED",
            "SUSPENDED", "LEGAL");

    private static List<PortfolioRow> portfolioRows(List<PositionRow> titles, List<CasePositionRow> cases,
                                                    Function<PositionRow, String> titleKey,
                                                    Function<CasePositionRow, String> caseKey,
                                                    Map<String, String> labels) {
        Map<String, BigDecimal[]> amounts = new LinkedHashMap<>();
        Map<String, long[]> counts = new LinkedHashMap<>();
        for (PositionRow t : titles) {
            String k = titleKey.apply(t);
            BigDecimal[] a = amounts.computeIfAbsent(k, x -> zeros(3));
            a[0] = a[0].add(t.portfolioAmount());
            a[1] = a[1].add(t.overdueAmount());
            counts.computeIfAbsent(k, x -> new long[3])[0] += t.openTitles();
        }
        for (CasePositionRow c : cases) {
            String k = caseKey.apply(c);
            BigDecimal[] a = amounts.computeIfAbsent(k, x -> zeros(3));
            a[2] = a[2].add(c.eligibleBalance());
            long[] n = counts.computeIfAbsent(k, x -> new long[3]);
            n[1] += c.cases();
            n[2] += c.eligible() ? c.cases() : 0;
        }
        List<PortfolioRow> rows = new ArrayList<>();
        amounts.forEach((k, a) -> rows.add(new PortfolioRow(k, labels.getOrDefault(k, k), a[0], counts.get(k)[0], a[1],
                ratio(a[1], a[0]), a[2], counts.get(k)[1], counts.get(k)[2])));
        rows.sort(Comparator.comparing(PortfolioRow::portfolioAmount).reversed());
        return rows;
    }

    // ============================================================= recuperação

    @Override
    public RecoveryReport recovery(ReportFilter filter, String groupBy) {
        access.requireAny("analytics_recovery", Permission.REPORT_VIEW);
        Dimension d = Dimension.parse(groupBy, RECOVERY_DIMENSIONS);
        return metrics.query("recovery", d.name(), () -> {
            Context ctx = context(filter, d.byPerson() || hasPeopleFilter(filter), true);
            Slice s = ctx.slice();
            // o saldo elegível no início vem do retrato do incentive, sem canal nem tipo de pessoa
            boolean denominatorSegmentable = s.channels() == null && s.personTypes() == null;
            RecoveryRaw total = reader.recovery(s, Dimension.NONE).stream().findFirst()
                    .orElse(new RecoveryRaw("ALL", BigDecimal.ZERO, BigDecimal.ZERO, 0));
            Ratio totalRate = denominatorSegmentable
                    ? recoveryRate(total, reader.eligibleAtStart(s, Dimension.NONE).get("ALL"))
                    : Ratio.unavailable("not_segmentable");
            RecoveryTotals totals = new RecoveryTotals(total.gross(), total.reversed(),
                    Indicators.net(total.gross(), total.reversed()), total.receipts(), totalRate,
                    ratio(total.reversed(), total.gross()));

            List<RecoveryRow> rows = List.of();
            if (d != Dimension.NONE) {
                Dimension readDim = d == Dimension.TEAM ? Dimension.OPERATOR : d;
                List<RecoveryRaw> raw = reader.recovery(s, readDim);
                boolean rowRates = denominatorSegmentable && EnumSet.of(Dimension.CREDITOR, Dimension.PORTFOLIO,
                        Dimension.OPERATOR, Dimension.TEAM).contains(d);
                Map<String, BigDecimal> eligible = rowRates ? reader.eligibleAtStart(s, readDim) : Map.of();
                if (d == Dimension.TEAM) {
                    raw = rollUp(raw, ctx, RecoveryRaw::key, (k, list) -> new RecoveryRaw(k,
                            sum(list, RecoveryRaw::gross), sum(list, RecoveryRaw::reversed),
                            list.stream().mapToLong(RecoveryRaw::receipts).sum()));
                    eligible = rollUpAmounts(eligible, ctx);
                }
                Map<String, String> labels = labels(d, raw.stream().map(RecoveryRaw::key).toList(), ctx);
                Map<String, BigDecimal> eligibleByKey = eligible;
                rows = raw.stream().map(r -> new RecoveryRow(r.key(), labels.getOrDefault(r.key(), r.key()), r.gross(),
                        r.reversed(), Indicators.net(r.gross(), r.reversed()), r.receipts(),
                        rowRates ? recoveryRate(r, eligibleByKey.get(r.key())) : Ratio.unavailable("not_segmentable")))
                        .sorted(d.temporal() ? Comparator.comparing(RecoveryRow::key)
                                : Comparator.comparing(RecoveryRow::recoveredNet).reversed())
                        .toList();
            }
            TimeToReceiptRaw ttr = reader.timeToReceipt(s);
            ReportMeta meta = meta(filter, d.name(), dataUntil("recovery_daily", "agreement_cohort"), List.of(),
                    ctx.peopleRestricted(), List.of("cost.channelCosts"));
            return new RecoveryReport(meta, totals, rows, new TimeToReceipt(ttr.agreements(), ttr.averageDays(),
                    ttr.medianDays(), ttr.p90Days()), cost(filter, s));
        });
    }

    private static Ratio recoveryRate(RecoveryRaw r, BigDecimal eligibleAtStart) {
        return ratio(Indicators.net(r.gross(), r.reversed()), eligibleAtStart);
    }

    /**
     * Custo por real recuperado: comissão variável dos extratos aprovados/exportados ÷ recuperado
     * líquido, nos meses inteiros do período; só sem recortes (extratos não se dividem por credor,
     * carteira, canal ou pessoa), para quem vê todos e com ≥ 3 extratos (agregado não identifica a pessoa).
     */
    private CostPerRecovered cost(ReportFilter filter, Slice s) {
        LocalDate first = filter.from().getDayOfMonth() == 1 ? filter.from()
                : filter.from().withDayOfMonth(1).plusMonths(1);
        LocalDate last = filter.to().getDayOfMonth() == filter.to().lengthOfMonth() ? filter.to().withDayOfMonth(1)
                : filter.to().withDayOfMonth(1).minusMonths(1);
        if (first.isAfter(last)) {
            return new CostPerRecovered(Ratio.unavailable("no_full_month"), null, null, 0);
        }
        boolean sliced = s.creditors() != null || s.portfolios() != null || s.channels() != null
                || s.operators() != null || s.personTypes() != null;
        if (sliced) {
            return new CostPerRecovered(Ratio.unavailable("not_segmentable"), first, last, 0);
        }
        if (access.peopleScope() != PeopleScope.ALL) {
            return new CostPerRecovered(Ratio.unavailable("out_of_scope"), first, last, 0);
        }
        StatementCost cost = reader.statementCost(first, last);
        if (cost.statements() == 0) {
            return new CostPerRecovered(Ratio.unavailable("no_source"), first, last, 0);
        }
        if (cost.statements() < 3) {
            return new CostPerRecovered(Ratio.unavailable("privacy_minimum"), first, last, cost.statements());
        }
        LocalDate lastDay = last.withDayOfMonth(last.lengthOfMonth());
        Slice months = new Slice(first, lastDay, start(first), start(lastDay.plusDays(1)), null, null, null, null,
                null);
        RecoveryRaw recovered = reader.recovery(months, Dimension.NONE).stream().findFirst()
                .orElse(new RecoveryRaw("ALL", BigDecimal.ZERO, BigDecimal.ZERO, 0));
        return new CostPerRecovered(ratio(cost.payable(), Indicators.net(recovered.gross(), recovered.reversed())),
                first, last, cost.statements());
    }

    // =============================================================== conversão

    @Override
    public ConversionReport conversion(ReportFilter filter, String groupBy) {
        access.requireAny("analytics_conversion", Permission.REPORT_VIEW);
        Dimension d = Dimension.parse(groupBy, CONVERSION_DIMENSIONS);
        return metrics.query("conversion", d.name(), () -> {
            Context ctx = context(filter, d.byPerson() || hasPeopleFilter(filter), true);
            Slice s = ctx.slice();
            Instant asOf = Instant.now(clock);
            long contacts = nzl(reader.effectiveContacts(s, Dimension.NONE).get("ALL"));
            long proposals = nzl(reader.proposals(s, Dimension.NONE).get("ALL"));
            CohortRaw total = reader.cohort(s, Dimension.NONE, asOf).stream().findFirst().orElse(emptyCohort("ALL"));
            Funnel funnel = new Funnel(contacts, proposals, total.agreements(), total.firstInstallmentsPaid(),
                    ratio(proposals, contacts), ratio(total.agreements(), proposals),
                    ratio(total.firstInstallmentsPaid(), total.agreements()), ratio(total.agreements(), contacts));
            AnalyticsReader.InstallmentsRaw installments = reader.installmentsPaid(s);
            CohortQuality quality = new CohortQuality(total.agreements(), total.agreedAmount(), total.paidAmount(),
                    ratio(total.paidAmount(), total.agreedAmount()), installments.count(), installments.amount(),
                    total.renegotiations(), ratio(total.renegotiations(), total.agreements()), breaks(total));

            List<ConversionRow> rows = List.of();
            if (d != Dimension.NONE) {
                Dimension readDim = d == Dimension.TEAM ? Dimension.OPERATOR : d;
                List<CohortRaw> cohort = reader.cohort(s, readDim, asOf);
                Map<String, Long> contactsBy = reader.effectiveContacts(s, readDim);
                Map<String, Long> proposalsBy = reader.proposals(s, readDim);
                if (d == Dimension.TEAM) {
                    cohort = rollUp(cohort, ctx, CohortRaw::key, AnalyticsQueryService::sumCohort);
                    contactsBy = rollUpCounts(contactsBy, ctx);
                    proposalsBy = rollUpCounts(proposalsBy, ctx);
                }
                Set<String> keys = new LinkedHashSet<>();
                cohort.forEach(c -> keys.add(c.key()));
                if (contactsBy != null) {
                    keys.addAll(contactsBy.keySet());
                }
                if (proposalsBy != null) {
                    keys.addAll(proposalsBy.keySet());
                }
                Map<String, CohortRaw> cohortBy = cohort.stream().collect(Collectors.toMap(CohortRaw::key, c -> c));
                Map<String, String> labels = labels(d, keys, ctx);
                Map<String, Long> contactsMap = contactsBy;
                Map<String, Long> proposalsMap = proposalsBy;
                rows = keys.stream().map(k -> {
                    CohortRaw c = cohortBy.getOrDefault(k, emptyCohort(k));
                    Long kc = contactsMap == null ? null : nzl(contactsMap.get(k));
                    Long kp = proposalsMap == null ? null : nzl(proposalsMap.get(k));
                    return new ConversionRow(k, labels.getOrDefault(k, k), kc, kp, c.agreements(), c.agreedAmount(),
                            c.paidAmount(), ratio(c.paidAmount(), c.agreedAmount()), c.firstInstallmentsPaid(),
                            ratio(c.firstInstallmentsPaid(), c.agreements()),
                            kc == null ? Ratio.unavailable("not_segmentable") : ratio(c.agreements(), kc));
                }).sorted(d.temporal() ? Comparator.comparing(ConversionRow::key)
                        : Comparator.comparingLong(ConversionRow::agreements).reversed()).toList();
            }
            ReportMeta meta = meta(filter, d.name(), dataUntil("agreement_cohort"), List.of(), ctx.peopleRestricted(),
                    List.of());
            return new ConversionReport(meta, funnel, quality, rows);
        });
    }

    private static List<BreakRate> breaks(CohortRaw c) {
        return List.of(new BreakRate(30, c.matured30(), c.broken30(), ratio(c.broken30(), c.matured30())),
                new BreakRate(60, c.matured60(), c.broken60(), ratio(c.broken60(), c.matured60())),
                new BreakRate(90, c.matured90(), c.broken90(), ratio(c.broken90(), c.matured90())));
    }

    private static CohortRaw emptyCohort(String key) {
        return new CohortRaw(key, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    private static CohortRaw sumCohort(String key, List<CohortRaw> list) {
        return new CohortRaw(key, list.stream().mapToLong(CohortRaw::agreements).sum(), sum(list, CohortRaw::agreedAmount),
                sum(list, CohortRaw::paidAmount), list.stream().mapToLong(CohortRaw::firstInstallmentsPaid).sum(),
                list.stream().mapToLong(CohortRaw::renegotiations).sum(), list.stream().mapToLong(CohortRaw::matured30).sum(),
                list.stream().mapToLong(CohortRaw::broken30).sum(), list.stream().mapToLong(CohortRaw::matured60).sum(),
                list.stream().mapToLong(CohortRaw::broken60).sum(), list.stream().mapToLong(CohortRaw::matured90).sum(),
                list.stream().mapToLong(CohortRaw::broken90).sum());
    }

    // ============================================================ produtividade

    @Override
    public ProductivityReport productivity(ReportFilter filter, String groupBy) {
        access.requireAny("analytics_productivity", PEOPLE_PERMISSIONS);
        Dimension d = Dimension.parse(groupBy, PRODUCTIVITY_DIMENSIONS);
        return metrics.query("productivity", d.name(), () -> {
            Context ctx = context(filter, true, false);
            Slice s = ctx.slice();
            Map<UUID, EffortRaw> effort = reader.effort(s).stream().collect(Collectors.toMap(EffortRaw::userId, e -> e));
            Map<UUID, Long> logged = reader.loggedSeconds(s);
            Map<UUID, Long> agreements = reader.agreementsByOperator(s);
            Map<UUID, BigDecimal> recovered = reader.recoveredByOperator(s);
            Set<UUID> users = new LinkedHashSet<>(effort.keySet());
            users.addAll(agreements.keySet());
            users.addAll(recovered.keySet());
            // tempo logado sozinho não faz linha (pessoa sem atuação no recorte)
            boolean timeComparable = !filter.segmentsBeyondPeople();
            if (timeComparable) {
                users.addAll(logged.keySet());
            }
            Map<String, PersonTotals> people = new LinkedHashMap<>();
            for (UUID u : users) {
                EffortRaw e = effort.getOrDefault(u, new EffortRaw(u, 0, 0, 0, 0, 0));
                people.put(u.toString(), new PersonTotals(e.workedCases(), e.attempts(), e.effectiveContacts(),
                        e.answeredCalls(), e.talkSeconds(), logged.getOrDefault(u, 0L), agreements.getOrDefault(u, 0L),
                        recovered.getOrDefault(u, BigDecimal.ZERO)));
            }
            PersonTotals all = people.values().stream().reduce(PersonTotals.ZERO, PersonTotals::plus);
            Map<String, PersonTotals> grouped = switch (d) {
                case OPERATOR -> people;
                case TEAM -> rollUpMap(people, ctx, PersonTotals::plus);
                default -> Map.of();
            };
            Map<String, String> labels = labels(d, grouped.keySet(), ctx);
            List<ProductivityRow> rows = grouped.entrySet().stream()
                    .map(e -> e.getValue().row(e.getKey(), labels.getOrDefault(e.getKey(), e.getKey()), timeComparable))
                    .sorted(Comparator.comparing(ProductivityRow::recoveredNet).reversed()
                            .thenComparing(ProductivityRow::label))
                    .toList();
            List<String> notApplicable = new ArrayList<>();
            if (!timeComparable) {
                notApplicable.add("loggedTime:creditorIds,portfolioIds,channels");
            }
            personTypesNotApplicable(notApplicable, filter);
            ReportMeta meta = meta(filter, d.name(), dataUntil("recovery_daily", "agreement_cohort"), notApplicable,
                    ctx.peopleRestricted(), List.of());
            return new ProductivityReport(meta, all.row("ALL", "Total", timeComparable), rows);
        });
    }

    /** Medidas aditivas por pessoa (somáveis por equipe e no total). */
    record PersonTotals(long workedCases, long attempts, long effectiveContacts, long answeredCalls, long talkSeconds,
                        long loggedSeconds, long agreements, BigDecimal recovered) {

        static final PersonTotals ZERO = new PersonTotals(0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO);

        PersonTotals plus(PersonTotals o) {
            return new PersonTotals(workedCases + o.workedCases, attempts + o.attempts,
                    effectiveContacts + o.effectiveContacts, answeredCalls + o.answeredCalls, talkSeconds + o.talkSeconds,
                    loggedSeconds + o.loggedSeconds, agreements + o.agreements, recovered.add(o.recovered));
        }

        ProductivityRow row(String key, String label, boolean timeComparable) {
            return new ProductivityRow(key, label, workedCases, attempts, effectiveContacts,
                    ratio(effectiveContacts, attempts), answeredCalls, talkSeconds, ratio(talkSeconds, answeredCalls),
                    Indicators.hours(loggedSeconds), agreements,
                    timeComparable ? Indicators.perHour(agreements, loggedSeconds) : Ratio.unavailable("not_segmentable"),
                    recovered);
        }
    }

    // =========================================================== confiabilidade

    @Override
    public ReliabilityReport reliability(ReportFilter filter) {
        access.requireAny("analytics_reliability", Permission.DASHBOARD_VIEW, Permission.REPORT_VIEW);
        return metrics.query("reliability", "NONE", () -> {
            Context ctx = context(filter, false, false);
            List<String> notApplicable = new ArrayList<>();
            notApplicableIfSet(notApplicable, filter);
            personTypesNotApplicable(notApplicable, filter);
            if (!filter.portfolioIds().isEmpty()) {
                notApplicable.add("portfolioIds:exceto importações");
            }
            ReliabilityRaw r = reader.reliability(ctx.slice());
            boolean jobsVisible = ctx.slice().creditors() == null;
            List<String> unavailable = new ArrayList<>(List.of("messages.duplicates"));
            if (!jobsVisible) {
                unavailable.add("jobs:requer acesso a todos os credores");
            }
            IntegrationHealth integrations = new IntegrationHealth(r.instructions(), r.instructionsFailed(),
                    ratio(r.instructionsFailed(), r.instructions()), countRows(r.instructionFailures()), r.calls(),
                    r.callsFailed(), ratio(r.callsFailed(), r.calls()), r.statementImports(), r.statementImportsFailed());
            MessageHealth messages = new MessageHealth(r.outbound(), r.messagesFailed(),
                    ratio(r.messagesFailed(), r.outbound()), countRows(r.messageFailures()), r.statementLines(),
                    r.duplicateLines(), ratio(r.duplicateLines(), r.statementLines()), r.duplicatePaymentDivergences(),
                    r.slaBreaches());
            ReconciliationHealth reconciliation = new ReconciliationHealth(r.divergencesOpened(),
                    countRows(r.divergencesByType()), r.divergencesOpenNow(), r.divergencesOpenAmount(),
                    r.divergencesResolved(), r.medianResolutionHours());
            JobHealth jobs = jobsVisible ? new JobHealth(r.deadNow(), countRows(r.deadByType()), r.jobsFinished(),
                    r.jobsDead(), ratio(r.jobsDead(), r.jobsFinished())) : null;
            ImportHealth imports = new ImportHealth(r.batches(), r.batchesFailed(), ratio(r.batchesFailed(), r.batches()),
                    r.batchMedianSeconds(), r.batchP95Seconds(), r.rowsRead(), r.rowsWithError(),
                    ratio(r.rowsWithError(), r.rowsRead()));
            ReportMeta meta = meta(filter, "NONE", Instant.now(clock), notApplicable, false, unavailable);
            return new ReliabilityReport(meta, integrations, messages, reconciliation, jobs, imports);
        });
    }

    // ============================================================ contestações

    @Override
    public DisputeReport disputes(ReportFilter filter) {
        access.requireAny("analytics_disputes", Permission.DASHBOARD_VIEW, Permission.REPORT_VIEW,
                Permission.DISPUTE_MANAGE);
        return metrics.query("disputes", "NONE", () -> {
            Context ctx = context(filter, false, false);
            Slice s = ctx.slice();
            LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
            List<String> notApplicable = new ArrayList<>();
            notApplicableIfSet(notApplicable, filter);
            personTypesNotApplicable(notApplicable, filter);
            if (!filter.channels().isEmpty()) {
                notApplicable.add("channels");
            }
            AnalyticsReader.DisputeRaw total = reader.disputes(s, "ALL", today).stream().findFirst()
                    .orElse(emptyDispute("ALL"));
            AnalyticsReader.CreditorRequestRaw requests = reader.creditorRequests(s, "ALL").stream().findFirst()
                    .orElse(new AnalyticsReader.CreditorRequestRaw("ALL", 0, 0, BigDecimal.ZERO, 0, 0));
            DisputeTotals totals = new DisputeTotals(total.opened(), total.resolved(), total.withdrawn(), total.openNow(),
                    total.overdueNow(), average(total.resolutionDays(), total.resolved()),
                    ratio(total.resolvedWithinDeadline(), total.resolved()), ratio(total.upheld(), total.resolved()),
                    requests.sent(), requests.answered(), average(requests.responseHours(), requests.answered()),
                    requests.awaitingNow(), requests.overdueNow());
            List<DisputeRow> byType = disputeRows(s, "TYPE", today, Map.of());
            List<DisputeRow> byOrigin = disputeRows(s, "ORIGIN", today, Map.of());
            List<AnalyticsReader.DisputeRaw> creditorRaw = reader.disputes(s, "CREDITOR", today);
            Map<String, String> creditorLabels = reader.labels(Dimension.CREDITOR,
                    creditorRaw.stream().map(AnalyticsReader.DisputeRaw::key).toList());
            List<DisputeRow> byCreditor = disputeRows(s, "CREDITOR", today, creditorLabels);

            // fila por responsável: quem gerencia contestações (ou vê todas as pessoas) vê todos; os demais, só o
            // que o escopo de pessoas permite (próprio ou equipe) — a linha "sem responsável" não é de pessoa
            boolean peopleRestricted = false;
            Set<UUID> visible = null;
            if (!access.actor().has(Permission.DISPUTE_MANAGE)) {
                PeopleScope scope = access.peopleScope();
                if (scope != PeopleScope.ALL) {
                    visible = scope == PeopleScope.NONE ? Set.of() : access.visibleUsers(scope, reader.teams());
                    peopleRestricted = true;
                }
            }
            Set<UUID> visibleUsers = visible;
            List<AnalyticsReader.DisputeBacklogRaw> backlogRaw = reader.disputeBacklog(s, today).stream()
                    .filter(b -> b.assigneeId() == null || visibleUsers == null || visibleUsers.contains(b.assigneeId()))
                    .toList();
            Map<String, String> userLabels = reader.labels(Dimension.OPERATOR, backlogRaw.stream()
                    .map(AnalyticsReader.DisputeBacklogRaw::assigneeId).filter(Objects::nonNull).map(UUID::toString)
                    .toList());
            List<DisputeBacklogRow> backlog = backlogRaw.stream()
                    .map(b -> {
                        String key = b.assigneeId() == null ? NO_KEY : b.assigneeId().toString();
                        String label = b.assigneeId() == null ? "Sem responsável" : userLabels.getOrDefault(key, key);
                        return new DisputeBacklogRow(key, label, b.open(), b.overdue(), b.internalOverdue(),
                                b.awaitingCreditor());
                    })
                    .sorted(Comparator.comparingLong(DisputeBacklogRow::open).reversed()
                            .thenComparing(DisputeBacklogRow::label))
                    .toList();
            ReportMeta meta = meta(filter, "NONE", Instant.now(clock), notApplicable, peopleRestricted, List.of());
            return new DisputeReport(meta, today, totals, byType, byOrigin, byCreditor, backlog);
        });
    }

    private List<DisputeRow> disputeRows(Slice s, String groupBy, LocalDate today, Map<String, String> labels) {
        Map<String, AnalyticsReader.CreditorRequestRaw> requests = reader.creditorRequests(s, groupBy).stream()
                .collect(Collectors.toMap(AnalyticsReader.CreditorRequestRaw::key, r -> r));
        return reader.disputes(s, groupBy, today).stream()
                .filter(d -> d.opened() + d.resolved() + d.withdrawn() + d.openNow() > 0)
                .map(d -> {
                    AnalyticsReader.CreditorRequestRaw r = requests.get(d.key());
                    long answered = r == null ? 0 : r.answered();
                    return new DisputeRow(d.key(), labels.getOrDefault(d.key(), d.key()), d.opened(), d.resolved(),
                            d.upheld(), ratio(d.upheld(), d.resolved()), ratio(d.resolvedWithinDeadline(), d.resolved()),
                            average(d.resolutionDays(), d.resolved()), d.openNow(), d.overdueNow(), answered,
                            r == null ? null : average(r.responseHours(), answered));
                })
                .sorted(Comparator.comparingLong(DisputeRow::opened).reversed().thenComparing(DisputeRow::key))
                .toList();
    }

    private static AnalyticsReader.DisputeRaw emptyDispute(String key) {
        return new AnalyticsReader.DisputeRaw(key, 0, 0, 0, 0, 0, BigDecimal.ZERO, 0, 0);
    }

    /** Média com 2 casas; nula sem itens. */
    static BigDecimal average(BigDecimal sum, long count) {
        if (count <= 0 || sum == null) {
            return null;
        }
        return sum.divide(BigDecimal.valueOf(count), 2, java.math.RoundingMode.HALF_EVEN);
    }

    // ====================================================== alertas da Receita

    static final List<String> AGE_BANDS = List.of("UP_TO_7", "D8_30", "OVER_30");
    static final List<String> CLOSED_REASONS = List.of("DISMISSED", "INSOLVENCY_REGISTERED", "NO_ACTIVE_TITLES",
            "SITUATION_CHANGED", "MONTH_DISCARDED");
    /** Rótulos para a exportação (a tela tem os seus): texto sem códigos internos. */
    static final Map<String, String> ALERT_LABELS = Map.ofEntries(
            Map.entry("UP_TO_7", "Até 7 dias"), Map.entry("D8_30", "De 8 a 30 dias"),
            Map.entry("OVER_30", "Mais de 30 dias"), Map.entry("DISMISSED", "Dispensado com motivo"),
            Map.entry("INSOLVENCY_REGISTERED", "Recuperação judicial ou falência registrada"),
            Map.entry("NO_ACTIVE_TITLES", "Devedor sem título em cobrança"),
            Map.entry("SITUATION_CHANGED", "Situação mudou na Receita"),
            Map.entry("MONTH_DISCARDED", "Mês da base descartado"),
            Map.entry("REGISTRATION:CLOSED", "CNPJ baixado"), Map.entry("REGISTRATION:UNFIT", "CNPJ inapto"),
            Map.entry("REGISTRATION:SUSPENDED", "CNPJ suspenso"),
            Map.entry("REGISTRATION:NULL_REGISTRATION", "CNPJ nulo"),
            Map.entry("INSOLVENCY:JUDICIAL_RECOVERY", "Recuperação judicial"),
            Map.entry("INSOLVENCY:BANKRUPTCY", "Falência"));
    static final List<String> ALERT_SITUATIONS = List.of("REGISTRATION:CLOSED", "REGISTRATION:UNFIT",
            "REGISTRATION:SUSPENDED", "REGISTRATION:NULL_REGISTRATION", "INSOLVENCY:JUDICIAL_RECOVERY",
            "INSOLVENCY:BANKRUPTCY");

    /**
     * Qualificação do devedor PJ (SEG-20261207-17): exige a consulta da qualificação além do painel, checada aqui
     * porque a exportação chama a consulta direto. Nunca por pessoa; escopo por credor no SQL; leitura ao vivo.
     */
    @Override
    public CompanyAlertReport companyAlerts(ReportFilter filter) {
        access.requireAny("analytics_company_qualification", Permission.DEBTOR_QUALIFY_VIEW);
        access.requireAny("analytics_company_qualification", Permission.DASHBOARD_VIEW, Permission.REPORT_VIEW);
        return metrics.query("company_alerts", "NONE", () -> {
            Context ctx = context(filter, false, false);
            Slice s = ctx.slice();
            Instant now = Instant.now(clock);
            List<String> notApplicable = new ArrayList<>();
            notApplicableIfSet(notApplicable, filter);
            personTypesNotApplicable(notApplicable, filter);
            if (!filter.channels().isEmpty()) {
                notApplicable.add("channels");
            }
            AnalyticsReader.CompanyAlertFlowRaw flow = reader.companyAlertFlow(s);
            List<AnalyticsReader.CompanyAlertOpenRaw> open = reader.companyAlertsOpen(s, now);
            Map<String, Long> closed = reader.companyAlertsClosed(s);
            AnalyticsReader.CompanyAttemptsRaw attempts = reader.companyAttempts(s);
            AnalyticsReader.CompanyReturnRaw returnedRaw = reader.companyReturnedTitles(s);

            long openNow = open.stream().filter(o -> !o.branchOnly()).mapToLong(AnalyticsReader.CompanyAlertOpenRaw::alerts)
                    .sum();
            long openBranch = open.stream().filter(AnalyticsReader.CompanyAlertOpenRaw::branchOnly)
                    .mapToLong(AnalyticsReader.CompanyAlertOpenRaw::alerts).sum();
            Map<String, long[]> bySituation = new LinkedHashMap<>();
            Map<String, Long> byAge = new LinkedHashMap<>();
            AGE_BANDS.forEach(b -> byAge.put(b, 0L));
            for (AnalyticsReader.CompanyAlertOpenRaw o : open) {
                long[] n = bySituation.computeIfAbsent(o.kind() + ":" + o.situation(), k -> new long[2]);
                n[o.branchOnly() ? 1 : 0] += o.alerts();
                if (!o.branchOnly()) {
                    byAge.merge(o.ageBand(), o.alerts(), Long::sum);
                }
            }
            List<CompanyAlertSituationRow> situations = bySituation.entrySet().stream()
                    .sorted(Comparator.comparingInt(e -> ALERT_SITUATIONS.indexOf(e.getKey())))
                    .map(e -> {
                        String[] k = e.getKey().split(":", 2);
                        return new CompanyAlertSituationRow(k[0], k[1], e.getValue()[0], e.getValue()[1]);
                    }).toList();
            List<CountRow> ages = AGE_BANDS.stream().map(b -> new CountRow(b, ALERT_LABELS.get(b), byAge.get(b)))
                    .toList();
            List<CountRow> reasons = CLOSED_REASONS.stream().filter(closed::containsKey)
                    .map(r -> new CountRow(r, ALERT_LABELS.get(r), closed.get(r))).toList();
            CompanyAlertTotals totals = new CompanyAlertTotals(openNow, openBranch, flow.opened(),
                    flow.openedBranchOnly(), flow.treated(), flow.dismissed(), ratio(flow.dismissed(), flow.treated()),
                    flow.averageDays(), flow.medianDays(), flow.p90Days(), flow.closedOtherwise());
            long withoutAlert = attempts.attempts() - attempts.withOpenAlert();
            CompanyAttempts companyAttempts = new CompanyAttempts(attempts.attempts(), attempts.withOpenAlert(),
                    ratio(attempts.withOpenAlert(), attempts.attempts()), attempts.effectiveWithAlert(),
                    ratio(attempts.effectiveWithAlert(), attempts.withOpenAlert()), attempts.effectiveWithoutAlert(),
                    ratio(attempts.effectiveWithoutAlert(), withoutAlert));
            CompanyCollectionExit exit = new CompanyCollectionExit(flow.exited(), flow.exitAverageDays(),
                    flow.exitMedianDays());
            access.sensitiveViewed("analytics_company_qualification", Map.of("report", "company_alerts",
                    "from", filter.from().toString(), "to", filter.to().toString(),
                    "creditors", String.valueOf(filter.creditorIds().size()),
                    "portfolios", String.valueOf(filter.portfolioIds().size()),
                    "effectiveCreditors", s.creditors() == null ? "ALL" : String.valueOf(s.creditors().size())));
            ReportMeta meta = meta(filter, "NONE", now, notApplicable, false, List.of());
            return new CompanyAlertReport(meta, LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE)), totals,
                    situations, ages, reasons, companyAttempts, exit, new CompanyTitleReturn(returnedRaw.titles(),
                    returnedRaw.averageDays(), returnedRaw.medianDays()));
        });
    }

    @Override
    public List<DatasetFreshness> freshness() {
        access.requireAny("analytics_freshness", Permission.DASHBOARD_VIEW, Permission.REPORT_VIEW,
                Permission.PERFORMANCE_VIEW_OWN, Permission.PERFORMANCE_VIEW_TEAM, Permission.PERFORMANCE_VIEW_ALL);
        return reader.freshness().stream().map(f -> new DatasetFreshness(f.dataset(), f.dataUntil(), f.refreshedAt(),
                f.durationMs(), f.rowCount())).toList();
    }

    // ================================================================== escopo

    /**
     * @param personTypeCut o relatório tem o corte PF/PJ (carteira, recuperação e conversão); nos demais o filtro é
     *                      ignorado e aparece como "não se aplica"
     */
    private Context context(ReportFilter filter, boolean personal, boolean personTypeCut) {
        Set<UUID> creditors = access.creditors(filter.creditorIds());
        Set<UUID> portfolios = filter.portfolioIds().isEmpty() ? null : filter.portfolioIds();
        Set<String> channels = filter.channels().isEmpty() ? null : filter.channels();
        Set<String> personTypes = personTypeCut && !filter.personTypes().isEmpty() ? filter.personTypes() : null;
        List<TeamRaw> teams = List.of();
        Set<UUID> operators = null;
        boolean restricted = false;
        Set<UUID> visibleTeams = null;
        if (personal) {
            PeopleScope scope = access.requirePeopleScope();
            teams = reader.teams();
            Set<UUID> visible = access.visibleUsers(scope, teams);
            visibleTeams = access.visibleTeams(scope, teams);
            if (visibleTeams != null && !visibleTeams.containsAll(filter.teamIds())) {
                access.denyScope("analytics_team", "team_outside_scope");
            }
            if (visible != null && !visible.containsAll(filter.operatorIds())) {
                access.denyScope("analytics_operator", "operator_outside_scope");
            }
            operators = requestedPeople(filter, teams);
            if (visible != null) {
                operators = operators == null ? visible : operators;
                restricted = true;
            }
        }
        LocalDate from = filter.from();
        LocalDate to = filter.to();
        return new Context(new Slice(from, to, start(from), start(to.plusDays(1)), creditors, portfolios, operators,
                channels, personTypes), restricted, teams, visibleTeams);
    }

    /** Operadores pedidos: filtro por pessoa, membros das equipes pedidas, ou a interseção dos dois. */
    private static Set<UUID> requestedPeople(ReportFilter filter, List<TeamRaw> teams) {
        Set<UUID> fromTeams = null;
        if (!filter.teamIds().isEmpty()) {
            fromTeams = teams.stream().filter(t -> filter.teamIds().contains(t.teamId()))
                    .flatMap(t -> t.members().stream()).collect(Collectors.toSet());
        }
        if (filter.operatorIds().isEmpty()) {
            return fromTeams;
        }
        if (fromTeams == null) {
            return filter.operatorIds();
        }
        Set<UUID> both = new HashSet<>(filter.operatorIds());
        both.retainAll(fromTeams);
        return both;
    }

    private static boolean hasPeopleFilter(ReportFilter filter) {
        return !filter.operatorIds().isEmpty() || !filter.teamIds().isEmpty();
    }

    private static void notApplicableIfSet(List<String> notApplicable, ReportFilter filter) {
        if (!filter.operatorIds().isEmpty()) {
            notApplicable.add("operatorIds");
        }
        if (!filter.teamIds().isEmpty()) {
            notApplicable.add("teamIds");
        }
    }

    private static void personTypesNotApplicable(List<String> notApplicable, ReportFilter filter) {
        if (!filter.personTypes().isEmpty()) {
            notApplicable.add("personTypes");
        }
    }

    private static String personKey(String personType) {
        return personType == null ? NO_KEY : personType;
    }

    private static Map<String, String> personTypeLabels() {
        Map<String, String> labels = new HashMap<>(PERSON_TYPE_LABELS);
        labels.put(NO_KEY, "Não informado");
        return labels;
    }

    // ======================================================== equipes (rollup)

    /** Equipes do agrupamento: todas (escopo total) ou as visíveis; inclui as que têm membros no recorte. */
    private List<TeamRaw> groupTeams(Context ctx) {
        return ctx.teams().stream().filter(TeamRaw::active)
                .filter(t -> ctx.visibleTeams() == null || ctx.visibleTeams().contains(t.teamId())
                        || (ctx.slice().operators() != null && t.members().stream().anyMatch(ctx.slice().operators()::contains)))
                .toList();
    }

    private <T> List<T> rollUp(List<T> byOperator, Context ctx, Function<T, String> key,
                               java.util.function.BiFunction<String, List<T>, T> merge) {
        Map<String, T> byKey = byOperator.stream().collect(Collectors.toMap(key, x -> x, (a, b) -> a, LinkedHashMap::new));
        List<T> result = new ArrayList<>();
        for (TeamRaw team : groupTeams(ctx)) {
            List<T> members = team.members().stream().map(UUID::toString).map(byKey::get).filter(Objects::nonNull)
                    .toList();
            if (!members.isEmpty()) {
                result.add(merge.apply(team.teamId().toString(), members));
            }
        }
        return result;
    }

    private <T> Map<String, T> rollUpMap(Map<String, T> byOperator, Context ctx, BinaryOperator<T> plus) {
        Map<String, T> result = new LinkedHashMap<>();
        for (TeamRaw team : groupTeams(ctx)) {
            team.members().stream().map(UUID::toString).map(byOperator::get).filter(Objects::nonNull)
                    .reduce(plus).ifPresent(v -> result.put(team.teamId().toString(), v));
        }
        return result;
    }

    private Map<String, BigDecimal> rollUpAmounts(Map<String, BigDecimal> byOperator, Context ctx) {
        return rollUpMap(byOperator, ctx, BigDecimal::add);
    }

    private Map<String, Long> rollUpCounts(Map<String, Long> byOperator, Context ctx) {
        return byOperator == null ? null : rollUpMap(byOperator, ctx, Long::sum);
    }

    // ================================================================= apoio

    private Map<String, String> labels(Dimension d, Collection<String> keys, Context ctx) {
        Map<String, String> labels = new HashMap<>();
        if (d == Dimension.TEAM) {
            ctx.teams().forEach(t -> labels.put(t.teamId().toString(), t.name()));
        } else if (d == Dimension.PERSON_TYPE) {
            labels.putAll(PERSON_TYPE_LABELS);
        } else {
            labels.putAll(reader.labels(d, keys));
        }
        if (keys.contains(NO_KEY)) {
            labels.put(NO_KEY, switch (d) {
                case OPERATOR, TEAM -> "Sem negociador humano";
                case PORTFOLIO -> "Sem carteira";
                default -> "Não informado";
            });
        }
        return labels;
    }

    private Instant dataUntil(String... datasets) {
        Map<String, Instant> states = reader.freshness().stream().filter(f -> f.dataUntil() != null)
                .collect(Collectors.toMap(FreshnessRaw::dataset, FreshnessRaw::dataUntil));
        Instant min = null;
        for (String dataset : datasets) {
            Instant at = states.get(dataset);
            if (at == null) {
                return null;
            }
            min = min == null || at.isBefore(min) ? at : min;
        }
        return min;
    }

    private static ReportMeta meta(ReportFilter filter, String groupBy, Instant dataUntil, List<String> notApplicable,
                                   boolean peopleRestricted, List<String> unavailable) {
        List<String> personTypes = notApplicable.contains("personTypes") ? List.of()
                : filter.personTypes().stream().sorted().toList();
        return new ReportMeta(filter.from(), filter.to(), groupBy, dataUntil, List.copyOf(notApplicable),
                peopleRestricted, List.copyOf(unavailable), personTypes);
    }

    static Instant start(LocalDate date) {
        return date.atStartOfDay(TimeConfig.BUSINESS_ZONE).toInstant();
    }

    private static List<CountRow> countRows(Map<String, Long> counts) {
        return counts.entrySet().stream().map(e -> new CountRow(e.getKey(), e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(CountRow::count).reversed()).toList();
    }

    private static <T> BigDecimal sum(Collection<T> rows, Function<T, BigDecimal> value) {
        return rows.stream().map(value).map(Indicators::nz).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal sum(Collection<BigDecimal> values) {
        return values.stream().map(Indicators::nz).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static <A, B> Set<String> keys(List<A> a, List<B> b, Function<A, String> ka, Function<B, String> kb) {
        Set<String> keys = new LinkedHashSet<>();
        a.forEach(x -> keys.add(ka.apply(x)));
        b.forEach(x -> keys.add(kb.apply(x)));
        return keys;
    }

    private static BigDecimal[] zeros(int n) {
        BigDecimal[] values = new BigDecimal[n];
        java.util.Arrays.fill(values, BigDecimal.ZERO);
        return values;
    }

    private static long nzl(Long value) {
        return value == null ? 0 : value;
    }
}
