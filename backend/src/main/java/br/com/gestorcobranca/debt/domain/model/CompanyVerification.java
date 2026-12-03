package br.com.gestorcobranca.debt.domain.model;

import br.com.gestorcobranca.debt.domain.service.CompanyVerificationRules;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Verificação pública da empresa devedora registrada pelo operador (qualificação do devedor PJ, fase F1;
 * docs/negocio/qualificacao-devedor-pj.md). Imutável: uma verificação nova substitui a anterior do mesmo tipo no
 * resumo, e o histórico fica. Apagada na anonimização do devedor.
 */
@Entity
@Table(name = "company_verification", schema = "debt")
public class CompanyVerification extends TenantScopedEntity {

    public static final int MAX_NOTE = 280;

    @Column(name = "debtor_id", nullable = false, updatable = false)
    private UUID debtorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30, updatable = false)
    private VerificationKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 30, updatable = false)
    private VerificationSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 30, updatable = false)
    private VerificationResult result;

    @Column(name = "verified_on", nullable = false, updatable = false)
    private LocalDate verifiedOn;

    @Column(name = "reputation_score", precision = 3, scale = 1, updatable = false)
    private BigDecimal reputationScore;

    @Column(name = "complaint_count", updatable = false)
    private Integer complaintCount;

    @Column(name = "note", length = MAX_NOTE, updatable = false)
    private String note;

    protected CompanyVerification() {
    }

    /**
     * @param verifiedOn data da consulta à fonte: entre hoje menos a validade ({@link CompanyVerificationRules#VALIDITY})
     *                   e hoje
     * @param today      hoje no fuso de negócio
     */
    public CompanyVerification(UUID debtorId, VerificationKind kind, VerificationSource source,
                               VerificationResult result, LocalDate verifiedOn, BigDecimal reputationScore,
                               Integer complaintCount, String note, LocalDate today) {
        Guard.require(debtorId != null, "company_qualification.debtor_required", "Devedor obrigatório");
        CompanyVerificationRules.requireValid(kind, source, result, reputationScore, complaintCount);
        Guard.require(verifiedOn != null && !verifiedOn.isAfter(today)
                        && !verifiedOn.isBefore(today.minus(CompanyVerificationRules.VALIDITY)),
                "company_qualification.verified_on_invalid",
                "A data da verificação deve estar entre os últimos 180 dias e hoje");
        String trimmed = note == null || note.isBlank() ? null : note.strip();
        Guard.require(trimmed == null || trimmed.length() <= MAX_NOTE, "company_qualification.note_too_long",
                "Observação com até " + MAX_NOTE + " caracteres");
        this.debtorId = debtorId;
        this.kind = kind;
        this.source = source;
        this.result = result;
        this.verifiedOn = verifiedOn;
        this.reputationScore = reputationScore;
        this.complaintCount = complaintCount;
        this.note = trimmed;
    }

    public UUID getDebtorId() {
        return debtorId;
    }

    public VerificationKind getKind() {
        return kind;
    }

    public VerificationSource getSource() {
        return source;
    }

    public VerificationResult getResult() {
        return result;
    }

    public LocalDate getVerifiedOn() {
        return verifiedOn;
    }

    public BigDecimal getReputationScore() {
        return reputationScore;
    }

    public Integer getComplaintCount() {
        return complaintCount;
    }

    public String getNote() {
        return note;
    }
}
