package br.com.gestorcobranca.settlement.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Data em que o recebimento (e as linhas dele) passa a sair no arquivo de baixas do credor — o "período" do arquivo é
 * esta data. Uma por recebimento, só inclusão (gatilho no banco).
 */
@Entity
@Immutable
@Table(name = "receipt_availability", schema = "settlement")
public class ReceiptAvailability extends TenantScopedEntity {

    @Column(name = "receipt_id", nullable = false, updatable = false)
    private UUID receiptId;
    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;
    @Column(name = "available_on", nullable = false, updatable = false)
    private LocalDate availableOn;
    @Enumerated(EnumType.STRING)
    @Column(name = "basis", nullable = false, updatable = false, length = 20)
    private AvailabilityBasis basis;

    protected ReceiptAvailability() {
    }

    public ReceiptAvailability(UUID receiptId, UUID creditorId, LocalDate availableOn, AvailabilityBasis basis) {
        Guard.require(receiptId != null && creditorId != null && availableOn != null && basis != null,
                "receipt_availability.invalid", "Disponibilidade sem identificação");
        this.receiptId = receiptId;
        this.creditorId = creditorId;
        this.availableOn = availableOn;
        this.basis = basis;
    }

    public UUID getReceiptId() { return receiptId; }
    public UUID getCreditorId() { return creditorId; }
    public LocalDate getAvailableOn() { return availableOn; }
    public AvailabilityBasis getBasis() { return basis; }
}
