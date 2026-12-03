package br.com.gestorcobranca.settlement.application.service;

import br.com.gestorcobranca.settlement.application.port.out.SettlementLocks;
import br.com.gestorcobranca.settlement.domain.model.AvailabilityBasis;
import br.com.gestorcobranca.settlement.domain.model.PaymentReconciliation;
import br.com.gestorcobranca.settlement.domain.model.Receipt;
import br.com.gestorcobranca.settlement.domain.model.ReceiptAvailability;
import br.com.gestorcobranca.settlement.domain.model.rules.PaymentType;
import br.com.gestorcobranca.settlement.domain.model.rules.ReceivedBy;
import br.com.gestorcobranca.settlement.domain.repository.MovementRepository;
import br.com.gestorcobranca.settlement.domain.repository.ReceiptRepository;
import br.com.gestorcobranca.shared.domain.Money;
import br.com.gestorcobranca.shared.events.payment.PaymentReconciled;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Disponibilidade no arquivo de baixas (AQ-01, AQ-07, RC-02) nas três ordens possíveis dos eventos e com o estorno
 * esperando o original. Repositório em memória; o lock do credor vem antes de qualquer leitura.
 */
class MovementAvailabilityTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    private final Map<UUID, ReceiptAvailability> available = new HashMap<>();
    private final Map<UUID, PaymentReconciliation> reconciliations = new HashMap<>();
    private final List<Receipt> stored = new ArrayList<>();
    private final MovementRepository movements = mock(MovementRepository.class);
    private final ReceiptRepository receipts = mock(ReceiptRepository.class);
    private final SettlementLocks locks = mock(SettlementLocks.class);
    private final MovementAvailability availability = new MovementAvailability(movements, receipts, locks,
            mock(SettlementMetrics.class), Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneOffset.UTC));
    private final UUID creditor = UUID.randomUUID();
    private final UUID payment = UUID.randomUUID();

    MovementAvailabilityTest() {
        when(movements.findAvailability(any())).thenAnswer(i -> Optional.ofNullable(available.get(i.<UUID>getArgument(0))));
        when(movements.insertAvailabilityIfAbsent(any(), any())).thenAnswer(i -> {
            ReceiptAvailability a = i.getArgument(1);
            return available.putIfAbsent(a.getReceiptId(), a) == null;
        });
        when(movements.findReconciliation(any())).thenAnswer(i ->
                Optional.ofNullable(reconciliations.get(i.<UUID>getArgument(0))));
        org.mockito.Mockito.doAnswer(i -> {
            PaymentReconciliation r = i.getArgument(1);
            reconciliations.putIfAbsent(r.getPaymentId(), r);
            return null;
        }).when(movements).insertReconciliationIfAbsent(any(), any());
        when(receipts.findByPaymentId(any())).thenAnswer(i -> stored.stream()
                .filter(r -> i.getArgument(0).equals(r.getPaymentId())).toList());
        when(receipts.findByReversesReceiptId(any())).thenAnswer(i -> stored.stream()
                .filter(r -> i.getArgument(0).equals(r.getReversesReceiptId())).toList());
    }

    private Receipt receipt(ReceivedBy receivedBy) {
        Receipt r = Receipt.payment(new Receipt.PaymentData(UUID.randomUUID(), payment, UUID.randomUUID(), null,
                creditor, null, null, null, UUID.randomUUID(), Money.of("100.00"), Money.ZERO, 0, PaymentType.LUMP_SUM,
                receivedBy, false, "PIX", "PROVIDER", TODAY.minusDays(1), "{}"));
        stored.add(r);
        return r;
    }

    private Receipt reversalOf(Receipt original) {
        Receipt r = original.reversal(Money.of("40.00"), Money.ZERO, UUID.randomUUID(), "CHARGEBACK", TODAY);
        stored.add(r);
        return r;
    }

    private PaymentReconciled reconciledEvent() {
        return new PaymentReconciled(UUID.randomUUID(), UUID.randomUUID(), Instant.now(), payment, creditor, Instant.now());
    }

    private AvailabilityBasis basis(Receipt r) {
        ReceiptAvailability a = available.get(r.getId());
        return a == null ? null : a.getBasis();
    }

    @Test
    void postedThenReconciledThenRatedRequiringReconciliation() {
        Receipt r = receipt(ReceivedBy.AGENCY);
        availability.posted(r, false);
        assertThat(basis(r)).isNull();
        availability.reconciled(reconciledEvent());
        assertThat(basis(r)).isEqualTo(AvailabilityBasis.RECONCILED);
        availability.rated(r, true);
        assertThat(basis(r)).isEqualTo(AvailabilityBasis.RECONCILED);
        assertThat(available.get(r.getId()).getAvailableOn()).isEqualTo(TODAY);
    }

    @Test
    void reconciliationBeforeThePostingIsSeenByThePosting() {
        availability.reconciled(reconciledEvent());
        Receipt r = receipt(ReceivedBy.AGENCY);
        availability.posted(r, false);
        assertThat(basis(r)).isEqualTo(AvailabilityBasis.RECONCILED);
    }

    @Test
    void pendingRulesIsConservativeAndRatingAfterReconciliationKeepsIt() {
        Receipt r = receipt(ReceivedBy.AGENCY);
        availability.posted(r, false);
        assertThat(basis(r)).isNull();
        availability.reconciled(reconciledEvent());
        availability.rated(r, false);
        assertThat(basis(r)).isEqualTo(AvailabilityBasis.RECONCILED);
    }

    @Test
    void ratedWithoutRequirementIsAvailableAndCreditorReceivedRightAway() {
        Receipt agency = Receipt.payment(new Receipt.PaymentData(UUID.randomUUID(), null, UUID.randomUUID(), null,
                creditor, null, null, null, UUID.randomUUID(), Money.of("10.00"), Money.ZERO, 0, PaymentType.LUMP_SUM,
                ReceivedBy.AGENCY, false, "PIX", "PROVIDER", TODAY, "{}"));
        availability.posted(agency, false);
        assertThat(basis(agency)).isNull();
        availability.rated(agency, false);
        assertThat(basis(agency)).isEqualTo(AvailabilityBasis.NOT_REQUIRED);

        Receipt direct = receipt(ReceivedBy.CREDITOR);
        availability.posted(direct, false);
        assertThat(basis(direct)).isEqualTo(AvailabilityBasis.CREDITOR_RECEIVED);
    }

    @Test
    void reversalWaitsForTheOriginalAndFollowsIt() {
        Receipt r = receipt(ReceivedBy.AGENCY);
        availability.posted(r, false);
        Receipt reversal = reversalOf(r);
        availability.posted(reversal, false);
        assertThat(basis(reversal)).isNull();

        availability.reconciled(reconciledEvent());

        assertThat(basis(r)).isEqualTo(AvailabilityBasis.RECONCILED);
        assertThat(basis(reversal)).isEqualTo(AvailabilityBasis.REVERSAL);
    }

    @Test
    void theCreditorLockIsTakenBeforeAnyRead() {
        Receipt r = receipt(ReceivedBy.AGENCY);
        availability.posted(r, false);
        availability.reconciled(reconciledEvent());
        InOrder order = inOrder(locks, movements);
        order.verify(locks).lockCreditor(creditor);
        order.verify(movements).findReconciliation(payment);
        InOrder reconcile = inOrder(locks, movements);
        reconcile.verify(locks).lockPayment(payment);
        reconcile.verify(locks).lockCreditor(eq(creditor));
        reconcile.verify(movements).insertReconciliationIfAbsent(any(), any());
    }
}
