package br.com.gestorcobranca.settlement.domain.service;

import br.com.gestorcobranca.settlement.domain.model.ReceiptLine.Components;
import br.com.gestorcobranca.settlement.domain.service.ReversalLineSplit.Net;
import br.com.gestorcobranca.settlement.domain.service.ReversalLineSplit.Share;
import br.com.gestorcobranca.shared.domain.Money;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReversalLineSplitTest {

    private static Money m(String v) {
        return Money.of(v);
    }

    private static Components c(String principal, String interest, String honorarium) {
        return new Components(m(principal), m(interest), Money.ZERO, Money.ZERO, m(honorarium));
    }

    @Test
    void fullReversalReturnsEachLineAndComponentExactly() {
        Net a = new Net(UUID.randomUUID(), UUID.randomUUID(), m("700.00"), c("600.00", "40.00", "60.00"));
        Net b = new Net(UUID.randomUUID(), UUID.randomUUID(), m("300.01"), c("300.01", "0.00", "0.00"));

        List<Share> shares = ReversalLineSplit.split(m("1000.01"), List.of(a, b));

        assertThat(shares).extracting(Share::total).containsExactly(m("700.00"), m("300.01"));
        assertThat(shares.get(0).components()).isEqualTo(a.components());
        assertThat(shares.get(1).components()).isEqualTo(b.components());
    }

    @Test
    void partialReversalIsProportionalAndSumsExactlyInCents() {
        Net a = new Net(UUID.randomUUID(), UUID.randomUUID(), m("100.00"), c("90.00", "5.00", "5.00"));
        Net b = new Net(UUID.randomUUID(), UUID.randomUUID(), m("200.00"), null);

        List<Share> shares = ReversalLineSplit.split(m("100.00"), List.of(a, b));

        assertThat(shares.stream().map(Share::total).reduce(Money.ZERO, Money::plus)).isEqualTo(m("100.00"));
        assertThat(shares.get(0).total()).isEqualTo(m("33.33"));
        assertThat(shares.get(0).components().total()).isEqualTo(m("33.33"));
        assertThat(shares.get(1).components()).isNull();
    }

    @Test
    void linesWithoutBalanceAreLeftOut() {
        Net reversed = new Net(UUID.randomUUID(), UUID.randomUUID(), Money.ZERO, null);
        Net open = new Net(UUID.randomUUID(), UUID.randomUUID(), m("50.00"), null);

        assertThat(ReversalLineSplit.split(m("80.00"), List.of(reversed, open))).singleElement()
                .satisfies(s -> assertThat(s.total()).isEqualTo(m("50.00")));
    }
}
