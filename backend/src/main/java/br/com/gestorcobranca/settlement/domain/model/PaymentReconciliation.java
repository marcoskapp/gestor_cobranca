package br.com.gestorcobranca.settlement.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

/**
 * Conciliação bancária de um pagamento, recebida do payment ({@code PaymentReconciled}) ou lida dele no lançamento do
 * recebimento. Uma por pagamento, só inclusão. Com a carteira exigindo conciliação, o recebimento sai no arquivo de
 * baixas na data dela.
 */
@Entity
@Immutable
@Table(name = "payment_reconciliation", schema = "settlement")
public class PaymentReconciliation extends TenantScopedEntity {

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;
    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;
    @Column(name = "reconciled_at", nullable = false, updatable = false)
    private Instant reconciledAt;

    protected PaymentReconciliation() {
    }

    public PaymentReconciliation(UUID paymentId, UUID creditorId, Instant reconciledAt) {
        Guard.require(paymentId != null && creditorId != null && reconciledAt != null, "payment_reconciliation.invalid",
                "Conciliação sem identificação");
        this.paymentId = paymentId;
        this.creditorId = creditorId;
        this.reconciledAt = reconciledAt;
    }

    public UUID getPaymentId() { return paymentId; }
    public UUID getCreditorId() { return creditorId; }
    public Instant getReconciledAt() { return reconciledAt; }
}
