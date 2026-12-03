package br.com.gestorcobranca.settlement.application.service.reconciliation;

import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences;
import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences.TitleDisplay;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.LineWeight;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.MovementRow;
import br.com.gestorcobranca.settlement.domain.service.LargestRemainder;
import br.com.gestorcobranca.shared.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Completa as linhas movimento × título lidas do settlement com a referência de exibição do título
 * ({@code debt :: references}, em lotes de até 1000 — nunca a referência gravada no recebimento, RS-130) e com o rateio,
 * entre as linhas de pagamento e estorno do recebimento, dos valores apurados para o recebimento inteiro (honorários da
 * assessoria e do credor, comissão, valor fixo e efeito no repasse), pelos maiores restos em centavos: a soma das
 * linhas é exatamente o valor do recebimento. Honorários pelo componente de honorários de cada linha (quando todas têm
 * componentes e há honorários); o resto, pelo total da linha.
 */
@Component
public class MovementReader {

    private final ReconciliationMovements movements;
    private final TitleDisplayReferences references;

    MovementReader(ReconciliationMovements movements, TitleDisplayReferences references) {
        this.movements = movements;
        this.references = references;
    }

    /**
     * Linha completa.
     *
     * @param title referência do título no credor (nula se o debt não devolveu: título de outro credor)
     */
    public record MovementLine(MovementRow row, TitleDisplay title, BigDecimal agencyHonorarium,
                               BigDecimal creditorHonorarium, BigDecimal commission, BigDecimal fixedFee,
                               BigDecimal transferEffect) {
    }

    public List<MovementLine> complete(UUID creditorId, List<MovementRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, TitleDisplay> titles = titles(creditorId, rows);
        Map<UUID, Map<UUID, Money[]>> shares = shares(rows);
        List<MovementLine> result = new ArrayList<>();
        for (MovementRow r : rows) {
            Money[] s = shares.getOrDefault(r.receiptId(), Map.of()).get(r.lineId());
            result.add(new MovementLine(r, titles.get(r.titleId()), amount(s, 0), amount(s, 1), amount(s, 2),
                    amount(s, 3), amount(s, 4)));
        }
        return result;
    }

    private Map<UUID, TitleDisplay> titles(UUID creditorId, List<MovementRow> rows) {
        List<UUID> ids = new ArrayList<>(new LinkedHashSet<>(rows.stream().map(MovementRow::titleId).toList()));
        Map<UUID, TitleDisplay> result = new HashMap<>();
        for (int i = 0; i < ids.size(); i += TitleDisplayReferences.MAX_BATCH) {
            Set<UUID> batch = new LinkedHashSet<>(ids.subList(i, Math.min(ids.size(), i + TitleDisplayReferences.MAX_BATCH)));
            result.putAll(references.displayReferences(creditorId, batch));
        }
        return result;
    }

    /** Rateio por recebimento: honorários da assessoria, do credor, comissão, valor fixo e efeito no repasse. */
    private Map<UUID, Map<UUID, Money[]>> shares(List<MovementRow> rows) {
        Map<UUID, MovementRow> receipts = new LinkedHashMap<>();
        rows.forEach(r -> receipts.putIfAbsent(r.receiptId(), r));
        Map<UUID, List<LineWeight>> weights = new HashMap<>();
        for (LineWeight w : movements.weights(receipts.keySet())) {
            weights.computeIfAbsent(w.receiptId(), k -> new ArrayList<>()).add(w);
        }
        Map<UUID, Map<UUID, Money[]>> result = new HashMap<>();
        receipts.forEach((receiptId, r) -> {
            List<LineWeight> lines = weights.getOrDefault(receiptId, List.of());
            if (lines.isEmpty() || r.transferEffect() == null) {
                return;
            }
            List<Money> w = lines.stream().map(l -> Money.of(l.total()).abs()).toList();
            // honorários da assessoria e do credor pelo componente de honorários de cada linha (RC-03), quando todas
            // têm componentes e há honorários; senão, pelo total (como comissão, valor fixo e efeito no repasse)
            boolean byHonorarium = lines.stream().allMatch(l -> l.componentsKnown() && l.honorarium() != null)
                    && lines.stream().anyMatch(l -> l.honorarium().signum() != 0);
            List<Money> h = byHonorarium ? lines.stream().map(l -> Money.of(l.honorarium()).abs()).toList() : w;
            List<BigDecimal> totals = List.of(zero(r.agencyHonorarium()), zero(r.creditorHonorarium()),
                    zero(r.commission()), zero(r.fixedFee()), zero(r.transferEffect()));
            Map<UUID, Money[]> byLine = new HashMap<>();
            lines.forEach(l -> byLine.put(l.lineId(), new Money[totals.size()]));
            for (int k = 0; k < totals.size(); k++) {
                Money total = Money.of(totals.get(k));
                List<Money> split = LargestRemainder.split(total.abs(), k < 2 ? h : w);
                for (int i = 0; i < lines.size(); i++) {
                    byLine.get(lines.get(i).lineId())[k] = total.isNegative() ? split.get(i).negate() : split.get(i);
                }
            }
            result.put(receiptId, byLine);
        });
        return result;
    }

    private static BigDecimal amount(Money[] shares, int index) {
        return shares == null || shares[index] == null ? null : shares[index].amount();
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
