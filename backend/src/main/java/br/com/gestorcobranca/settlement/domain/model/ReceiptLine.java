package br.com.gestorcobranca.settlement.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Money;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Movimento × título de um recebimento (transparência da prestação de contas e arquivo de baixas, ADR 0013): a parte do
 * recebimento aplicada a um título, com os componentes quando conhecidos. Gravada no mesmo lançamento do recebimento e
 * imutável (gatilho no banco); o id é o {@code id_movimento} do arquivo de baixas. Estornos ({@link LineKind#REVERSAL},
 * {@link LineKind#DISCOUNT_REVERSAL}) são negativos e apontam a linha estornada. Sem dado pessoal: a referência do
 * título no credor é lida do debt na hora de mostrar.
 */
@Entity
@Immutable
@Table(name = "receipt_line", schema = "settlement")
public class ReceiptLine extends TenantScopedEntity {

    @Column(name = "receipt_id", nullable = false, updatable = false)
    private UUID receiptId;
    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = 20)
    private LineKind kind;
    @Column(name = "reverses_line_id", updatable = false)
    private UUID reversesLineId;
    @Column(name = "title_id", nullable = false, updatable = false)
    private UUID titleId;
    @Column(name = "agreement_id", updatable = false)
    private UUID agreementId;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "installment_numbers", updatable = false)
    private Integer[] installmentNumbers;
    @Column(name = "principal", updatable = false, precision = 19, scale = 2)
    private Money principal;
    @Column(name = "interest", updatable = false, precision = 19, scale = 2)
    private Money interest;
    @Column(name = "fine", updatable = false, precision = 19, scale = 2)
    private Money fine;
    @Column(name = "fees", updatable = false, precision = 19, scale = 2)
    private Money fees;
    @Column(name = "honorarium", updatable = false, precision = 19, scale = 2)
    private Money honorarium;
    @Column(name = "total", nullable = false, updatable = false, precision = 19, scale = 2)
    private Money total;
    @Column(name = "components_known", nullable = false, updatable = false)
    private boolean componentsKnown;
    @Column(name = "title_status_after", updatable = false, length = 20)
    private String titleStatusAfter;
    @Column(name = "agreement_status_after", updatable = false, length = 20)
    private String agreementStatusAfter;
    @Column(name = "occurred_on", nullable = false, updatable = false)
    private LocalDate occurredOn;

    protected ReceiptLine() {
    }

    /**
     * Valores por componente (positivos ou zero). A soma é o total da linha.
     */
    public record Components(Money principal, Money interest, Money fine, Money fees, Money honorarium) {

        public Components {
            principal = zero(principal);
            interest = zero(interest);
            fine = zero(fine);
            fees = zero(fees);
            honorarium = zero(honorarium);
        }

        public Money total() {
            return principal.plus(interest).plus(fine).plus(fees).plus(honorarium);
        }

        public Components negate() {
            return new Components(principal.negate(), interest.negate(), fine.negate(), fees.negate(),
                    honorarium.negate());
        }

        public Components plus(Components other) {
            return new Components(principal.plus(other.principal), interest.plus(other.interest),
                    fine.plus(other.fine), fees.plus(other.fees), honorarium.plus(other.honorarium));
        }

        public List<Money> asList() {
            return List.of(principal, interest, fine, fees, honorarium);
        }

        public static Components of(List<Money> values) {
            return new Components(values.get(0), values.get(1), values.get(2), values.get(3), values.get(4));
        }

        public static final Components ZERO = new Components(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO);

        private static Money zero(Money value) {
            return value == null ? Money.ZERO : value;
        }
    }

    /**
     * Dados de uma linha. {@code components} nulo = componentes não disponíveis (só o total).
     */
    public record Data(UUID receiptId, UUID creditorId, LineKind kind, UUID reversesLineId, UUID titleId,
                       UUID agreementId, List<Integer> installmentNumbers, Components components, Money total,
                       String titleStatusAfter, String agreementStatusAfter, LocalDate occurredOn) {
    }

    public static ReceiptLine of(Data d) {
        Guard.require(d.receiptId() != null && d.creditorId() != null && d.kind() != null && d.titleId() != null
                && d.occurredOn() != null, "receipt_line.invalid", "Linha do recebimento sem identificação");
        Money total = d.components() != null ? d.components().total() : d.total();
        Guard.require(total != null && !total.isZero(), "receipt_line.amount_invalid", "Linha sem valor");
        Guard.require(d.kind().isReversal() == total.isNegative(), "receipt_line.sign_invalid",
                "Sinal da linha incompatível com o tipo");
        Guard.require(d.kind().isReversal() == (d.reversesLineId() != null), "receipt_line.reversal_invalid",
                "Estorno exige a linha estornada");
        Guard.require(d.components() == null || d.total() == null || d.total().equals(total),
                "receipt_line.components_mismatch", "Componentes não somam o total da linha");
        ReceiptLine l = new ReceiptLine();
        l.receiptId = d.receiptId();
        l.creditorId = d.creditorId();
        l.kind = d.kind();
        l.reversesLineId = d.reversesLineId();
        l.titleId = d.titleId();
        l.agreementId = d.agreementId();
        l.installmentNumbers = d.installmentNumbers() == null || d.installmentNumbers().isEmpty() ? null
                : d.installmentNumbers().stream().sorted().distinct().toArray(Integer[]::new);
        l.componentsKnown = d.components() != null;
        if (l.componentsKnown) {
            l.principal = d.components().principal();
            l.interest = d.components().interest();
            l.fine = d.components().fine();
            l.fees = d.components().fees();
            l.honorarium = d.components().honorarium();
        }
        l.total = total;
        l.titleStatusAfter = d.titleStatusAfter();
        l.agreementStatusAfter = d.agreementStatusAfter();
        l.occurredOn = d.occurredOn();
        return l;
    }

    /** Componentes (nulo quando não disponíveis). */
    public Components components() {
        return componentsKnown ? new Components(principal, interest, fine, fees, honorarium) : null;
    }

    public List<Integer> installmentNumberList() {
        return installmentNumbers == null ? List.of() : List.of(installmentNumbers);
    }

    public UUID getReceiptId() { return receiptId; }
    public UUID getCreditorId() { return creditorId; }
    public LineKind getKind() { return kind; }
    public UUID getReversesLineId() { return reversesLineId; }
    public UUID getTitleId() { return titleId; }
    public UUID getAgreementId() { return agreementId; }
    public Money getTotal() { return total; }
    public boolean isComponentsKnown() { return componentsKnown; }
    public String getTitleStatusAfter() { return titleStatusAfter; }
    public String getAgreementStatusAfter() { return agreementStatusAfter; }
    public LocalDate getOccurredOn() { return occurredOn; }
}
