package br.com.gestorcobranca.settlement;

import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases.ExternalPaymentCommand;
import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases.PaymentView;
import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases.ReverseCommand;
import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases.TargetInput;
import br.com.gestorcobranca.settlement.application.port.in.CommissionRuleUseCases.RuleSetCommand;
import br.com.gestorcobranca.settlement.application.port.in.CommissionRuleUseCases.RuleSetView;
import br.com.gestorcobranca.settlement.domain.model.rules.CommissionRules;
import br.com.gestorcobranca.settlement.domain.model.rules.CommissionRules.HonorariumPolicy;
import br.com.gestorcobranca.settlement.domain.model.rules.HonorariumOwnership;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.events.payment.PaymentConfirmed;
import br.com.gestorcobranca.shared.events.payment.PaymentReconciled;
import br.com.gestorcobranca.shared.events.payment.PaymentReversed;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Disponibilidade no arquivo de baixas nas ordens que antes deixavam o estorno sem disponibilidade (RC-02, decisão
 * 1726): estorno lançado antes da apuração do original (carteira sem exigência) e estorno antes da conciliação
 * exigida. O caso "conciliação antes do recebimento" (Pix) está em {@code MovementAvailabilityTest}. Recebimento sem
 * pagamento conhecido no payment ({@code payment_id} nulo) em carteira que exige conciliação nunca fica disponível
 * (decisão 1726: não há conciliação a esperar; fica fora do arquivo até a correção manual).
 */
class MovementAvailabilityOrderIT extends SettlementTestSupport {

    @Test
    void reversalBeforeTheOriginalIsRatedFollowsItWhenTheRulesArePublished() {
        provision("disp-a");
        UUID allocation = Ids.newId();
        Instant paidAt = Instant.now().minus(2, ChronoUnit.DAYS);
        publish(new PaymentConfirmed(Ids.newId(), tenant, Instant.now(), allocation, debtor, creditorB, portfolioB, null,
                new BigDecimal("100.00"), paidAt, "PROVIDER", "PIX", List.of(new PaymentConfirmed.Allocation(titleB,
                null, new BigDecimal("100.00"), "B-1/1", 18, BigDecimal.ZERO)), PaymentConfirmed.RECEIVED_BY_AGENCY));
        awaitTrue("recebimento aguardando regra", () -> count("select count(*) from settlement.receipt "
                + "where allocation_id = ? and rating_status = 'PENDING_RULES'", allocation) == 1);
        publish(new PaymentReversed(Ids.newId(), tenant, Instant.now(), Ids.newId(), allocation, debtor, creditorB,
                portfolioB, null, new BigDecimal("30.00"), "CHARGEBACK"));
        awaitTrue("estorno lançado", () -> count("select count(*) from settlement.receipt where allocation_id = ? "
                + "and kind = 'REVERSAL'", allocation) == 1);
        // regra pendente: conservador, nada disponível
        assertThat(count("select count(*) from settlement.receipt_availability a join settlement.receipt r "
                + "on r.id = a.receipt_id where r.allocation_id = ?", allocation)).isZero();

        CommissionRules rules = new CommissionRules(new BigDecimal("10"), List.of(), null,
                new HonorariumPolicy(HonorariumOwnership.CREDITOR, null), false);
        RuleSetView draft = asFinance2(() -> ruleSets.createDraft(new RuleSetCommand(contractB, rules, null)));
        asFinance1(() -> ruleSets.publish(draft.id(), LocalDate.of(2026, 1, 1)));

        awaitTrue("original e estorno disponíveis", () -> count("select count(*) from settlement.receipt_availability a "
                + "join settlement.receipt r on r.id = a.receipt_id where r.allocation_id = ?", allocation) == 2);
        assertThat(count("select count(*) from settlement.receipt_availability a join settlement.receipt r "
                + "on r.id = a.receipt_id where r.allocation_id = ? and ((r.kind = 'PAYMENT' and a.basis = 'NOT_REQUIRED') "
                + "or (r.kind = 'REVERSAL' and a.basis = 'REVERSAL'))", allocation)).isEqualTo(2);
    }

    @Test
    void reversalBeforeTheRequiredReconciliationFollowsTheOriginal() {
        provision("disp-b");
        RuleSetView draft = asFinance1(() -> ruleSets.createDraft(new RuleSetCommand(contractA,
                SettlementFlowIT.rulesA(), null)));
        asFinance2(() -> ruleSets.publish(draft.id(), LocalDate.of(2026, 1, 1)));
        Instant paidAt = Instant.now().minus(1, ChronoUnit.DAYS);
        PaymentView informed = asFinance1(() -> payments.registerExternal(new ExternalPaymentCommand(creditorA, debtor,
                new BigDecimal("200.00"), paidAt, "TRANSFER", "AGENCY_ACCOUNT", "TED-9", null,
                new TargetInput("TITLES", null, List.of(title60), null)), pdf(), null));
        if ("INFORMED".equals(informed.status())) {
            asFinance2(() -> payments.approve(informed.id(), "Comprovante conferido", false));
        }
        PaymentView payment = asFinance1(() -> payments.get(informed.id()));
        UUID allocation = payment.allocations().getFirst().id();
        awaitTrue("recebimento apurado", () -> count("select count(*) from settlement.receipt where allocation_id = ? "
                + "and kind = 'PAYMENT' and rating_status = 'RATED'", allocation) == 1);
        asFinance2(() -> payments.reverse(payment.id(), new ReverseCommand("CHARGEBACK", "Contestação do pagador")));
        awaitTrue("estorno apurado", () -> count("select count(*) from settlement.receipt where allocation_id = ? "
                + "and kind = 'REVERSAL' and rating_status = 'RATED'", allocation) == 1);
        assertThat(count("select count(*) from settlement.receipt_availability a join settlement.receipt r "
                + "on r.id = a.receipt_id where r.allocation_id = ?", allocation)).isZero();

        // a conciliação chega depois do estorno: o original e o estorno ficam disponíveis juntos
        publish(new PaymentReconciled(Ids.newId(), tenant, Instant.now(), payment.id(), creditorA, Instant.now()));
        awaitTrue("original e estorno disponíveis", () -> count("select count(*) from settlement.receipt_availability a "
                + "join settlement.receipt r on r.id = a.receipt_id where r.allocation_id = ?", allocation) == 2);

        // recebimento sem pagamento conhecido no payment, em carteira que exige conciliação: nunca disponível
        UUID orphan = Ids.newId();
        publish(new PaymentConfirmed(Ids.newId(), tenant, Instant.now(), orphan, debtor, creditorA, portfolioA, null,
                new BigDecimal("50.00"), paidAt, "PROVIDER", "PIX", List.of(new PaymentConfirmed.Allocation(title30,
                null, new BigDecimal("50.00"), "T-30/2", 30, BigDecimal.ZERO)), PaymentConfirmed.RECEIVED_BY_AGENCY));
        awaitTrue("órfão apurado", () -> count("select count(*) from settlement.receipt where allocation_id = ? "
                + "and payment_id is null and rating_status = 'RATED'", orphan) == 1);
        assertThat(count("select count(*) from settlement.receipt_availability a join settlement.receipt r "
                + "on r.id = a.receipt_id where r.allocation_id = ?", orphan)).isZero();
    }
}
