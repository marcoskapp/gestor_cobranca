package br.com.gestorcobranca.settlement.application.service;

import br.com.gestorcobranca.settlement.application.port.out.SettlementSources.AgreementPaymentFacts;
import br.com.gestorcobranca.settlement.application.port.out.SettlementSources.ComponentShare;
import br.com.gestorcobranca.settlement.application.port.out.SettlementSources.ConcessionShare;
import br.com.gestorcobranca.settlement.application.port.out.SettlementSources.InstallmentShare;
import br.com.gestorcobranca.settlement.domain.model.LineKind;
import br.com.gestorcobranca.settlement.domain.model.Receipt;
import br.com.gestorcobranca.settlement.domain.model.ReceiptLine;
import br.com.gestorcobranca.settlement.domain.model.ReceiptLine.Components;
import br.com.gestorcobranca.settlement.domain.repository.MovementRepository;
import br.com.gestorcobranca.settlement.domain.service.ReversalLineSplit;
import br.com.gestorcobranca.shared.domain.Money;
import br.com.gestorcobranca.shared.events.payment.PaymentConfirmed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Linhas movimento × título dos recebimentos ({@code settlement.receipt_line}), gravadas no mesmo lançamento do
 * recebimento (ADR 0013): a fonte da ficha do demonstrativo no portal do credor e do arquivo de baixas.
 * <ul>
 *   <li>avulso: uma linha {@code PAYMENT} com a decomposição do {@code PaymentConfirmed} (evento antigo, sem ela: só o
 *       total, "componentes não disponíveis") e a situação do título depois do pagamento;</li>
 *   <li>acordo: uma linha {@code PAYMENT} por título, com os componentes da distribuição do negotiation, as parcelas
 *       pagas e a situação do acordo depois do pagamento; uma linha {@code DISCOUNT} por título com desconto concedido
 *       por este pagamento;</li>
 *   <li>estorno: linhas {@code REVERSAL} com o rateio do estorno entre as linhas do original (calculado aqui, uma vez)
 *       e, no primeiro estorno, {@code DISCOUNT_REVERSAL} de cada desconto ainda não estornado (decisão do responsável
 *       de 02/12/2026: o desconto é estornado junto com o pagamento que o concedeu).</li>
 * </ul>
 */
@Component
class MovementPosting {

    private static final Logger LOG = LoggerFactory.getLogger(MovementPosting.class);

    private final MovementRepository movements;
    private final SettlementMetrics metrics;

    MovementPosting(MovementRepository movements, SettlementMetrics metrics) {
        this.movements = movements;
        this.metrics = metrics;
    }

    /** Linha do pagamento avulso. */
    void titlePayment(Receipt r, PaymentConfirmed.Allocation allocation) {
        PaymentConfirmed.Components c = allocation.components();
        Components components = null;
        if (c != null && Money.of(c.total()).equals(r.getAmount())) {
            components = new Components(Money.ofNullable(c.principal()), Money.ofNullable(c.interest()),
                    Money.ofNullable(c.fine()), Money.ofNullable(c.fees()), Money.ofNullable(c.honorarium()));
        } else if (c != null) {
            LOG.atWarn().addKeyValue("receiptId", r.getId())
                    .log("Decomposição do pagamento avulso não soma o valor alocado; linha sem componentes");
            metrics.movementLines("components_unknown");
        } else {
            metrics.movementLines("components_unknown");
        }
        movements.save(ReceiptLine.of(new ReceiptLine.Data(r.getId(), r.getCreditorId(), LineKind.PAYMENT, null,
                r.getTitleId(), null, null, components, r.getAmount(), allocation.titleStatusAfter(), null,
                r.getPaidOn())));
    }

    /** Linhas do pagamento de acordo (por título) e dos descontos concedidos por ele. */
    void agreementPayment(Receipt r, AgreementPaymentFacts d, String agreementStatusAfter) {
        List<Integer> installments = d.installments().stream().map(InstallmentShare::number).filter(n -> n > 0)
                .distinct().sorted().toList();
        Map<UUID, Map<String, Money>> byTitle = new LinkedHashMap<>();
        for (ComponentShare c : d.components()) {
            if (c.titleId() == null || c.amount() == null || c.amount().signum() <= 0) {
                continue;
            }
            byTitle.computeIfAbsent(c.titleId(), k -> new LinkedHashMap<>()).merge(c.component(), Money.of(c.amount()),
                    Money::plus);
        }
        Money lines = Money.ZERO;
        for (Map.Entry<UUID, Map<String, Money>> e : byTitle.entrySet()) {
            Components components = components(e.getValue());
            lines = lines.plus(components.total());
            movements.save(ReceiptLine.of(new ReceiptLine.Data(r.getId(), r.getCreditorId(), LineKind.PAYMENT, null,
                    e.getKey(), r.getAgreementId(), installments, components, null, null,
                    status(agreementStatusAfter), r.getPaidOn())));
        }
        if (!lines.equals(r.getAmount())) {
            LOG.atWarn().addKeyValue("receiptId", r.getId()).addKeyValue("agreementId", r.getAgreementId())
                    .log("Distribuição do pagamento do acordo por título não soma o valor aplicado");
            metrics.movementLines("mismatch");
        }
        Map<UUID, Map<String, Money>> discounts = new LinkedHashMap<>();
        for (ConcessionShare c : d.concessions()) {
            if (c.titleId() == null || c.amount() == null || c.amount().signum() <= 0 || !"DISCOUNT".equals(c.type())) {
                continue;
            }
            discounts.computeIfAbsent(c.titleId(), k -> new LinkedHashMap<>()).merge(c.component(), Money.of(c.amount()),
                    Money::plus);
        }
        discounts.forEach((titleId, parts) -> movements.save(ReceiptLine.of(new ReceiptLine.Data(r.getId(),
                r.getCreditorId(), LineKind.DISCOUNT, null, titleId, r.getAgreementId(), installments,
                components(parts), null, null, status(agreementStatusAfter), r.getPaidOn()))));
    }

