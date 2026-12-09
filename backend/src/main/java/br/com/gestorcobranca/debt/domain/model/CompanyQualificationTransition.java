package br.com.gestorcobranca.debt.domain.model;

import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Mudança do estado guardado da qualificação (F2.3c-1, decisão 2050): para medir, por exemplo, o cumprimento de
 * acordos pelo resumo da data do acordo. Imutável; apagada na anonimização. Só enums, datas e ids.
 */
@Entity
@Table(name = "company_qualification_transition", schema = "debt")
public class CompanyQualificationTransition extends TenantScopedEntity {

    /** O que levou ao recálculo. */
    public enum Trigger { MANUAL_VERIFICATION, AUTOMATIC_VERIFICATION, INSOLVENCY_CHANGED, REGISTRY_RECONCILIATION }

    @Column(name = "debtor_id", nullable = false, updatable = false)
    private UUID debtorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 15, updatable = false)
    private CompanyQualificationCalculator.Status fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 15, updatable = false)
    private CompanyQualificationCalculator.Status toStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "registration_result", length = 20, updatable = false)
    private VerificationResult registrationResult;

    @Column(name = "insolvency_active", nullable = false, updatable = false)
    private boolean insolvencyActive;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger", nullable = false, length = 30, updatable = false)
    private Trigger trigger;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected CompanyQualificationTransition() {
    }

    public CompanyQualificationTransition(UUID debtorId, CompanyQualificationCalculator.Status fromStatus,
                                          CompanyQualificationState to, Trigger trigger, Instant changedAt) {
        this.debtorId = Objects.requireNonNull(debtorId);
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(to.getStatus());
        this.registrationResult = to.getRegistrationResult();
        this.insolvencyActive = to.isInsolvencyActive();
        this.trigger = Objects.requireNonNull(trigger);
        this.changedAt = Objects.requireNonNull(changedAt);
    }

    public UUID getDebtorId() {
        return debtorId;
    }

    public CompanyQualificationCalculator.Status getFromStatus() {
        return fromStatus;
    }

    public CompanyQualificationCalculator.Status getToStatus() {
        return toStatus;
    }

    public VerificationResult getRegistrationResult() {
        return registrationResult;
    }

    public boolean isInsolvencyActive() {
        return insolvencyActive;
    }

    public Trigger getTrigger() {
        return trigger;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
