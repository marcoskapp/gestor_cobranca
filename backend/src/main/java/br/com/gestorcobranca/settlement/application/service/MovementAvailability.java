package br.com.gestorcobranca.settlement.application.service;

import br.com.gestorcobranca.settlement.application.port.out.SettlementLocks;
import br.com.gestorcobranca.settlement.domain.model.AvailabilityBasis;
import br.com.gestorcobranca.settlement.domain.model.PaymentReconciliation;
import br.com.gestorcobranca.settlement.domain.model.Receipt;
import br.com.gestorcobranca.settlement.domain.model.ReceiptAvailability;
import br.com.gestorcobranca.settlement.domain.model.ReceiptKind;
import br.com.gestorcobranca.settlement.domain.model.rules.ReceivedBy;
import br.com.gestorcobranca.settlement.domain.repository.MovementRepository;
import br.com.gestorcobranca.settlement.domain.repository.ReceiptRepository;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.events.payment.PaymentReconciled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;

/**
 * Quando cada recebimento passa a sair no arquivo de baixas do credor ({@code settlement.receipt_availability}, AQ-01).
 * Serviço único, chamado pelo lançamento ({@link ReceiptPostingService}), pela apuração ({@link RatingService}) e pelo
 * consumidor de {@code PaymentReconciled}:
 * <ul>
 *   <li>pago diretamente ao credor → data do registro ({@code CREDITOR_RECEIVED});</li>
 *   <li>carteira sem exigência de conciliação (regra apurada) → data do registro ({@code NOT_REQUIRED});</li>
 *   <li>carteira com exigência (decisão 106) ou regra ainda pendente ({@code PENDING_RULES}, conservador) → data da
 *       conciliação ({@code RECONCILED});</li>
 *   <li>estorno → data do registro, só depois do original disponível ({@code REVERSAL}); quando o original fica
 *       disponível depois, os estornos dele ficam no mesmo dia.</li>
 * </ul>
 * A data é o dia (fuso de negócio) em que o recebimento passou a sair — um arquivo de um período já passado nunca ganha
 * linhas novas. Gravada uma vez (só inclusão, {@code on conflict do nothing}).
 * <p>
 * Concorrência (RC-02, decisão 1726): toda decisão de disponibilidade é tomada sob o lock do credor — o mesmo da
 * apuração ({@link RatingService}) —, então a disponibilização do original e o lançamento do estorno dele são
 * serializados e o estorno nunca fica sem disponibilidade. Ordem dos locks do settlement: pagamento → alocação →
 * credor → acordo/despesa; cada caminho pega só um prefixo dessa ordem (AQ-10: as travas que pega estão sempre nessa
 * ordem — a conciliação pega pagamento → credor, a apuração pendente credor → acordo; os locks consultivos são
 * reentrantes na mesma transação). Dívida registrada: o {@code SettlementStatementCalculator} continua lendo
 * a conciliação do payment de forma síncrona.
 */
@Component
class MovementAvailability {

    private static final Logger LOG = LoggerFactory.getLogger(MovementAvailability.class);

    private final MovementRepository movements;
    private final ReceiptRepository receipts;
    private final SettlementLocks locks;
    private final SettlementMetrics metrics;
    private final Clock clock;

    MovementAvailability(MovementRepository movements, ReceiptRepository receipts, SettlementLocks locks,
                         SettlementMetrics metrics, Clock clock) {
        this.movements = movements;
        this.receipts = receipts;
        this.locks = locks;
        this.metrics = metrics;
        this.clock = clock;
    }

    /**
     * Recebimento recém-lançado (sob o lock do pagamento, quando conhecido, e da alocação; aqui toma o do credor). A
     * regra de comissão ainda não foi apurada: conservador — sem conciliação, só o pago ao credor fica disponível.
     *
     * @param reconciledHint o payment já informava o pagamento conciliado na leitura feita antes do lançamento
     */
    void posted(Receipt r, boolean reconciledHint) {
        locks.lockCreditor(r.getCreditorId());
        if (r.getKind() == ReceiptKind.REVERSAL) {
            reversal(r);
            return;
        }
        if (r.getReceivedBy() == ReceivedBy.CREDITOR) {
            available(r, AvailabilityBasis.CREDITOR_RECEIVED);
        } else if (reconciledHint || reconciled(r)) {
            available(r, AvailabilityBasis.RECONCILED);
        }
    }

