package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Etapa "aguardando devolução" da contestação de produto (fase B, decisões 1860–1863): depois que o credor aceita a
 * devolução, a assessoria aguarda o produto até o prazo (o informado pelo credor ou o escolhido pela pessoa). A
 * contestação continua aberta e a cobrança, parada. Vencido o prazo, o sistema só sinaliza: quem confirma se houve
 * devolução — e, depois, resolve a contestação — é sempre uma pessoa (revisão humana antes de retomar a cobrança).
 */
@Embeddable
public class ProductReturn {

    /** Prazo máximo para aguardar a devolução, a partir de hoje. */
    public static final int MAX_DAYS = 90;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_status", length = 20)
    private ProductReturnStatus status;

    @Column(name = "return_due_date")
    private LocalDate dueDate;

    @Column(name = "return_overdue")
    private Boolean overdue;

    @Column(name = "return_received_on")
    private LocalDate receivedOn;

    @Column(name = "return_closed_at")
    private Instant closedAt;

    @Column(name = "return_closed_by")
    private UUID closedBy;

    /** Dia em que a espera começou (a prorrogação mantém); nulo nas esperas abertas antes da fase C1. */
    @Column(name = "return_awaited_on")
    private LocalDate awaitedOn;

    /** Declaração do credor que originou o encerramento, confirmada por uma pessoa (fase C1); nulo = registro direto. */
    @Column(name = "return_closed_report_id")
    private UUID closedReportId;

    protected ProductReturn() {
    }

    private ProductReturn(ProductReturnStatus status, LocalDate dueDate, boolean overdue, LocalDate receivedOn,
                          Instant closedAt, UUID closedBy, LocalDate awaitedOn, UUID closedReportId) {
        this.status = status;
        this.dueDate = dueDate;
        this.overdue = overdue;
        this.receivedOn = receivedOn;
        this.closedAt = closedAt;
        this.closedBy = closedBy;
        this.awaitedOn = awaitedOn;
        this.closedReportId = closedReportId;
    }

    /**
     * Início (ou prorrogação) da espera: prazo depois de hoje e até {@value #MAX_DAYS} dias.
     *
     * @param awaitedOn dia em que a espera começou (na prorrogação, o da espera em curso)
     */
    static ProductReturn awaiting(LocalDate dueDate, LocalDate today, LocalDate awaitedOn) {
        Guard.require(dueDate != null && dueDate.isAfter(today) && !dueDate.isAfter(today.plusDays(MAX_DAYS)),
                "dispute.return_due_invalid",
                "Prazo da devolução entre amanhã e %d dias a partir de hoje".formatted(MAX_DAYS));
        return new ProductReturn(ProductReturnStatus.AWAITING, dueDate, false, null, null, null, awaitedOn, null);
    }

    /**
     * @param receivedOn dia em que o credor recebeu o produto (só quando recebido): não futuro
     * @param reportId   declaração do credor confirmada que originou o encerramento (nulo = registro direto)
     */
    ProductReturn close(boolean received, LocalDate receivedOn, UUID by, Instant now, LocalDate today, UUID reportId) {
        Guard.requireState(isAwaiting(), "dispute.return_not_awaiting", "A contestação não está aguardando devolução");
        if (received) {
            Guard.require(receivedOn != null && !receivedOn.isAfter(today), "dispute.return_received_on_invalid",
                    "Informe quando o credor recebeu o produto (até hoje)");
        } else {
            Guard.require(receivedOn == null, "dispute.return_received_on_invalid",
                    "Data de recebimento só quando o produto foi devolvido");
        }
        return new ProductReturn(received ? ProductReturnStatus.RECEIVED : ProductReturnStatus.NOT_RETURNED, dueDate,
                isOverdue(), receivedOn, now, by, awaitedOn, reportId);
    }

    /** Desistência da contestação enquanto aguarda (decisão 1866): encerra a espera sem confirmar a devolução. */
    ProductReturn cancel(UUID by, Instant now) {
        Guard.requireState(isAwaiting(), "dispute.return_not_awaiting", "A contestação não está aguardando devolução");
        return new ProductReturn(ProductReturnStatus.CANCELLED, dueDate, isOverdue(), null, now, by, awaitedOn, null);
    }

    /** @return {@code true} se passou a estar vencida agora */
    boolean flagOverdue(LocalDate today) {
        if (!isAwaiting() || isOverdue() || !today.isAfter(dueDate)) {
            return false;
        }
        this.overdue = true;
        return true;
    }

    public boolean isAwaiting() {
        return status == ProductReturnStatus.AWAITING;
    }

    public ProductReturnStatus getStatus() {
        return status;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public boolean isOverdue() {
        return Boolean.TRUE.equals(overdue);
    }

    public LocalDate getReceivedOn() {
        return receivedOn;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public UUID getClosedBy() {
        return closedBy;
    }

    public LocalDate getAwaitedOn() {
        return awaitedOn;
    }

    public UUID getClosedReportId() {
        return closedReportId;
    }
}
