package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.debt.domain.model.DebtTitle;
import br.com.gestorcobranca.debt.domain.model.LedgerEntryType;
import br.com.gestorcobranca.debt.domain.model.PaymentReceiver;
import br.com.gestorcobranca.debt.domain.model.TitleLedgerEntry;
import br.com.gestorcobranca.debt.domain.model.TitleStatus;
import br.com.gestorcobranca.debt.domain.service.TitleLedger.Posting;
import br.com.gestorcobranca.shared.domain.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static br.com.gestorcobranca.debt.domain.model.LedgerComponent.INTEREST;
import static br.com.gestorcobranca.debt.domain.model.LedgerComponent.PRINCIPAL;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Estorno do desconto junto com o estorno do pagamento do acordo que o concedeu (decisão do responsável de 02/12/2026):
 * o desconto referenciado ao pagamento é espelhado por {@code DISCOUNT_REVERSAL}, o saldo do título volta inteiro, a
 * operação é idempotente e um novo pagamento que quite o acordo concede o desconto de novo.
 */
class TitleLedgerDiscountReversalTest {

    private static final Instant T0 = Instant.parse("2026-11-01T12:00:00Z");

    private DebtTitle title;
    private final List<TitleLedgerEntry> ledger = new ArrayList<>();
    private final UUID agreement = UUID.randomUUID();

    @BeforeEach
    void openTitle() {
        title = new DebtTitle(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, "T-1", 1,
                LocalDate.of(2026, 1, 10), Money.of("1000.00"), UUID.randomUUID());
        apply(TitleLedger.open(title, T0, TitleLedgerEntry.REF_IMPORT_BATCH, title.getImportBatchId()));
        apply(TitleLedger.applyCharges(title, ledger, TitleLedgerEntry.REF_AGREEMENT, agreement,
                Map.of(INTEREST, Money.of("200.00")), T0, null));
    }

    private Posting apply(Posting posting) {
        ledger.addAll(posting.entries());
        return posting;
    }

    /** Pagamento que quita o acordo: 900 de principal e 100 de juros; desconto de 100 de principal e 100 de juros. */
    private void settle(UUID payment, Instant at) {
        apply(TitleLedger.applyPayment(title, ledger, payment, Map.of(PRINCIPAL, Money.of("900.00"),
                INTEREST, Money.of("100.00")), at, PaymentReceiver.AGENCY));
        apply(TitleLedger.applyDiscount(title, ledger, LedgerEntryType.DISCOUNT, agreement, payment,
                Map.of(PRINCIPAL, Money.of("100.00"), INTEREST, Money.of("100.00")), at, "Desconto do acordo"));
    }

    @Test
    void reversingThePaymentAndItsDiscountRestoresTheWholeBalance() {
        UUID payment = UUID.randomUUID();
        settle(payment, T0.plusSeconds(60));
        assertThat(title.getStatus()).isEqualTo(TitleStatus.SETTLED);
        assertThat(ledger).filteredOn(e -> e.getEntryType() == LedgerEntryType.DISCOUNT)
                .allSatisfy(e -> {
                    assertThat(e.getReferenceType()).isEqualTo(TitleLedgerEntry.REF_AGREEMENT_PAYMENT);
                    assertThat(e.getReferenceId()).isEqualTo(payment);
                });

        apply(TitleLedger.reversePayment(title, ledger, payment, T0.plusSeconds(120), "CHARGEBACK"));
        assertThat(title.getOpenBalance()).isEqualTo(Money.of("1000.00"));
        Posting reversal = apply(TitleLedger.reverseDiscount(title, ledger, payment, T0.plusSeconds(120), "CHARGEBACK"));

        assertThat(reversal.applied()).isTrue();
        assertThat(reversal.entries()).allSatisfy(e -> {
            assertThat(e.getEntryType()).isEqualTo(LedgerEntryType.DISCOUNT_REVERSAL);
            assertThat(e.getAmount().isPositive()).isTrue();
        });
        // saldo volta inteiro: 1000 de principal + 200 de juros reconhecidos
        assertThat(title.getOpenBalance()).isEqualTo(Money.of("1200.00"));
        assertThat(title.getStatus()).isEqualTo(TitleStatus.OPEN);
        TitleBalance balance = TitleBalance.of(ledger);
        assertThat(balance.components().get(PRINCIPAL).discounted()).isEqualTo(Money.ZERO);
        assertThat(balance.paidTotal()).isEqualTo(Money.ZERO);

        // idempotente: repetir não lança nada
        assertThat(TitleLedger.reverseDiscount(title, ledger, payment, T0.plusSeconds(180), "CHARGEBACK").applied())
                .isFalse();
    }

    @Test
    void aNewSettlingPaymentGrantsTheDiscountAgain() {
        UUID first = UUID.randomUUID();
        settle(first, T0.plusSeconds(60));
        apply(TitleLedger.reversePayment(title, ledger, first, T0.plusSeconds(120), "CHARGEBACK"));
        apply(TitleLedger.reverseDiscount(title, ledger, first, T0.plusSeconds(120), "CHARGEBACK"));

        settle(UUID.randomUUID(), T0.plusSeconds(240));

        assertThat(title.getStatus()).isEqualTo(TitleStatus.SETTLED);
        assertThat(title.getOpenBalance()).isEqualTo(Money.ZERO);
    }

    @Test
    void paymentWithoutDiscountReversesNothing() {
        UUID payment = UUID.randomUUID();
        apply(TitleLedger.applyPayment(title, ledger, payment, Map.of(PRINCIPAL, Money.of("100.00")),
                T0.plusSeconds(60), PaymentReceiver.AGENCY));
        apply(TitleLedger.reversePayment(title, ledger, payment, T0.plusSeconds(120), "CHARGEBACK"));

        assertThat(TitleLedger.reverseDiscount(title, ledger, payment, T0.plusSeconds(120), "CHARGEBACK").applied())
                .isFalse();
        assertThat(title.getOpenBalance()).isEqualTo(Money.of("1200.00"));
    }

    @Test
    void discountReversalIsAcceptedOnASettledTitle() {
        // o desconto é estornado mesmo que o título esteja quitado (ex.: titular eliminado, decisão 1603)
        assertThat(LedgerEntryType.DISCOUNT_REVERSAL.acceptsAmount(Money.of("1.00"))).isTrue();
        assertThat(LedgerEntryType.DISCOUNT_REVERSAL.acceptsAmount(Money.of("-1.00"))).isFalse();
        UUID payment = UUID.randomUUID();
        settle(payment, T0.plusSeconds(60));
        title.requireAcceptsPosting(LedgerEntryType.DISCOUNT_REVERSAL);
    }
}