    /** Recebimento apurado: com a regra conhecida, sem exigência de conciliação ele sai a partir de hoje. */
    void rated(Receipt r, boolean reconciliationRequired) {
        locks.lockCreditor(r.getCreditorId());
        if (r.getKind() != ReceiptKind.PAYMENT || movements.findAvailability(r.getId()).isPresent()) {
            return;
        }
        if (r.getReceivedBy() == ReceivedBy.CREDITOR) {
            available(r, AvailabilityBasis.CREDITOR_RECEIVED);
        } else if (!reconciliationRequired) {
            available(r, AvailabilityBasis.NOT_REQUIRED);
        } else if (r.getPaymentId() == null) {
            // carteira exige conciliação, mas o pagamento não é conhecido no payment: não há conciliação a esperar e o
            // recebimento não sai no arquivo até a correção manual (AQ-09, decisão 1726). Avisado aqui, onde a regra é
            // conhecida (no lançamento ela ainda não foi apurada), uma vez por recebimento
            LOG.atWarn().addKeyValue("receiptId", r.getId()).addKeyValue("creditorId", r.getCreditorId())
                    .log("Recebimento sem pagamento conhecido em carteira que exige conciliação; fora do arquivo de baixas");
            metrics.movementUnavailable("no_payment");
        } else if (reconciled(r)) {
            available(r, AvailabilityBasis.RECONCILED);
        }
    }

    /**
     * Conciliação do pagamento (consumidor de {@code PaymentReconciled}, idempotente): grava a conciliação e libera os
     * recebimentos do pagamento que a aguardavam (e os estornos deles).
     */
    void reconciled(PaymentReconciled e) {
        // mesmo lock do lançamento do recebimento: um recebimento lançado em paralelo vê a conciliação ou é visto aqui
        locks.lockPayment(e.paymentId());
        locks.lockCreditor(e.creditorId());
        movements.insertReconciliationIfAbsent(e.tenantId(), new PaymentReconciliation(e.paymentId(), e.creditorId(),
                e.reconciledAt()));
        receipts.findByPaymentId(e.paymentId()).stream()
                .filter(r -> r.getKind() == ReceiptKind.PAYMENT)
                .sorted(Comparator.comparing(Receipt::getCreatedAt))
                .forEach(r -> available(r, AvailabilityBasis.RECONCILED));
    }

    private void reversal(Receipt r) {
        if (movements.findAvailability(r.getId()).isPresent()) {
            return;
        }
        if (movements.findAvailability(r.getReversesReceiptId()).isPresent()) {
            save(r, AvailabilityBasis.REVERSAL);
        }
    }

    private boolean reconciled(Receipt r) {
        return r.getPaymentId() != null && movements.findReconciliation(r.getPaymentId()).isPresent();
    }

    /** Disponibiliza o recebimento e os estornos dele que aguardavam o original. */
    private void available(Receipt r, AvailabilityBasis basis) {
        if (movements.findAvailability(r.getId()).isPresent()) {
            return;
        }
        save(r, basis);
        receipts.findByReversesReceiptId(r.getId()).forEach(this::reversal);
    }

    private void save(Receipt r, AvailabilityBasis basis) {
        if (movements.insertAvailabilityIfAbsent(r.getTenantId(),
                new ReceiptAvailability(r.getId(), r.getCreditorId(), today(), basis))) {
            metrics.movementAvailable(basis.name());
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
    }

    /** Disponibilidade gravada do recebimento (leitura para a tela e o arquivo). */
    Optional<ReceiptAvailability> of(UUID receiptId) {
        return movements.findAvailability(receiptId);
    }
}