    /**
     * Linhas do estorno {@code reversal} do recebimento {@code original}: rateio entre as linhas de pagamento pelo saldo
     * líquido e, no primeiro estorno, o estorno dos descontos concedidos pelo pagamento.
     */
    void reversal(Receipt reversal, Receipt original) {
        List<ReceiptLine> originalLines = movements.findLinesByReceiptId(original.getId());
        if (originalLines.isEmpty()) {
            // recebimento lançado antes das linhas (pré-produção, sem carga dos antigos): o estorno fica sem linha
            LOG.atInfo().addKeyValue("receiptId", original.getId())
                    .log("Recebimento sem linhas por título; estorno registrado sem linhas");
            return;
        }
        List<ReceiptLine> payments = originalLines.stream().filter(l -> l.getKind() == LineKind.PAYMENT).toList();
        List<ReceiptLine> discounts = originalLines.stream().filter(l -> l.getKind() == LineKind.DISCOUNT).toList();
        Set<UUID> ids = originalLines.stream().map(ReceiptLine::getId).collect(Collectors.toSet());
        List<ReceiptLine> previous = movements.findLinesByReversesLineIdIn(ids);
        List<ReversalLineSplit.Net> nets = new ArrayList<>();
        for (ReceiptLine p : payments) {
            Money total = p.getTotal();
            Components components = p.components();
            for (ReceiptLine prev : previous) {
                if (p.getId().equals(prev.getReversesLineId())) {
                    total = total.plus(prev.getTotal());
                    components = components == null || prev.components() == null ? null
                            : components.plus(prev.components());
                }
            }
            nets.add(new ReversalLineSplit.Net(p.getId(), p.getTitleId(), total, components));
        }
        Map<UUID, ReceiptLine> byId = payments.stream().collect(Collectors.toMap(ReceiptLine::getId, l -> l));
        for (ReversalLineSplit.Share share : ReversalLineSplit.split(reversal.getAmount().negate(), nets)) {
            ReceiptLine line = byId.get(share.line().lineId());
            movements.save(ReceiptLine.of(new ReceiptLine.Data(reversal.getId(), reversal.getCreditorId(),
                    LineKind.REVERSAL, line.getId(), line.getTitleId(), line.getAgreementId(),
                    line.installmentNumberList(), share.components() == null ? null : share.components().negate(),
                    share.total().negate(), null, null, reversal.getCompetenceDate())));
        }
        Set<UUID> reversedDiscounts = previous.stream().filter(l -> l.getKind() == LineKind.DISCOUNT_REVERSAL)
                .map(ReceiptLine::getReversesLineId).filter(Objects::nonNull).collect(Collectors.toSet());
        for (ReceiptLine discount : discounts) {
            if (reversedDiscounts.contains(discount.getId())) {
                continue;
            }
            Components c = discount.components();
            movements.save(ReceiptLine.of(new ReceiptLine.Data(reversal.getId(), reversal.getCreditorId(),
                    LineKind.DISCOUNT_REVERSAL, discount.getId(), discount.getTitleId(), discount.getAgreementId(),
                    discount.installmentNumberList(), c == null ? null : c.negate(), discount.getTotal().negate(), null,
                    null, reversal.getCompetenceDate())));
        }
    }

    private static Components components(Map<String, Money> parts) {
        Map<Part, Money> sum = new EnumMap<>(Part.class);
        parts.forEach((name, value) -> sum.merge(Part.of(name), value, Money::plus));
        return new Components(sum.get(Part.PRINCIPAL), sum.get(Part.INTEREST), sum.get(Part.FINE), sum.get(Part.FEES),
                sum.get(Part.HONORARIUM));
    }

    private static String status(String agreementStatus) {
        return agreementStatus == null || agreementStatus.isBlank() ? null : agreementStatus;
    }

    /**
     * Componente do razão do título. A correção monetária da negociação vem como encargo (FEES) e os juros do
     * parcelamento como juros (INTEREST), como no razão do debt ({@code LedgerPart}); componente desconhecido vai a
     * encargos.
     */
    private enum Part {
        PRINCIPAL, INTEREST, FINE, FEES, HONORARIUM;

        static Part of(String name) {
            if (name == null) {
                return FEES;
            }
            return switch (name) {
                case "PRINCIPAL" -> PRINCIPAL;
                case "INTEREST" -> INTEREST;
                case "FINE" -> FINE;
                case "HONORARIUM" -> HONORARIUM;
                default -> FEES;
            };
        }
    }
}
