package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries.CaseStanding;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries.CreditorTitleDispute;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases;
import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.creditorportal.domain.service.TitleSituationRule;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries.CreditorTitle;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries.TitlePage;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries.AgreementProgress;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries.CreditorAgreement;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorPaymentUseCases;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorPaymentUseCases.CreditorTitleMatch;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorTitleMovement;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.domain.RetryLaterException;
import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Consulta de títulos no portal do credor (Portal 2, ADR 0017). <b>Sem transação própria</b>, como o Início: cada porta
 * {@code :: creditor} roda na própria transação somente leitura com o tempo limite das fontes do portal, e a falha
 * técnica de uma deixa só a sua parte indisponível. A busca faz no máximo três leituras (títulos, acordos, casos). A
 * situação é calculada aqui ({@link TitleSituationRule}). O termo da busca e o nome do devedor nunca vão para log,
 * métrica ou evento.
 * <p>
 * "Mostrar nome" ({@link #debtorName}): a cota diária é consumida numa transação curta e só dela, com espera curta pela
 * linha ({@code lock_timeout}, 429 {@code creditor_portal.busy}; SEG-20261207-61); a leitura do nome e o registro no log
 * de acesso vêm depois, fora dessa transação, e o consumo é devolvido quando o nome não chega a ser mostrado (titular
 * anonimizado entre as leituras ou falha na leitura; decisão 1924). A cota nunca fica travada durante a leitura nem
 * durante a gravação do log de acesso.
 */
@Service
class CreditorTitlesService implements CreditorTitlesUseCases {

    private static final Logger LOG = LoggerFactory.getLogger(CreditorTitlesService.class);
    static final String DEBTOR_NAME_QUOTA = "DEBTOR_NAME";
    private static final Set<String> FILTERABLE = Arrays.stream(TitleSituationRule.Code.values())
            .filter(c -> c != TitleSituationRule.Code.UNAVAILABLE).map(Enum::name).collect(Collectors.toSet());

    private final CreditorTitleQueries titles;
    private final CreditorCaseQueries cases;
    private final CreditorAgreementQueries agreements;
    private final CreditorPaymentUseCases payments;
    private final CreditorSettlementUseCases settlement;
    private final UsageQuotas quotas;
    private final AccessScope accessScope;
    private final AccessLogger accessLogger;
    private final CurrentActor currentActor;
    private final CreditorPortalMetrics metrics;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final int debtorNameDailyLimit;

    CreditorTitlesService(CreditorTitleQueries titles, CreditorCaseQueries cases, CreditorAgreementQueries agreements,
                          CreditorPaymentUseCases payments, CreditorSettlementUseCases settlement, UsageQuotas quotas,
                          AccessScope accessScope, AccessLogger accessLogger, CurrentActor currentActor, CreditorPortalMetrics metrics,
                          Clock clock, PlatformTransactionManager transactionManager,
                          @Value("${app.creditor-portal.debtor-name-daily-limit:100}") int debtorNameDailyLimit) {
        if (debtorNameDailyLimit < 1) {
            throw new IllegalArgumentException("app.creditor-portal.debtor-name-daily-limit precisa ser positivo");
        }
        this.titles = titles;
        this.cases = cases;
        this.agreements = agreements;
        this.payments = payments;
        this.settlement = settlement;
        this.quotas = quotas;
        this.accessScope = accessScope;
        this.accessLogger = accessLogger;
        this.currentActor = currentActor;
        this.metrics = metrics;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.debtorNameDailyLimit = debtorNameDailyLimit;
    }

    @Override
    public TitleList search(TitleSearchQuery query) {
        Guard.require(query != null && query.term() != null && !query.term().isBlank(), "title.term_required",
                "Informe o número do título ou do contrato");
        Guard.require(query.term().strip().length() <= CreditorTitleQueries.TERM_MAX, "title.term_too_long",
                "O número pode ter até %d caracteres".formatted(CreditorTitleQueries.TERM_MAX));
        Guard.require(query.situation() == null || FILTERABLE.contains(query.situation()), "title.situation_invalid",
                "Situação inválida");
        metrics.titleRead("title_search");
        TitlePage page = titles.search(new CreditorTitleQueries.TitleSearch(query.term().strip(), query.portfolioId(),
                query.cursor()));
        if (page.items().isEmpty()) {
            return new TitleList(List.of(), page.nextCursor(), List.of());
        }
        Set<UUID> ids = page.items().stream().map(CreditorTitle::id).collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> unavailable = new ArrayList<>();
        Map<UUID, AgreementProgress> progress = source("AGREEMENTS", unavailable, () -> agreements.progressOf(ids));
        Map<UUID, CaseStanding> standing = source("CASES", unavailable, () -> cases.standingOf(ids));
        List<TitleListItem> items = new ArrayList<>();
        for (CreditorTitle t : page.items()) {
            AgreementProgress p = progress == null ? null : progress.get(t.id());
            Situation situation = situation(t, standing, progress);
            if (query.situation() != null && !query.situation().equals(situation.code())) {
                continue;
            }
            items.add(new TitleListItem(t.id(), t.displayReference(), t.masked(), t.contractReference(),
                    t.installmentNumber(), t.documentMasked(), situation, t.openBalance(), t.dueDate(),
                    portfolio(t), p != null));
        }
        return new TitleList(List.copyOf(items), page.nextCursor(), List.copyOf(unavailable));
    }

    @Override
    public List<Portfolio> portfolios() {
        return titles.portfolios().stream().map(p -> new Portfolio(p.id(), p.name())).toList();
    }

    @Override
    public TitleDetail title(UUID titleId) {
        metrics.titleRead("title_detail");
        CreditorTitle t = titles.title(titleId).orElseThrow(() -> new ResourceNotFoundException("Título", titleId));
        Set<UUID> ids = Set.of(t.id());
        List<String> unavailable = new ArrayList<>();
        Map<UUID, CaseStanding> standing = source("CASES", unavailable, () -> cases.standingOf(ids));
        List<CreditorAgreement> history = source("AGREEMENTS", unavailable, () -> agreements.agreementsOf(t.id()));
        List<CreditorPaymentUseCases.ReportedPayment> reported = source("PAYMENTS", unavailable,
                () -> payments.reportedFor(t.id()));
        List<CreditorTitleMovement> moves = source("MOVEMENTS", unavailable, () -> settlement.titleMovements(t.id()));
        List<CreditorTitleDispute> disputes = source("DISPUTES", unavailable, () -> cases.disputesOf(t.id()));
        // "Informar pagamento" só para quem pode informar (o botão some sem a permissão; a porta confere de novo)
        Optional<CreditorTitleMatch> report = currentActor.get().has(Permission.CREDITOR_PAYMENT_REPORT) && !t.masked()
                ? Optional.ofNullable(source("PAYMENTS", unavailable, () -> payments.titleForReport(t.id())))
                .flatMap(o -> o) : Optional.empty();

        CreditorAgreement active = history == null ? null
                : history.stream().filter(a -> "FORMALIZED".equals(a.status()) || "IN_PAYMENT".equals(a.status()))
                .findFirst().orElse(null);
        Map<UUID, AgreementProgress> progress = history == null ? null : active == null ? Map.of()
                : Map.of(t.id(), new AgreementProgress(active.status(), active.installmentCount(), active.paidCount(),
                active.overdueCount()));
        CaseStanding own = standing == null ? null : standing.get(t.id());
        Situation situation = situation(t, standing, progress);
        // o pedido de origem da suspensão pedida no portal: a do título ou, sem ela, a marca do caso
        UUID suspensionRequestId = !TitleSituationRule.Code.SUSPENDED_BY_YOU.name().equals(situation.code()) ? null
                : t.suspensionRequestId() != null ? t.suspensionRequestId()
                : own == null ? null : own.creditorHoldRequestId();
        return new TitleDetail(t.id(), t.displayReference(), t.masked(), t.contractReference(), t.installmentNumber(),
                t.documentMasked(), t.dueDate(), t.principal(), t.openBalance(), portfolio(t),
                situation, own == null ? null : own.lastContactOn(),
                reported != null && reported.stream().anyMatch(r -> "IN_REVIEW".equals(r.status())),
                history == null ? List.of() : history.stream().map(CreditorTitlesService::agreement).toList(),
                moves == null ? List.of() : moves.stream().map(m -> new Movement(m.movementId(), m.kind(),
                        m.occurredOn(), m.paidOn(), m.amount(), m.receivedBy(), m.statementId(),
                        m.statementSequence())).toList(),
                reported == null ? List.of() : reported.stream().map(r -> new ReportedPayment(r.id(), r.status(),
                        r.amount(), r.paidOn(), r.informedAt(), r.decidedAt(), r.rejectionReason())).toList(),
                disputes == null ? List.of() : disputes.stream()
                        .map(d -> new Dispute(d.openedOn(), d.situation(), d.disputeId())).toList(),
                report.map(m -> new PaymentReport(m.number(), m.installmentNumber(), m.dueDate(), m.openBalance(),
                        m.underAgreement())).orElse(null),
                currentActor.get().has(Permission.CREDITOR_DEBTOR_NAME_VIEW) && !t.masked(),
                List.copyOf(new LinkedHashSet<>(unavailable)), "SUSPENDED".equals(t.status()), suspensionRequestId);
    }

    /**
     * Ordem: permissão (403 registrado), título visível (404 com {@code SCOPE_DENIED}), titular anonimizado (sem nome e
     * sem gastar a cota), a cota diária no banco (atômica, numa transação curta só dela, com {@code lock_timeout}: 429
     * {@code creditor_portal.busy} na disputa longa pela linha, SEG-20261207-61) e, já fora dessa transação, o nome, com
     * {@code SENSITIVE_DATA_VIEWED} no dono. Titular anonimizado entre as duas leituras ou falha na leitura do nome
     * devolvem o consumo (decisão 1924).
     */
    @Override
    public DebtorName debtorName(UUID titleId) {
        // dentro de uma transação externa a "transação curta" da cota se juntaria a ela, e a linha da cota ficaria
        // travada durante a leitura do nome e o log de acesso (SEG-20261207-61): falha alto em vez de degradar
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("debtorName não pode rodar dentro de transação externa");
        }
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType("debtor_name");
        }
        accessScope.requirePermission(Permission.CREDITOR_DEBTOR_NAME_VIEW);
        CreditorTitle t = titles.title(titleId).orElseThrow(() -> new ResourceNotFoundException("Título", titleId));
        if (t.masked()) {
            return new DebtorName(null);
        }
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        LocalDate today = now.toLocalDate();
        Optional<Integer> used;
        try {
            used = transaction.execute(status -> quotas.consume(actor.tenantId(), actor.id(), DEBTOR_NAME_QUOTA, today,
                    debtorNameDailyLimit));
        } catch (RetryLaterException e) {
            metrics.quotaBusy("debtor_name");
            throw e;
        }
        if (used == null || used.isEmpty()) {
            metrics.quotaRefused("debtor_name");
            accessLogger.log(AccessEvent.of(AccessEventType.RATE_LIMITED, actor, Map.of("operation", "debtor_name",
                    "limit", String.valueOf(debtorNameDailyLimit), "scope", "creditor_quota")));
            long seconds = Duration.between(now, today.plusDays(1).atStartOfDay(TimeConfig.BUSINESS_ZONE)).toSeconds();
            throw new LimitExceededException("creditor_portal.debtor_name_quota",
                    "Você chegou ao limite diário de consultas de nome. Tente de novo amanhã.", seconds);
        }
        // leitura do nome fora da transação da cota: o log de acesso grava sem a linha da cota travada
        CreditorTitleQueries.DebtorName name;
        try {
            name = titles.debtorName(t.id());
        } catch (RuntimeException e) {
            refundDebtorName(actor, today);
            throw e;
        }
        if (name.anonymized()) {
            refundDebtorName(actor, today);
            return new DebtorName(null);
        }
        metrics.titleRead("debtor_name");
        return new DebtorName(name.name());
    }

    /**
     * Devolve o consumo do nome que não chegou a ser mostrado, numa transação curta só da cota. Falha na devolução não
     * muda a resposta (o pior caso é um uso a mais contado no dia): WARN só com a classe do erro.
     */
    private void refundDebtorName(Actor actor, LocalDate today) {
        try {
            transaction.execute(status -> quotas.refund(actor.tenantId(), actor.id(), DEBTOR_NAME_QUOTA, today));
        } catch (RuntimeException e) {
            LOG.atWarn().addKeyValue("error", e.getClass().getSimpleName())
                    .log("Consumo da cota do nome no portal do credor não devolvido");
        }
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

    private static Portfolio portfolio(CreditorTitle t) {
        return t.portfolio() == null ? null : new Portfolio(t.portfolio().id(), t.portfolio().name());
    }

    private static Agreement agreement(CreditorAgreement a) {
        return new Agreement(a.status(), a.total(), a.discountAmount(), a.installmentCount(), a.paidCount(),
                a.overdueCount(), a.next() == null ? null
                : new NextInstallment(a.next().number(), a.next().dueDate(), a.next().amount()), a.createdOn());
    }

    /**
     * Lê uma fonte (o mesmo critério do Início): só falha técnica vira parte indisponível; recusa de acesso, regra e
     * erro de programação sobem como estão. O WARN leva só a fonte e a classe do erro.
     */
    private <T> T source(String name, List<String> unavailable, Supplier<T> read) {
        try {
            return read.get();
        } catch (TemporarilyUnavailableException | DataAccessException | TransactionException e) {
            LOG.atWarn().addKeyValue("source", name).addKeyValue("error", e.getClass().getSimpleName())
                    .log("Fonte da consulta de títulos do portal do credor indisponível");
            metrics.titleSourceUnavailable(name.toLowerCase(Locale.ROOT));
            unavailable.add(name);
            return null;
        }
    }
}
