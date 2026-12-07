package br.com.gestorcobranca.debt.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Último mês da base aberta do CNPJ em que a carteira ativa da assessoria foi requalificada por inteiro (decisão 1830:
 * a troca de mês não publica evento; o job diário compara o mês ativo com esta marca). Uma linha por assessoria (RLS).
 */
@Entity
@Table(name = "company_registry_watermark", schema = "debt")
public class CompanyRegistryWatermark extends TenantScopedEntity {

    @Column(name = "reference_month", nullable = false)
    private LocalDate referenceMonth;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    protected CompanyRegistryWatermark() {
    }

    public CompanyRegistryWatermark(YearMonth month, Instant completedAt) {
        advance(month, completedAt);
    }

    /** Marca o mês como requalificado (também para voltar a um mês anterior, quando a base volta). */
    public void advance(YearMonth month, Instant completedAt) {
        Guard.require(month != null && completedAt != null, "company_registry.watermark_invalid", "Mês obrigatório");
        this.referenceMonth = month.atDay(1);
        this.completedAt = completedAt;
    }

    public YearMonth getReferenceMonth() {
        return YearMonth.from(referenceMonth);
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
