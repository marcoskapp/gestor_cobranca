package br.com.gestorcobranca.debt.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Base legal da finalidade "qualificação do devedor", por assessoria (docs/negocio/qualificacao-devedor-pj.md §8,
 * decisão 1766): sem registro, novas verificações são recusadas. Mesmo padrão do score: proteção do crédito
 * (art. 7º X) ou legítimo interesse (art. 7º IX, com a referência da avaliação).
 */
@Entity
@Table(name = "company_qualification_settings", schema = "debt")
public class CompanyQualificationSettings extends TenantScopedEntity {

    public static final int MAX_REFERENCE = 500;
    public static final String LEGITIMATE_INTEREST = "LEGITIMATE_INTEREST";
    public static final String CREDIT_PROTECTION = "CREDIT_PROTECTION";
    private static final Set<String> BASES = Set.of(LEGITIMATE_INTEREST, CREDIT_PROTECTION);

    @Column(name = "legal_basis", length = 30)
    private String legalBasis;

    @Column(name = "legal_basis_reference", length = MAX_REFERENCE)
    private String legalBasisReference;

    @Column(name = "legal_basis_registered_at")
    private Instant legalBasisRegisteredAt;

    @Column(name = "legal_basis_registered_by")
    private UUID legalBasisRegisteredBy;

    /**
     * Fim da primeira conferência do estado guardado com a base legal vigente (F2.3c-2, decisão 2059): sem ela o resumo
     * guardado não vale como critério de fila.
     */
    @Column(name = "states_reconciled_at")
    private Instant statesReconciledAt;

    public CompanyQualificationSettings() {
    }

    public void registerLegalBasis(String basis, String reference, Instant now, UUID actorId) {
        Guard.require(basis != null && BASES.contains(basis), "company_qualification.legal_basis_invalid",
                "Escolha proteção do crédito ou legítimo interesse");
        String ref = reference == null || reference.isBlank() ? null : reference.strip();
        Guard.require(!LEGITIMATE_INTEREST.equals(basis) || ref != null,
                "company_qualification.legal_basis_reference_required",
                "Informe a referência da avaliação de legítimo interesse");
        Guard.require(ref == null || ref.length() <= MAX_REFERENCE, "company_qualification.legal_basis_reference_too_long",
                "Referência com até " + MAX_REFERENCE + " caracteres");
        this.legalBasis = basis;
        this.legalBasisReference = ref;
        this.legalBasisRegisteredAt = now;
        this.legalBasisRegisteredBy = actorId;
        // o estado calculado antes do registro é recalculado pela conferência seguinte (decisão 2058)
        this.statesReconciledAt = null;
    }

    /** Desliga o registro de novas verificações; as existentes continuam visíveis. */
    public void clearLegalBasis() {
        this.legalBasis = null;
        this.legalBasisReference = null;
        this.legalBasisRegisteredAt = null;
        this.legalBasisRegisteredBy = null;
        this.statesReconciledAt = null;
    }

    /**
     * A conferência iniciada em {@code startedAt} terminou com a base legal registrada. Base registrada depois do início
     * não conta: os lotes já conferidos foram calculados antes do registro.
     *
     * @return true se o resumo passou a valer agora
     */
    public boolean markStatesReconciled(Instant startedAt, Instant now) {
        if (!legalBasisRegistered() || statesReconciledAt != null || getLegalBasisRegisteredAt().isAfter(startedAt)) {
            return false;
        }
        this.statesReconciledAt = now;
        return true;
    }

    /** O resumo guardado vale como critério: base legal registrada e conferida depois do registro. */
    public boolean statesAvailable() {
        return legalBasisRegistered() && statesReconciledAt != null;
    }

    public Instant getStatesReconciledAt() {
        return statesReconciledAt;
    }

    public boolean legalBasisRegistered() {
        return legalBasis != null && legalBasisRegisteredAt != null;
    }

    public String getLegalBasis() {
        return legalBasis;
    }

    public String getLegalBasisReference() {
        return legalBasisReference;
    }

    public Instant getLegalBasisRegisteredAt() {
        return legalBasisRegisteredAt;
    }
}
