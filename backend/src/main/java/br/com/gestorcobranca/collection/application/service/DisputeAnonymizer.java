package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * LGPD (SEG-20261205-60): devedor anonimizado ({@code DebtorAnonymized}) — o número da nota fiscal da alegação de produto
 * sai das contestações dele, abertas ou encerradas. Pedido, recebimento, valor e a trilha ficam. A auditoria registra
 * só a quantidade. Idempotente (só toca as que ainda têm nota).
 */
@Component
class DisputeAnonymizer {

    private final DisputeRepository disputes;
    private final AuditTrail auditTrail;

    DisputeAnonymizer(DisputeRepository disputes, AuditTrail auditTrail) {
        this.disputes = disputes;
        this.auditTrail = auditTrail;
    }

    void anonymize(UUID debtorId, UUID sourceEventId) {
        List<Dispute> withInvoice = disputes.findByDebtorIdAndProductClaimInvoiceNumberIsNotNull(debtorId);
        int changed = 0;
        for (Dispute d : withInvoice) {
            if (d.anonymizeProductInvoice()) {
                disputes.save(d);
                changed++;
            }
        }
        if (changed > 0) {
            auditTrail.record(AuditEntry.of("dispute.product_invoice_anonymized", "debtor", debtorId)
                    .meta("sourceEventId", sourceEventId).meta("disputes", changed));
        }
    }
}
