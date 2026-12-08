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
 * Verificação pública da empresa devedora (qualificação do devedor PJ; docs/negocio/qualificacao-devedor-pj.md):
 * registrada pelo operador (F1, {@link VerificationOrigin#MANUAL}) ou consultada na base aberta do CNPJ (F2,
 * {@link VerificationOrigin#AUTOMATIC}: situação cadastral da Receita, uma por devedor e mês da base, com os campos da
 * Receita que a decisão 1769 permite). Imutável: uma verificação nova substitui a anterior do mesmo tipo no resumo, e o
 * histórico fica. Apagada na anonimização do devedor.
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

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, length = 10, updatable = false)
    private VerificationOrigin origin;

    /** Mês da base da Receita (primeiro dia), só na automática. */
    @Column(name = "source_snapshot", updatable = false)
    private LocalDate sourceSnapshot;

    /** Carga da base de onde veio, só na automática (decisão 1967). */
    @Column(name = "source_load_id", updatable = false)
    private UUID sourceLoadId;

    @Column(name = "status_date", updatable = false)
    private LocalDate statusDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "special_status", length = 20, updatable = false)
    private CompanySpecialStatus specialStatus;

    @Column(name = "special_status_date", updatable = false)
    private LocalDate specialStatusDate;

    @Column(name = "legal_nature", updatable = false)
    private Integer legalNature;

    /** Natureza de pessoa natural (MEI, empresário individual ou desconhecida), só na automática. */
    @Column(name = "natural_person", updatable = false)
    private Boolean naturalPerson;

    @Column(name = "opened_on", updatable = false)
    private LocalDate openedOn;

    @Column(name = "main_cnae", updatable = false)
    private Integer mainCnae;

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
        this.origin = VerificationOrigin.MANUAL;
    }

    /**
     * Situação cadastral consultada na base aberta do CNPJ (F2). A data do fato é o primeiro dia do mês da base
     * (decisão 1772); pessoa natural leva só situação, data e natureza (decisão 1769).
     *
     * @param today hoje no fuso de negócio: base de mês futuro é recusada
     */
    public static CompanyVerification automatic(UUID debtorId, RegistryFacts facts, LocalDate today) {
        Guard.require(debtorId != null, "company_qualification.debtor_required", "Devedor obrigatório");
        Guard.require(facts != null && facts.referenceMonth() != null && facts.loadId() != null && facts.status() != null
                        && CompanyVerificationRules.results(VerificationKind.REGISTRATION_STATUS).contains(facts.status()),
                "company_qualification.registry_invalid", "Situação da base do CNPJ inválida");
        Guard.require(!facts.factDate().isAfter(today), "company_qualification.registry_invalid",
                "Mês da base do CNPJ no futuro");
        Guard.require(!facts.naturalPerson() || (facts.openedOn() == null && facts.mainCnae() == null
                        && facts.specialStatus() == null && facts.specialStatusDate() == null),
                "company_qualification.registry_invalid", "Pessoa natural leva só situação e natureza");
        CompanyVerification v = new CompanyVerification();
        v.debtorId = debtorId;
        v.kind = VerificationKind.REGISTRATION_STATUS;
        v.source = VerificationSource.RECEITA_FEDERAL;
        v.result = facts.status();
        v.verifiedOn = facts.factDate();
        v.origin = VerificationOrigin.AUTOMATIC;
        v.sourceSnapshot = facts.factDate();
        v.sourceLoadId = facts.loadId();
        v.statusDate = facts.statusDate();
        v.specialStatus = facts.specialStatus();
        v.specialStatusDate = facts.specialStatus() == null ? null : facts.specialStatusDate();
        v.legalNature = facts.legalNature();
        v.naturalPerson = facts.naturalPerson();
        v.openedOn = facts.openedOn();
        v.mainCnae = facts.mainCnae();
        return v;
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

    public VerificationOrigin getOrigin() {
        return origin;
    }

    public boolean isAutomatic() {
        return origin == VerificationOrigin.AUTOMATIC;
    }

    public LocalDate getSourceSnapshot() {
        return sourceSnapshot;
    }

    public UUID getSourceLoadId() {
        return sourceLoadId;
    }

    public LocalDate getStatusDate() {
        return statusDate;
    }

    public CompanySpecialStatus getSpecialStatus() {
        return specialStatus;
    }

    public LocalDate getSpecialStatusDate() {
        return specialStatusDate;
    }

    public Integer getLegalNature() {
        return legalNature;
    }

    /** Só na automática; na manual, {@code false} (o sistema só reconhece pessoa natural pela Receita). */
    public boolean isNaturalPerson() {
        return Boolean.TRUE.equals(naturalPerson);
    }

    public LocalDate getOpenedOn() {
        return openedOn;
    }

    public Integer getMainCnae() {
        return mainCnae;
    }
}
