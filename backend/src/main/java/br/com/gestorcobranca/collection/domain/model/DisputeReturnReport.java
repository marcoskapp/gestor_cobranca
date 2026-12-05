package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.crypto.EncryptedStringConverter;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Declaração da pessoa do credor, no portal, de que recebeu (ou não) o produto devolvido (fase C1, decisões 1876–1882).
 * <b>Não tem efeito</b> na contestação (decisão 1861: encerrar a espera é sempre uma pessoa da assessoria): fica aberta
 * até uma pessoa confirmar (a espera é encerrada com o que foi declarado) ou recusar com um motivo que o credor vê.
 * Guarda o prazo da espera em que foi feita: prorrogada ou encerrada a espera, a declaração não serve mais.
 * A observação do credor e o motivo da recusa são texto livre, cifrados, e nunca vão para log, evento ou métrica.
 */
@Entity
@Table(name = "dispute_return_report", schema = "collection")
public class DisputeReturnReport extends TenantScopedEntity {

    public static final int NOTE_MAX = 1000;
    public static final int DECLINE_REASON_MAX = 500;
    /** Caracteres de controle, exceto quebra de linha e tabulação (texto de um campo de várias linhas). */
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\r\\t]]");

    @Column(name = "dispute_id", nullable = false, updatable = false)
    private UUID disputeId;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20, updatable = false)
    private ReturnReportOutcome outcome;

    @Column(name = "reported_on", updatable = false)
    private LocalDate reportedOn;

    @Column(name = "reported_at", nullable = false, updatable = false)
    private Instant reportedAt;

    @Column(name = "reported_by", nullable = false, updatable = false)
    private UUID reportedBy;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "note_encrypted", length = 8000, updatable = false)
    private String note;

    @Column(name = "return_due_date", nullable = false, updatable = false)
    private LocalDate returnDueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReturnReportStatus status;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "decline_reason_encrypted", length = 4000)
    private String declineReason;

    protected DisputeReturnReport() {
    }

    /**
     * Declaração do credor na espera atual da contestação.
     *
     * @param reportedOn dia do recebimento (só em "recebi"): nem futuro nem antes do início da espera
     * @param waitStart  início da espera (limite inferior da data do recebimento)
     * @param today      hoje no fuso do negócio (relógio do servidor)
     */
    public static DisputeReturnReport report(Dispute dispute, ReturnReportOutcome outcome, LocalDate reportedOn,
                                             String note, UUID by, Instant now, LocalDate waitStart, LocalDate today) {
        Guard.requireState(dispute.getStatus().isOpen(), "dispute.not_open", "A contestação já foi encerrada");
        Guard.requireState(dispute.isAwaitingReturn(), "dispute.return_not_awaiting",
                "A contestação não está aguardando a devolução do produto");
        Guard.require(outcome != null, "dispute.return_report_outcome_required",
                "Informe se recebeu o produto");
        ProductReturn current = dispute.getProductReturn();
        if (outcome == ReturnReportOutcome.RECEIVED) {
            Guard.require(reportedOn != null, "dispute.return_report_date_required",
                    "Informe quando recebeu o produto");
            Guard.require(!reportedOn.isAfter(today), "dispute.return_report_date_future",
                    "A data do recebimento não pode ser futura");
            Guard.require(waitStart == null || !reportedOn.isBefore(waitStart), "dispute.return_report_date_before_wait",
                    "A data do recebimento não pode ser anterior ao início da espera da devolução");
        } else {
            Guard.require(reportedOn == null, "dispute.return_report_date_invalid",
                    "Data do recebimento só quando recebeu o produto");
            Guard.require(today.isAfter(current.getDueDate()), "dispute.return_report_not_due",
                    "\"Não recebi\" só depois do prazo da devolução");
        }
        String text = note == null || note.isBlank() ? null : note.strip();
        Guard.require(text == null || text.length() <= NOTE_MAX, "dispute.return_report_note_too_long",
                "Observação de até %d caracteres".formatted(NOTE_MAX));
        Guard.require(text == null || !CONTROL.matcher(text).find(), "dispute.return_report_note_invalid",
                "A observação tem caracteres inválidos");
        DisputeReturnReport r = new DisputeReturnReport();
        r.disputeId = dispute.getId();
        r.creditorId = dispute.getCreditorId();
        r.outcome = outcome;
        r.reportedOn = reportedOn;
        r.reportedAt = now;
        r.reportedBy = by;
        r.note = text;
        r.returnDueDate = current.getDueDate();
        r.status = ReturnReportStatus.OPEN;
        return r;
    }

    /**
     * Confirmação por uma pessoa da assessoria: só a declaração aberta e da espera atual (mesmo prazo, ainda
     * aguardando). Quem encerra a espera com a data declarada é a contestação ({@link Dispute#closeReturnFromReport}).
     */
    public void confirm(Dispute dispute, UUID by, Instant now) {
        requireOpen();
        requireCurrent(dispute);
        decide(ReturnReportStatus.CONFIRMED, by, now);
    }

    /** Recusa por uma pessoa da assessoria, com o motivo que o credor vê (texto curto, sem caracteres de controle). */
    public void decline(String reason, UUID by, Instant now) {
        requireOpen();
        String text = reason == null ? null : reason.strip();
        Guard.require(text != null && !text.isEmpty() && text.length() <= DECLINE_REASON_MAX,
                "dispute.return_report_reason_required",
                "Informe o motivo para não confirmar (até %d caracteres)".formatted(DECLINE_REASON_MAX));
        Guard.require(!CONTROL.matcher(text).find(), "dispute.return_report_reason_invalid",
                "O motivo tem caracteres inválidos");
        this.declineReason = text;
        decide(ReturnReportStatus.DECLINED, by, now);
    }

    /**
     * Substituída (nova declaração, registro direto da devolução, prorrogação ou desistência).
     *
     * @return {@code true} se estava aberta
     */
    public boolean supersede(UUID by, Instant now) {
        if (status != ReturnReportStatus.OPEN) {
            return false;
        }
        decide(ReturnReportStatus.SUPERSEDED, by, now);
        return true;
    }

    /** A declaração é da espera atual da contestação (ainda aguardando, com o mesmo prazo). */
    public boolean isCurrentFor(Dispute dispute) {
        return Objects.equals(dispute.getId(), disputeId) && dispute.getStatus().isOpen() && dispute.isAwaitingReturn()
                && returnDueDate.equals(dispute.getProductReturn().getDueDate());
    }

    private void requireOpen() {
        Guard.requireState(status == ReturnReportStatus.OPEN, "dispute.return_report_not_open",
                "Esta declaração do credor já foi tratada");
    }

    private void requireCurrent(Dispute dispute) {
        Guard.requireState(isCurrentFor(dispute), "dispute.return_report_stale",
                "A espera da devolução mudou depois desta declaração (prazo prorrogado ou espera encerrada)");
    }

    private void decide(ReturnReportStatus next, UUID by, Instant now) {
        Guard.require(by != null && now != null, "dispute.return_report_decider_required", "Quem decide é obrigatório");
        this.status = next;
        this.decidedAt = now;
        this.decidedBy = by;
    }

    public boolean isOpen() {
        return status == ReturnReportStatus.OPEN;
    }

    public boolean isReceived() {
        return outcome == ReturnReportOutcome.RECEIVED;
    }

    public UUID getDisputeId() {
        return disputeId;
    }

    public UUID getCreditorId() {
        return creditorId;
    }

    public ReturnReportOutcome getOutcome() {
        return outcome;
    }

    public LocalDate getReportedOn() {
        return reportedOn;
    }

    public Instant getReportedAt() {
        return reportedAt;
    }

    public UUID getReportedBy() {
        return reportedBy;
    }

    public String getNote() {
        return note;
    }

    public LocalDate getReturnDueDate() {
        return returnDueDate;
    }

    public ReturnReportStatus getStatus() {
        return status;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }

    public String getDeclineReason() {
        return declineReason;
    }
}
