package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.crypto.EncryptedStringConverter;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Money;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.Objects;

/**
 * Resposta do credor a uma contestação (append-only), registrada pela assessoria (com os documentos como evidências)
 * ou enviada pelo credor pela API pública. A análise e a resolução continuam sendo da assessoria.
 */
@Entity
@Immutable
@Table(name = "dispute_creditor_response", schema = "collection")
public class DisputeCreditorResponse extends TenantScopedEntity {

    @Column(name = "dispute_id", nullable = false, updatable = false)
    private UUID disputeId;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20, updatable = false)
    private CreditorResponseSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "position", nullable = false, length = 30, updatable = false)
    private CreditorPosition position;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "note_encrypted", nullable = false, length = 24000, updatable = false)
    private String note;

    /** Desfecho comercial (só na contestação de produto ou serviço; nulo = não informado). */
    @Enumerated(EnumType.STRING)
    @Column(name = "commercial_outcome", length = 30, updatable = false)
    private CommercialOutcome commercialOutcome;

    /** Valor do abatimento (só com o desfecho DISCOUNT). */
    @Column(name = "outcome_amount", precision = 19, scale = 2, updatable = false)
    private Money outcomeAmount;

    /** Prazo para o devedor devolver o produto (opcional, só com o desfecho RETURN_ACCEPTED). */
    @Column(name = "return_due_date", updatable = false)
    private LocalDate returnDueDate;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "recorded_by", nullable = false, updatable = false)
    private UUID recordedBy;

    protected DisputeCreditorResponse() {
    }

    public DisputeCreditorResponse(Dispute dispute, UUID requestId, CreditorResponseSource source,
                                   CreditorPosition position, String note, Instant receivedAt, UUID recordedBy) {
        Guard.requireState(dispute.getStatus().isOpen(), "dispute.not_open", "Contestação já encerrada");
        Guard.require(source != null && position != null, "dispute_response.position_required",
                "Informe a posição do credor");
        Guard.require(note != null && !note.isBlank() && note.trim().length() <= Dispute.DESCRIPTION_MAX,
                "dispute_response.note_required", "Resumo da resposta obrigatório (até %d caracteres)"
                        .formatted(Dispute.DESCRIPTION_MAX));
        Guard.require(receivedAt != null, "dispute_response.received_required", "Data de recebimento obrigatória");
        this.disputeId = dispute.getId();
        this.requestId = requestId;
        this.source = source;
        this.position = position;
        this.note = note.trim();
        this.receivedAt = receivedAt;
        this.recordedBy = recordedBy;
    }

    /** Prazo de devolução até 1 ano à frente. */
    public static final int RETURN_DUE_MAX_DAYS = 365;

    /**
     * Desfecho comercial do credor (decisão 1853), na criação, antes de gravar (a resposta é imutável): só na contestação de produto ou
     * serviço, coerente com a posição; abatimento com valor positivo (2 casas) até o valor contestado (quando
     * conhecido); prazo de devolução futuro, até {@value #RETURN_DUE_MAX_DAYS} dias.
     */
    public void withCommercialOutcome(Dispute dispute, CommercialOutcome outcome, BigDecimal amount,
                                      LocalDate returnDue, LocalDate today) {
        Guard.requireState(this.commercialOutcome == null && Objects.equals(dispute.getId(), disputeId),
                "dispute_response.outcome_invalid", "Desfecho já registrado");
        if (outcome == null) {
            Guard.require(amount == null && returnDue == null, "dispute_response.outcome_required",
                    "Informe o desfecho comercial do credor");
            return;
        }
        Guard.require(dispute.getType() == DisputeType.PRODUCT_OR_SERVICE, "dispute_response.outcome_wrong_type",
                "Desfecho comercial só na contestação de produto ou serviço");
        Guard.require(outcome.fits(position), "dispute_response.outcome_position_mismatch",
                "O desfecho comercial não combina com a posição do credor");
        if (outcome == CommercialOutcome.DISCOUNT) {
            Guard.require(amount != null && amount.signum() > 0 && amount.stripTrailingZeros().scale() <= Money.SCALE,
                    "dispute_response.outcome_amount_required", "Informe o valor do abatimento (maior que zero)");
            Guard.require(!dispute.getDisputedAmount().isPositive()
                            || !Money.of(amount).isGreaterThan(dispute.getDisputedAmount()),
                    "dispute_response.outcome_amount_too_high", "O abatimento passa do valor contestado");
            this.outcomeAmount = Money.of(amount);
        } else {
            Guard.require(amount == null, "dispute_response.outcome_amount_not_allowed",
                    "Valor só no abatimento");
        }
        if (returnDue != null) {
            Guard.require(outcome == CommercialOutcome.RETURN_ACCEPTED, "dispute_response.return_due_not_allowed",
                    "Prazo de devolução só quando o credor aceita a devolução");
            Guard.require(returnDue.isAfter(today) && !returnDue.isAfter(today.plusDays(RETURN_DUE_MAX_DAYS)),
                    "dispute_response.return_due_invalid",
                    "Prazo de devolução: depois de hoje e até %d dias".formatted(RETURN_DUE_MAX_DAYS));
            this.returnDueDate = returnDue;
        }
        this.commercialOutcome = outcome;
    }

    public UUID getDisputeId() {
        return disputeId;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public CreditorResponseSource getSource() {
        return source;
    }

    public CreditorPosition getPosition() {
        return position;
    }

    public String getNote() {
        return note;
    }

    public CommercialOutcome getCommercialOutcome() {
        return commercialOutcome;
    }

    public Money getOutcomeAmount() {
        return outcomeAmount;
    }

    public LocalDate getReturnDueDate() {
        return returnDueDate;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public UUID getRecordedBy() {
        return recordedBy;
    }
}
