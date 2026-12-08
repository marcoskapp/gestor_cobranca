package br.com.gestorcobranca.debt.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Alerta da Receita: pendência prioritária para revisão humana quando a base aberta do CNPJ indica situação baixada,
 * inapta, suspensa ou nula, ou recuperação judicial ou falência (qualificação F2.2b; decisões 1772, 1838 e 1840). Nada
 * é suspenso automaticamente (decisão 1761). Fecha por dispensa com motivo, registro do marcador de insolvência,
 * devedor sem título em cobrança, situação que mudou na Receita ou mês da base descartado (decisão 1837).
 */
@Entity
@Table(name = "company_registry_alert", schema = "debt")
public class CompanyRegistryAlert extends TenantScopedEntity {

    public static final int MAX_NOTE = 280;

    public enum Kind { REGISTRATION, INSOLVENCY }

    public enum Status { OPEN, CLOSED }

    public enum CloseReason { DISMISSED, INSOLVENCY_REGISTERED, NO_ACTIVE_TITLES, SITUATION_CHANGED, MONTH_DISCARDED }

    @Column(name = "debtor_id", nullable = false, updatable = false)
    private UUID debtorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20, updatable = false)
    private Kind kind;

    /** Situação cadastral (REGISTRATION) ou situação especial (INSOLVENCY), no vocabulário do {@code debt}. */
    @Column(name = "situation", nullable = false, length = 20, updatable = false)
    private String situation;

    @Column(name = "situation_date", updatable = false)
    private LocalDate situationDate;

    @Column(name = "branch_only", nullable = false, updatable = false)
    private boolean branchOnly;

    @Column(name = "source_snapshot", nullable = false, updatable = false)
    private LocalDate sourceSnapshot;

    /** Carga da base de onde veio (decisão 1967): carga descartada fecha o alerta. */
    @Column(name = "source_load_id", nullable = false, updatable = false)
    private UUID sourceLoadId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "closed_reason", length = 30)
    private CloseReason closedReason;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closed_by")
    private UUID closedBy;

    @Column(name = "dismiss_note", length = MAX_NOTE)
    private String dismissNote;

    /** Quando o motivo foi apagado pela retenção (decisão 1902); a situação dispensada fica. */
    @Column(name = "dismiss_note_purged_at")
    private Instant dismissNotePurgedAt;

    protected CompanyRegistryAlert() {
    }

    /**
     * @param branchOnly filial com a matriz ativa na base: só conferência, sem sugerir devolução (decisão 1838)
     */
    public CompanyRegistryAlert(UUID debtorId, Kind kind, String situation, LocalDate situationDate, boolean branchOnly,
                                LocalDate sourceSnapshot, UUID sourceLoadId) {
        Guard.require(debtorId != null && kind != null && situation != null && sourceSnapshot != null
                        && sourceLoadId != null,
                "company_registry_alert.invalid", "Alerta da Receita incompleto");
        Guard.require(kind == Kind.REGISTRATION || !branchOnly, "company_registry_alert.invalid",
                "Recuperação judicial e falência valem para a empresa inteira");
        this.debtorId = debtorId;
        this.kind = kind;
        this.situation = situation;
        this.situationDate = situationDate;
        this.branchOnly = branchOnly;
        this.sourceSnapshot = sourceSnapshot;
        this.sourceLoadId = sourceLoadId;
        this.status = Status.OPEN;
    }

    /** O mesmo fato da Receita (situação e data): uma dispensa dele não volta (decisão 1772). */
    public boolean sameFact(String otherSituation, LocalDate otherDate) {
        return situation.equals(otherSituation) && Objects.equals(situationDate, otherDate);
    }

    public void close(CloseReason reason, Instant at, UUID by) {
        Guard.requireState(status == Status.OPEN, "company_registry_alert.closed", "O alerta já foi encerrado");
        Guard.require(reason != null && reason != CloseReason.DISMISSED, "company_registry_alert.invalid",
                "Use a dispensa com motivo");
        this.status = Status.CLOSED;
        this.closedReason = reason;
        this.closedAt = at;
        this.closedBy = by;
    }

    /** Dispensa por uma pessoa, com motivo (sem dado de pessoa física). */
    public void dismiss(String note, Instant at, UUID by) {
        Guard.requireState(status == Status.OPEN, "company_registry_alert.closed", "O alerta já foi encerrado");
        String trimmed = note == null ? "" : note.strip();
        Guard.require(!trimmed.isEmpty(), "company_registry_alert.note_required", "Informe o motivo da dispensa");
        Guard.require(trimmed.length() <= MAX_NOTE, "company_registry_alert.note_too_long",
                "Motivo com até " + MAX_NOTE + " caracteres");
        Guard.require(by != null, "company_registry_alert.invalid", "Quem dispensou é obrigatório");
        this.status = Status.CLOSED;
        this.closedReason = CloseReason.DISMISSED;
        this.closedAt = at;
        this.closedBy = by;
        this.dismissNote = trimmed;
    }

    public boolean isOpen() {
        return status == Status.OPEN;
    }

    public UUID getDebtorId() {
        return debtorId;
    }

    public Kind getKind() {
        return kind;
    }

    public String getSituation() {
        return situation;
    }

    public LocalDate getSituationDate() {
        return situationDate;
    }

    public boolean isBranchOnly() {
        return branchOnly;
    }

    public LocalDate getSourceSnapshot() {
        return sourceSnapshot;
    }

    public UUID getSourceLoadId() {
        return sourceLoadId;
    }

    public Status getStatus() {
        return status;
    }

    public CloseReason getClosedReason() {
        return closedReason;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public String getDismissNote() {
        return dismissNote;
    }

    public Instant getDismissNotePurgedAt() {
        return dismissNotePurgedAt;
    }
}
