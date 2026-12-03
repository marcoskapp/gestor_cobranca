package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.debt.domain.model.DebtTitle;
import br.com.gestorcobranca.debt.domain.model.LedgerComponent;
import br.com.gestorcobranca.debt.domain.model.LedgerEntryType;
import br.com.gestorcobranca.debt.domain.model.PaymentReceiver;
import br.com.gestorcobranca.debt.domain.model.TitleLedgerEntry;
import br.com.gestorcobranca.debt.domain.model.TitleStatus;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Money;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Regras de lançamento no razão do título. Cada operação recebe o título e <strong>todos</strong>
 * os lançamentos já existentes (o chamador garante exclusividade com lock pessimista do título),
 * gera os novos lançamentos e atualiza o cache de saldo/status do título.
 * <p>
 * Idempotência: uma operação é identificada por (tipo, referência). Repetir a mesma operação
 * com os mesmos valores não gera lançamentos ({@link Posting#applied()} falso); repetir com
 * valores diferentes é conflito.
 * <p>
 * Pagamentos, descontos e baixas não podem superar o saldo do componente: excesso de pagamento
 * é tratado no módulo payment (devolução/crédito), nunca como saldo negativo do título.
 */
public final class TitleLedger {

    private TitleLedger() {
    }

    /**
     * Resultado de uma operação no razão.
     *
     * @param entries        lançamentos novos a persistir (vazio se a operação já havia sido aplicada)
     * @param previousStatus status antes da operação
     * @param previousBalance saldo em aberto antes da operação
     * @param previousCreditorPaid parte do total pago recebida pelo credor antes da operação (nulo = não informado)
     * @param previousSettledByImportBatchId lote da carga que tinha zerado o saldo antes da operação (a reabertura o
     *                                       limpa; a auditoria registra a mudança)
     * @param previousSuspensionImportBatchId lote da carga que tinha suspendido o título antes da operação (a saída de
     *                                        SUSPENDED o limpa; a auditoria registra a mudança)
     */
    public record Posting(List<TitleLedgerEntry> entries, TitleStatus previousStatus, Money previousBalance,
                          Money previousCreditorPaid, UUID previousSettledByImportBatchId,
                          UUID previousSuspensionImportBatchId) {

        public Posting {
            entries = List.copyOf(entries);
        }

        public Posting(List<TitleLedgerEntry> entries, TitleStatus previousStatus, Money previousBalance,
                       Money previousCreditorPaid, UUID previousSettledByImportBatchId) {
            this(entries, previousStatus, previousBalance, previousCreditorPaid, previousSettledByImportBatchId, null);
        }

        public Posting(List<TitleLedgerEntry> entries, TitleStatus previousStatus, Money previousBalance,
                       Money previousCreditorPaid) {
            this(entries, previousStatus, previousBalance, previousCreditorPaid, null);
        }

        public Posting(List<TitleLedgerEntry> entries, TitleStatus previousStatus, Money previousBalance) {
            this(entries, previousStatus, previousBalance, null);
        }

        public boolean applied() {
            return !entries.isEmpty();
        }

        public Money total() {
            return entries.stream().map(TitleLedgerEntry::getAmount).reduce(Money.ZERO, Money::plus);
        }
    }

    /** Lançamento de abertura do principal na criação do título. */
    public static Posting open(DebtTitle title, Instant at, String referenceType, UUID referenceId) {
        return post(title, List.of(), LedgerEntryType.OPENING, Map.of(LedgerComponent.PRINCIPAL, title.getPrincipalAmount()),
                at, referenceType, referenceId, null);
    }

    /** Correção do principal informada pelo credor numa nova carga. */
    public static Posting adjustPrincipal(DebtTitle title, Collection<TitleLedgerEntry> existing, Money newPrincipal,
                                          Instant at, String referenceType, UUID referenceId, String reason) {
        Money delta = newPrincipal.minus(title.getPrincipalAmount());
        if (delta.isZero()) {
            return new Posting(List.of(), title.getStatus(), title.getOpenBalance());
        }
        TitleBalance balance = TitleBalance.of(existing);
        Guard.require(!balance.balanceOf(LedgerComponent.PRINCIPAL).plus(delta).isNegative(), "title.principal_below_settled",
                "Novo principal é menor que o já pago ou descontado");
        title.changePrincipal(newPrincipal);
        return post(title, existing, LedgerEntryType.ADJUSTMENT, Map.of(LedgerComponent.PRINCIPAL, delta),
                at, referenceType, referenceId, reason);
    }

    /**
     * Correção manual do valor pela assessoria (pedido aplicado): um {@code ADJUSTMENT} por componente afetado,
     * referenciado ao pedido. Nenhum componente fica negativo e o principal acompanha o ajuste do componente principal.
     *
     * @param deltas variação (com sinal) por componente
     */
    public static Posting adjustManually(DebtTitle title, Collection<TitleLedgerEntry> existing,
                                         Map<LedgerComponent, Money> deltas, Instant at, String referenceType,
                                         UUID referenceId, String reason) {
        Guard.require(deltas != null && !deltas.isEmpty(), "ledger.parts_required", "Informe ao menos um componente com valor");
        TitleBalance balance = TitleBalance.of(existing);
        Map<LedgerComponent, Money> nonZero = new EnumMap<>(LedgerComponent.class);
        deltas.forEach((component, delta) -> {
            if (!delta.isZero()) {
                Guard.require(!balance.balanceOf(component).plus(delta).isNegative(), "title.component_below_zero",
                        "O saldo de %s não pode ficar negativo".formatted(component));
                nonZero.put(component, delta);
            }
        });
        Money principalDelta = nonZero.getOrDefault(LedgerComponent.PRINCIPAL, Money.ZERO);
        if (!principalDelta.isZero()) {
            title.changePrincipalManually(title.getPrincipalAmount().plus(principalDelta));
        }
        return post(title, existing, LedgerEntryType.ADJUSTMENT, nonZero, at, referenceType, referenceId, reason);
    }

    /**
     * Pagamento alocado por componente.
     *
     * @param parts      valores pagos (positivos) por componente
     * @param receivedBy quem recebeu o dinheiro (obrigatório)
     */
    public static Posting applyPayment(DebtTitle title, Collection<TitleLedgerEntry> existing, UUID paymentId,
                                       Map<LedgerComponent, Money> parts, Instant at, PaymentReceiver receivedBy) {
        Guard.require(receivedBy != null, "ledger.receiver_required", "Informe quem recebeu o pagamento");
        return creditEntries(title, existing, LedgerEntryType.PAYMENT, TitleLedgerEntry.REF_PAYMENT, paymentId, parts,
                at, null, receivedBy);
    }

    /**
     * Estorno: espelha, com sinal invertido, cada lançamento do pagamento original, que permanece
     * no razão (RB06).
     */
    public static Posting reversePayment(DebtTitle title, Collection<TitleLedgerEntry> existing, UUID paymentId,
                                         Instant at, String reason) {
        Guard.require(reason != null && !reason.isBlank(), "ledger.reversal_reason_required", "Informe o motivo do estorno");
        Map<LedgerComponent, Money> paid = amountsOf(existing, LedgerEntryType.PAYMENT, TitleLedgerEntry.REF_PAYMENT, paymentId);
        if (paid.isEmpty()) {
            throw new BusinessRuleException("ledger.payment_not_found", "Pagamento não lançado neste título");
        }
        Map<LedgerComponent, Money> mirrored = new EnumMap<>(LedgerComponent.class);
        paid.forEach((component, amount) -> mirrored.put(component, amount.negate()));
        // o estorno repete quem recebeu o pagamento estornado (o selo "Pago ao credor" some com ele)
        PaymentReceiver receivedBy = existing.stream()
                .filter(e -> e.refersTo(LedgerEntryType.PAYMENT, TitleLedgerEntry.REF_PAYMENT, paymentId))
                .map(TitleLedgerEntry::getReceivedBy).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return post(title, existing, LedgerEntryType.REVERSAL, mirrored, at, TitleLedgerEntry.REF_PAYMENT, paymentId, reason,
                receivedBy);
    }

    /**
     * Juros, multa, encargos ou honorários reconhecidos (ex.: na formalização de um acordo).
     * O principal só muda por abertura ou ajuste do credor.
     */
    public static Posting applyCharges(DebtTitle title, Collection<TitleLedgerEntry> existing, String referenceType,
                                       UUID referenceId, Map<LedgerComponent, Money> parts, Instant at, String reason) {
        Guard.require(!parts.containsKey(LedgerComponent.PRINCIPAL), "ledger.charge_principal_not_allowed",
                "Encargos não podem ser lançados no principal");
        requirePositiveParts(parts);
        return post(title, existing, LedgerEntryType.CHARGE, parts, at, referenceType, referenceId, reason);
    }

    /**
     * Desconto ou baixa concedidos numa negociação.
     *
     * @param type  {@link LedgerEntryType#DISCOUNT} ou {@link LedgerEntryType#WRITE_OFF}
     * @param parts valores concedidos (positivos) por componente
     */
    public static Posting applyDiscount(DebtTitle title, Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                        UUID agreementId, Map<LedgerComponent, Money> parts, Instant at, String reason) {
        return applyDiscount(title, existing, type, agreementId, null, parts, at, reason);
    }

    /**
     * Desconto ou baixa concedidos pelo pagamento {@code paymentId} do acordo: referenciado ao pagamento
     * ({@link TitleLedgerEntry#REF_AGREEMENT_PAYMENT}), para que o estorno desse pagamento estorne o desconto junto
     * ({@link #reverseDiscount}) e um novo pagamento que volte a quitar o acordo conceda o desconto de novo. Sem
     * pagamento, a referência é o acordo (forma anterior).
     */
    public static Posting applyDiscount(DebtTitle title, Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                        UUID agreementId, UUID paymentId, Map<LedgerComponent, Money> parts, Instant at,
                                        String reason) {
        Guard.require(type == LedgerEntryType.DISCOUNT || type == LedgerEntryType.WRITE_OFF, "ledger.discount_type_invalid",
                "Tipo de concessão inválido");
        Guard.require(reason != null && !reason.isBlank(), "ledger.discount_reason_required", "Informe o motivo da concessão");
        if (paymentId != null) {
            return creditEntries(title, existing, type, TitleLedgerEntry.REF_AGREEMENT_PAYMENT, paymentId, parts, at,
                    reason, null);
        }
        return creditEntries(title, existing, type, TitleLedgerEntry.REF_AGREEMENT, agreementId, parts, at, reason, null);
    }

    /**
     * Estorno do desconto concedido pelo pagamento do acordo {@code paymentId} (decisão do responsável de 02/12/2026):
     * espelha, com sinal invertido, os {@code DISCOUNT} referenciados a esse pagamento, que permanecem no razão. Sem
     * desconto desse pagamento no título, nada é lançado (não é erro: o estorno do pagamento é que manda). Idempotente
     * como as demais operações (tipo, referência).
     */
    public static Posting reverseDiscount(DebtTitle title, Collection<TitleLedgerEntry> existing, UUID paymentId,
                                          Instant at, String reason) {
        Guard.require(paymentId != null, "ledger.payment_required", "Pagamento obrigatório");
        Guard.require(reason != null && !reason.isBlank(), "ledger.reversal_reason_required", "Informe o motivo do estorno");
        Map<LedgerComponent, Money> granted = amountsOf(existing, LedgerEntryType.DISCOUNT,
                TitleLedgerEntry.REF_AGREEMENT_PAYMENT, paymentId);
        if (granted.isEmpty()) {
            return new Posting(List.of(), title.getStatus(), title.getOpenBalance(), title.getCreditorPaidTotal());
        }
        Map<LedgerComponent, Money> mirrored = new EnumMap<>(LedgerComponent.class);
        granted.forEach((component, amount) -> mirrored.put(component, amount.negate()));
        return post(title, existing, LedgerEntryType.DISCOUNT_REVERSAL, mirrored, at,
                TitleLedgerEntry.REF_AGREEMENT_PAYMENT, paymentId, reason);
    }

    private static Posting creditEntries(DebtTitle title, Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                         String referenceType, UUID referenceId, Map<LedgerComponent, Money> parts,
                                         Instant at, String reason, PaymentReceiver receivedBy) {
        requirePositiveParts(parts);
        Map<LedgerComponent, Money> negated = new EnumMap<>(LedgerComponent.class);
        parts.forEach((component, amount) -> negated.put(component, amount.negate()));
        if (!alreadyApplied(existing, type, referenceType, referenceId, negated)) {
            TitleBalance balance = TitleBalance.of(existing);
            parts.forEach((component, amount) -> {
                if (amount.isGreaterThan(balance.balanceOf(component))) {
                    throw new BusinessRuleException("ledger.amount_exceeds_balance",
                            "Valor de %s excede o saldo do componente %s".formatted(type, component),
                            Map.of("component", component.name(), "balance", balance.balanceOf(component).amount().toPlainString(),
                                    "amount", amount.amount().toPlainString()));
                }
            });
        }
        return post(title, existing, type, negated, at, referenceType, referenceId, reason, receivedBy);
    }

    /**
     * Núcleo comum: idempotência, criação dos lançamentos e atualização do título.
     *
     * @param signedParts valores já com o sinal da convenção do razão
     */
    private static Posting post(DebtTitle title, Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                Map<LedgerComponent, Money> signedParts, Instant at, String referenceType,
                                UUID referenceId, String reason) {
        return post(title, existing, type, signedParts, at, referenceType, referenceId, reason, null);
    }

    private static Posting post(DebtTitle title, Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                Map<LedgerComponent, Money> signedParts, Instant at, String referenceType,
                                UUID referenceId, String reason, PaymentReceiver receivedBy) {
        Guard.require(at != null, "ledger.occurred_at_required", "Data do lançamento obrigatória");
        Guard.require(referenceId != null, "ledger.reference_required", "Referência do lançamento obrigatória");
        Guard.require(!signedParts.isEmpty(), "ledger.parts_required", "Informe ao menos um componente com valor");
        TitleStatus previousStatus = title.getStatus();
        Money previousBalance = title.getOpenBalance();
        Money previousCreditorPaid = title.getCreditorPaidTotal();
        UUID previousSettledByImport = title.getSettledByImportBatchId();
        UUID previousSuspensionBatch = title.getSuspensionImportBatchId();
        if (alreadyApplied(existing, type, referenceType, referenceId, signedParts)) {
            if (type == LedgerEntryType.PAYMENT) {
                requireSameReceiver(existing, referenceType, referenceId, receivedBy);
            }
            return new Posting(List.of(), previousStatus, previousBalance, previousCreditorPaid);
        }
        title.requireAcceptsPosting(type);

        List<TitleLedgerEntry> created = new ArrayList<>();
        new EnumMap<>(signedParts).forEach((component, amount) -> created.add(
                new TitleLedgerEntry(title.getId(), type, component, amount, at, referenceType, referenceId, reason,
                        receivedBy)));
        List<TitleLedgerEntry> all = new ArrayList<>(existing);
        all.addAll(created);
        TitleBalance balance = TitleBalance.of(all);
        title.recordPosting(type, balance.openBalance(), balance.paidTotal(), balance.creditorPaidTotal(),
                balance.lastPaymentAt());
        return new Posting(created, previousStatus, previousBalance, previousCreditorPaid, previousSettledByImport,
                previousSuspensionBatch);
    }

    /** A repetição do pagamento indica o mesmo receptor (lançamento sem receptor vale assessoria). */
    private static void requireSameReceiver(Collection<TitleLedgerEntry> existing, String referenceType, UUID referenceId,
                                            PaymentReceiver receivedBy) {
        PaymentReceiver requested = receivedBy == null ? PaymentReceiver.AGENCY : receivedBy;
        boolean differs = existing.stream()
                .filter(e -> e.refersTo(LedgerEntryType.PAYMENT, referenceType, referenceId))
                .anyMatch(e -> (e.getReceivedBy() == null ? PaymentReceiver.AGENCY : e.getReceivedBy()) != requested);
        if (differs) {
            throw new ConflictException("ledger.reference_conflict",
                    "Pagamento já lançado para esta referência com outro receptor",
                    Map.of("referenceType", referenceType, "referenceId", referenceId.toString()));
        }
    }

    /**
     * @return true se a operação já consta do razão com os mesmos valores
     * @throws ConflictException se já consta com valores diferentes
     */
    private static boolean alreadyApplied(Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                          String referenceType, UUID referenceId, Map<LedgerComponent, Money> signedParts) {
        Map<LedgerComponent, Money> recorded = amountsOf(existing, type, referenceType, referenceId);
        if (recorded.isEmpty()) {
            return false;
        }
        if (!recorded.equals(new EnumMap<>(signedParts))) {
            throw new ConflictException("ledger.reference_conflict",
                    "Operação %s já lançada para esta referência com valores diferentes".formatted(type),
                    Map.of("referenceType", referenceType, "referenceId", referenceId.toString()));
        }
        return true;
    }

    private static Map<LedgerComponent, Money> amountsOf(Collection<TitleLedgerEntry> existing, LedgerEntryType type,
                                                         String referenceType, UUID referenceId) {
        Map<LedgerComponent, Money> amounts = new EnumMap<>(LedgerComponent.class);
        existing.stream().filter(e -> e.refersTo(type, referenceType, referenceId))
                .forEach(e -> amounts.merge(e.getComponent(), e.getAmount(), Money::plus));
        return amounts;
    }

    private static void requirePositiveParts(Map<LedgerComponent, Money> parts) {
        Guard.require(parts != null && !parts.isEmpty(), "ledger.parts_required", "Informe ao menos um componente com valor");
        parts.forEach((component, amount) -> Guard.require(amount != null && amount.isPositive(),
                "ledger.part_amount_invalid", "Valor do componente %s deve ser positivo".formatted(component)));
    }
}
