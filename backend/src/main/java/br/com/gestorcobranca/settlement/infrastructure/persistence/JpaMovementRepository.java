package br.com.gestorcobranca.settlement.infrastructure.persistence;

import br.com.gestorcobranca.settlement.domain.model.PaymentReconciliation;
import br.com.gestorcobranca.settlement.domain.model.ReceiptAvailability;
import br.com.gestorcobranca.settlement.domain.model.ReceiptLine;
import br.com.gestorcobranca.settlement.domain.repository.MovementRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JpaMovementRepository implements MovementRepository {

    private final ReceiptLineJpa lines;
    private final ReceiptAvailabilityJpa availabilities;
    private final PaymentReconciliationJpa reconciliations;

    JpaMovementRepository(ReceiptLineJpa lines, ReceiptAvailabilityJpa availabilities,
                          PaymentReconciliationJpa reconciliations) {
        this.lines = lines;
        this.availabilities = availabilities;
        this.reconciliations = reconciliations;
    }

    @Override
    public ReceiptLine save(ReceiptLine line) {
        return lines.save(line);
    }

    @Override
    public List<ReceiptLine> findLinesByReceiptId(UUID receiptId) {
        return lines.findByReceiptIdOrderByCreatedAtAscIdAsc(receiptId);
    }

    @Override
    public List<ReceiptLine> findLinesByReceiptIdIn(Collection<UUID> receiptIds) {
        return receiptIds.isEmpty() ? List.of() : lines.findByReceiptIdIn(receiptIds);
    }

    @Override
    public List<ReceiptLine> findLinesByReversesLineIdIn(Collection<UUID> lineIds) {
        return lineIds.isEmpty() ? List.of() : lines.findByReversesLineIdIn(lineIds);
    }

    @Override
    public boolean insertAvailabilityIfAbsent(UUID tenantId, ReceiptAvailability a) {
        return availabilities.insertIfAbsent(a.getId(), tenantId, a.getReceiptId(), a.getCreditorId(), a.getAvailableOn(),
                a.getBasis().name()) > 0;
    }

    @Override
    public Optional<ReceiptAvailability> findAvailability(UUID receiptId) {
        return availabilities.findByReceiptId(receiptId);
    }

    @Override
    public void insertReconciliationIfAbsent(UUID tenantId, PaymentReconciliation r) {
        reconciliations.insertIfAbsent(r.getId(), tenantId, r.getPaymentId(), r.getCreditorId(), r.getReconciledAt());
    }

    @Override
    public Optional<PaymentReconciliation> findReconciliation(UUID paymentId) {
        return reconciliations.findByPaymentId(paymentId);
    }
}
