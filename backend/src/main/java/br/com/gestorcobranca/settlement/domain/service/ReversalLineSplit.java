package br.com.gestorcobranca.settlement.domain.service;

import br.com.gestorcobranca.settlement.domain.model.ReceiptLine.Components;
import br.com.gestorcobranca.shared.domain.Money;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Rateio do estorno de um recebimento entre as linhas (títulos) dele, calculado uma vez e gravado nas linhas de estorno
 * (ADR 0013): proporcional ao saldo líquido de cada linha (já descontados estornos anteriores), em centavos pelos
 * maiores restos; dentro da linha, proporcional ao saldo líquido de cada componente. Estorno do saldo inteiro devolve
 * exatamente o saldo de cada linha e componente.
 */
public final class ReversalLineSplit {

    private ReversalLineSplit() {
    }

    /**
     * Saldo líquido (positivo) de uma linha de pagamento.
     *
     * @param components saldo por componente; nulo quando a linha não tem os componentes
     */
    public record Net(UUID lineId, UUID titleId, Money total, Components components) {
    }

    /** Parte estornada (positiva) de uma linha; {@code components} nulo quando a linha não tem os componentes. */
    public record Share(Net line, Money total, Components components) {
    }

    /**
     * @param reversed valor estornado (positivo, até a soma dos saldos)
     * @param nets     saldos líquidos positivos das linhas
     * @return partes positivas (linhas sem parte ficam de fora)
     */
    public static List<Share> split(Money reversed, List<Net> nets) {
        List<Net> withBalance = nets.stream().filter(n -> n.total().isPositive()).toList();
        Money available = withBalance.stream().map(Net::total).reduce(Money.ZERO, Money::plus);
        Money toSplit = reversed.min(available);
        if (!toSplit.isPositive()) {
            return List.of();
        }
        List<Money> shares = LargestRemainder.split(toSplit, withBalance.stream().map(Net::total).toList());
        List<Share> result = new ArrayList<>();
        for (int i = 0; i < withBalance.size(); i++) {
            Net net = withBalance.get(i);
            Money share = shares.get(i);
            if (!share.isPositive()) {
                continue;
            }
            result.add(new Share(net, share, components(share, net)));
        }
        return result;
    }

    private static Components components(Money share, Net net) {
        if (net.components() == null) {
            return null;
        }
        if (share.equals(net.total())) {
            return net.components();
        }
        List<Money> weights = net.components().asList().stream().map(m -> m.max(Money.ZERO)).toList();
        return Components.of(LargestRemainder.split(share, weights));
    }
}
