package br.com.gestorcobranca.creditorrequest.domain.model;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ClosedReason;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Status;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Theme;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import org.hibernate.annotations.DynamicUpdate;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Conversa da pessoa do credor com a assessoria num contexto (ADR 0016; fase C2: a contestação). Uma aberta por
 * contexto. Guarda o "aguardando a assessoria" (desde a primeira mensagem do credor sem resposta, com o lembrete
 * "responde até") e fecha quando o contexto encerra — depois disso, só leitura. O credor vem sempre do contexto.
 */
@Entity
@DynamicUpdate
@Table(name = "request", schema = "creditorrequest")
public class CreditorRequest extends TenantScopedEntity {

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "context_type", nullable = false, length = 20, updatable = false)
    private ContextType contextType;

    @Column(name = "context_id", updatable = false)
    private UUID contextId;

    @Column(name = "context_reference", nullable = false, length = 20, updatable = false)
    private String contextReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "theme", nullable = false, length = 30, updatable = false)
    private Theme theme;

    @Column(name = "debtor_id", updatable = false)
    private UUID debtorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "closed_reason", length = 20)
    private ClosedReason closedReason;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "awaiting_agency_since")
    private Instant awaitingAgencySince;

    @Column(name = "agency_due_on")
    private LocalDate agencyDueOn;

    @Column(name = "awaiting_creditor_since")
    private Instant awaitingCreditorSince;

    @Column(name = "creditor_due_on")
    private LocalDate creditorDueOn;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    @Column(name = "last_sequence", nullable = false)
    private int lastSequence;

    @Column(name = "opened_by", nullable = false, updatable = false)
    private UUID openedBy;

    protected CreditorRequest() {
    }

    /** Conversa da contestação, aberta pela primeira mensagem (do credor ou da assessoria). */
    public static CreditorRequest forDispute(UUID creditorId, UUID disputeId, String protocol, UUID debtorId,
                                             UUID openedBy, Instant now) {
        Guard.require(creditorId != null && disputeId != null && openedBy != null && now != null && protocol != null
                        && !protocol.isBlank() && protocol.length() <= 20,
                "creditor_request.context_required", "Contexto da conversa obrigatório");
        CreditorRequest r = new CreditorRequest();
        r.creditorId = creditorId;
        r.contextType = ContextType.DISPUTE;
        r.contextId = disputeId;
        r.contextReference = protocol;
        r.theme = Theme.DISPUTE_MESSAGE;
        r.debtorId = debtorId;
        r.status = Status.OPEN;
        r.lastMessageAt = now;
        r.lastSequence = 0;
        r.openedBy = openedBy;
        return r;
    }

    /**
     * Mensagem do credor: a conversa passa (ou continua) a aguardar a assessoria; o prazo é o da primeira mensagem sem
     * resposta.
     *
     * @return número da mensagem na conversa
     */
    public int creditorMessage(Instant now, LocalDate agencyDueOn) {
        requireOpen();
        Guard.require(agencyDueOn != null, "creditor_request.due_required", "Prazo da assessoria obrigatório");
        if (awaitingAgencySince == null) {
            awaitingAgencySince = now;
            this.agencyDueOn = agencyDueOn;
        }
        return next(now);
    }

    /**
     * Resposta da assessoria (mensagem ou pedido formal): a conversa deixa de aguardar a assessoria.
     *
     * @return número da mensagem na conversa
     */
    public int agencyAnswer(Instant now) {
        requireOpen();
        awaitingAgencySince = null;
        agencyDueOn = null;
        return next(now);
    }

    /** O contexto encerrou: a conversa fica só leitura e sai da pendência. @return se estava aberta */
    public boolean closeByContext(Instant now) {
        if (status == Status.CLOSED) {
            return false;
        }
        status = Status.CLOSED;
        closedReason = ClosedReason.CONTEXT_CLOSED;
        closedAt = now;
        awaitingAgencySince = null;
        agencyDueOn = null;
        awaitingCreditorSince = null;
        creditorDueOn = null;
        return true;
    }

    public boolean isOpen() {
        return status == Status.OPEN;
    }

    public boolean isAwaitingAgency() {
        return awaitingAgencySince != null;
    }

    /** Lembrete vencido: hoje já passou do "responde até". */
    public boolean isAgencyOverdue(LocalDate today) {
        return agencyDueOn != null && today.isAfter(agencyDueOn);
    }

    public void requireOpen() {
        Guard.requireState(status == Status.OPEN, "creditor_request.closed",
                "A conversa está encerrada: a contestação já foi resolvida ou retirada");
    }

    private int next(Instant now) {
        lastSequence++;
        lastMessageAt = now;
        return lastSequence;
    }

    public UUID getCreditorId() { return creditorId; }
    public ContextType getContextType() { return contextType; }
    public UUID getContextId() { return contextId; }
    public String getContextReference() { return contextReference; }
    public Theme getTheme() { return theme; }
    public UUID getDebtorId() { return debtorId; }
    public Status getStatus() { return status; }
    public ClosedReason getClosedReason() { return closedReason; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getAwaitingAgencySince() { return awaitingAgencySince; }
    public LocalDate getAgencyDueOn() { return agencyDueOn; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public int getLastSequence() { return lastSequence; }
    public UUID getOpenedBy() { return openedBy; }
}
