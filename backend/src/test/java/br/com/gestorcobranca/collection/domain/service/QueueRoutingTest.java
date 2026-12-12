package br.com.gestorcobranca.collection.domain.service;

import br.com.gestorcobranca.collection.domain.model.CaseBalance;
import br.com.gestorcobranca.collection.domain.model.CaseOrdering;
import br.com.gestorcobranca.collection.domain.model.CloseReason;
import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.model.CollectionQueue;
import br.com.gestorcobranca.collection.domain.model.CollectionQueue.QueueDefinition;
import br.com.gestorcobranca.collection.domain.model.DistributionStrategy;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueueRoutingTest {

    static final LocalDate TODAY = LocalDate.of(2026, 10, 23);
    static final Instant NOW = Instant.parse("2026-10-23T15:00:00Z");
    static final UUID CREDITOR = UUID.randomUUID();

    static CollectionQueue queue(String code, int priority, UUID creditor, Integer minOverdue, Integer maxOverdue,
                                 String minBalance) {
        return new CollectionQueue(code, new QueueDefinition("Fila " + code, null, priority, creditor, null, minOverdue,
                maxOverdue, minBalance == null ? null : Money.of(minBalance), null, null, null, CaseOrdering.OLDEST_OVERDUE,
                DistributionStrategy.PULL, null, Set.of(), false, false, null, null, null));
    }

    static CollectionCase caseOf(UUID creditor, int daysOverdue, String balance) {
        return new CollectionCase(UUID.randomUUID(), creditor, UUID.randomUUID(),
                new CaseBalance(Money.of(balance), Money.of(balance), 1, 0, 0, TODAY.minusDays(daysOverdue)),
                Instant.parse("2026-10-23T12:00:00Z"));
    }

    @Test
    void firstMatchingActiveQueueByPriorityWins() {
        CollectionQueue early = queue("EARLY", 10, CREDITOR, 0, 30, null);
        CollectionQueue late = queue("LATE", 20, CREDITOR, 31, null, null);
        CollectionQueue vip = queue("VIP", 5, null, null, null, "10000.00");
        CollectionQueue fallback = queue("ALL", 100, null, null, null, null);
        List<CollectionQueue> queues = List.of(fallback, late, early, vip);
        assertThat(QueueRouter.route(caseOf(CREDITOR, 10, "100.00"), queues, TODAY, NOW)).contains(early);
        assertThat(QueueRouter.route(caseOf(CREDITOR, 90, "100.00"), queues, TODAY, NOW)).contains(late);
        assertThat(QueueRouter.route(caseOf(CREDITOR, 90, "20000.00"), queues, TODAY, NOW)).contains(vip);
        assertThat(QueueRouter.route(caseOf(UUID.randomUUID(), 10, "100.00"), queues, TODAY, NOW)).contains(fallback);
        vip.deactivate();
        assertThat(QueueRouter.route(caseOf(CREDITOR, 90, "20000.00"), queues, TODAY, NOW)).contains(late);
    }

    @Test
    void closedCasesAndScoreCriteria() {
        CollectionCase closed = caseOf(CREDITOR, 10, "100.00");
        closed.close(CloseReason.MANUAL, "x", Instant.now());
        assertThat(QueueRouter.route(closed, List.of(queue("ALL", 1, null, null, null, null)), TODAY, NOW)).isEmpty();
        CollectionQueue scored = new CollectionQueue("SCORE", new QueueDefinition("Score", null, 1, null, null, null, null,
                null, null, 500, null, null, null, null, Set.of(), false, false, null, null, null));
        assertThat(scored.matches(caseOf(CREDITOR, 1, "1.00"), TODAY, NOW)).isFalse();
    }

    /** Critério "só devedores com contato novo" (contatos-recebidos.md §4): vale até o fim da novidade. */
    @Test
    void newContactCriterionFollowsTheNoveltyWindow() {
        CollectionQueue newContact = new CollectionQueue("NEW", new QueueDefinition("Contato novo", null, 1, null, null,
                null, null, null, null, null, null, null, null, null, Set.of(), false, true, null, null, null));
        CollectionQueue fallback = queue("ALL", 100, null, null, null, null);
        CollectionCase c = caseOf(CREDITOR, 10, "100.00");
        assertThat(QueueRouter.route(c, List.of(newContact, fallback), TODAY, NOW)).contains(fallback);
        assertThat(c.applyNewContactUntil(NOW.plusSeconds(3600))).isTrue();
        assertThat(c.applyNewContactUntil(NOW.plusSeconds(3600))).isFalse();
        assertThat(QueueRouter.route(c, List.of(newContact, fallback), TODAY, NOW)).contains(newContact);
        // janela vencida: o caso volta para a fila geral mesmo antes da varredura diária
        assertThat(QueueRouter.route(c, List.of(newContact, fallback), TODAY, NOW.plusSeconds(7200))).contains(fallback);
        assertThat(newContact.isNewContactOnly()).isTrue();
    }

    /** Critério de tipo de pessoa (cobranca-b2b.md §9): caso sem tipo conhecido não entra na fila PF/PJ. */
    @Test
    void personTypeCriterion() {
        CollectionQueue companies = new CollectionQueue("PJ", new QueueDefinition("Empresas", null, 1, null, null,
                null, null, null, null, null, null, null, null, null, Set.of(), false, false, "company", null, null));
        assertThat(companies.getPersonType()).isEqualTo("COMPANY");
        CollectionCase unknown = caseOf(CREDITOR, 10, "100.00");
        assertThat(companies.matches(unknown, TODAY, NOW)).isFalse();
        CollectionCase company = caseOf(CREDITOR, 10, "100.00");
        company.identifyDebtorPersonType("COMPANY");
        assertThat(companies.matches(company, TODAY, NOW)).isTrue();
        CollectionCase individual = caseOf(CREDITOR, 10, "100.00");
        individual.identifyDebtorPersonType("INDIVIDUAL");
        assertThat(companies.matches(individual, TODAY, NOW)).isFalse();
        assertThatThrownBy(() -> new CollectionQueue("X", new QueueDefinition("x", null, 1, null, null, null, null, null,
                null, null, null, null, null, null, Set.of(), false, false, "OUTRO", null, null)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void definitionIsValidated() {
        assertThatThrownBy(() -> queue("BAD", 1, null, 30, 10, null)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new CollectionQueue("P", new QueueDefinition("x", null, 1, null, UUID.randomUUID(), null,
                null, null, null, null, null, null, null, null, Set.of(), false, false, null, null, null))).isInstanceOf(BusinessRuleException.class);
        CollectionQueue q = queue("served", 1, null, null, null, null);
        assertThat(q.getCode()).isEqualTo("SERVED");
        assertThat(q.isServedBy(Set.of())).isTrue();
    }

    @Test
    void bandsAreStableLabels() {
        assertThat(OperationBands.overdueBand(0)).isEqualTo("0-30");
        assertThat(OperationBands.overdueBand(31)).isEqualTo("31-90");
        assertThat(OperationBands.overdueBand(400)).isEqualTo("361+");
        assertThat(OperationBands.valueBand(Money.of("499.99"))).isEqualTo("0-500");
        assertThat(OperationBands.valueBand(Money.of("500.00"))).isEqualTo("500-1k");
        assertThat(OperationBands.valueBand(Money.of("25000.00"))).isEqualTo("20k+");
    }

    /** Critério de situação da empresa (F2.3c-2): só PJ com o resumo em vigor; sem efeito (nulo) nunca casa. */
    @Test
    void companyStatusCriterion() {
        CollectionQueue alerts = new CollectionQueue("ALERT", new QueueDefinition("Alerta", null, 1, null, null,
                null, null, null, null, null, null, null, null, null, Set.of(), false, false, "COMPANY", null,
                Set.of("ALERT", "PARTIAL")));
        assertThat(alerts.isQualificationRestricted()).isTrue();
        assertThat(alerts.getCompanyStatuses()).containsExactlyInAnyOrder("ALERT", "PARTIAL");
        CollectionCase company = caseOf(CREDITOR, 10, "100.00");
        company.identifyDebtorPersonType("COMPANY");
        assertThat(alerts.matches(company, TODAY, NOW)).isFalse();
        assertThat(company.applyCompanyStatus("ALERT")).isTrue();
        assertThat(company.applyCompanyStatus("ALERT")).isFalse();
        assertThat(alerts.matches(company, TODAY, NOW)).isTrue();
        company.applyCompanyStatus("VERIFIED");
        assertThat(alerts.matches(company, TODAY, NOW)).isFalse();
        company.applyCompanyStatus(null);
        assertThat(alerts.matches(company, TODAY, NOW)).isFalse();
        // sem tipo de pessoa exigido, a fila restrita continua sem casar caso sem resumo (PF)
        CollectionQueue anyPerson = new CollectionQueue("ANY", new QueueDefinition("Qualquer", null, 1, null, null,
                null, null, null, null, null, null, null, null, null, Set.of(), false, false, null, null,
                Set.of("NOT_VERIFIED")));
        CollectionCase person = caseOf(CREDITOR, 10, "100.00");
        person.identifyDebtorPersonType("INDIVIDUAL");
        assertThat(anyPerson.matches(person, TODAY, NOW)).isFalse();
        assertThat(queue("ALL", 1, null, null, null, null).isQualificationRestricted()).isFalse();
    }

    @Test
    void companyStatusCriterionRejectsInvalidValuesAndPersonQueues() {
        assertThatThrownBy(() -> new CollectionQueue("X", new QueueDefinition("X", null, 1, null, null, null, null, null,
                null, null, null, null, null, null, Set.of(), false, false, null, null, Set.of("BAIXADA"))))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> new CollectionQueue("X", new QueueDefinition("X", null, 1, null, null, null, null, null,
                null, null, null, null, null, null, Set.of(), false, false, "INDIVIDUAL", null, Set.of("ALERT"))))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void routingRecordsWhetherTheQueueIsRestricted() {
        CollectionCase c = caseOf(CREDITOR, 10, "100.00");
        UUID queueId = UUID.randomUUID();
        assertThat(c.routeTo(queueId, false)).isTrue();
        assertThat(c.routeTo(queueId, true)).isTrue();
        assertThat(c.isQueueRestricted()).isTrue();
        assertThat(c.routeTo(queueId, true)).isFalse();
        assertThat(c.routeTo(null, true)).isTrue();
        assertThat(c.isQueueRestricted()).isFalse();
    }
}
