package br.com.gestorcobranca.payment.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * Título coberto por um informe do credor no portal (Portal 2, decisão 1920; {@code V0816}): ligação por id, gravada
 * no informe com os títulos resolvidos na conferência, para a ficha do título listar os informes dele sem procurar o
 * número em texto. Append-only (sem update nem delete no banco).
 */
@Entity
@Table(name = "creditor_report_title", schema = "payment")
public class CreditorReportTitle extends TenantScopedEntity {

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "title_id", nullable = false, updatable = false)
    private UUID titleId;

    protected CreditorReportTitle() {
    }

    public static CreditorReportTitle of(UUID paymentId, UUID titleId) {
        Guard.require(paymentId != null && titleId != null, "payment.creditor_report_title_required",
                "Informe e título obrigatórios");
        CreditorReportTitle link = new CreditorReportTitle();
        link.paymentId = paymentId;
        link.titleId = titleId;
        return link;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getTitleId() {
        return titleId;
    }
}
