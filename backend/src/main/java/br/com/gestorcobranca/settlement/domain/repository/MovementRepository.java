package br.com.gestorcobranca.settlement.domain.repository;

import br.com.gestorcobranca.settlement.domain.model.PaymentReconciliation;
import br.com.gestorcobranca.settlement.domain.model.ReceiptAvailability;
import br.com.gestorcobranca.settlement.domain.model.ReceiptLine;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Movimentos por título dos recebimentos ({@link ReceiptLine}), a conciliação dos pagamentos e a disponibilidade dos
 * recebimentos no arquivo de baixas do credor. Tudo só inclusão.
 */
public interface MovementRepository {

    ReceiptLine save(ReceiptLine line);

    List<ReceiptLine> findLinesByReceiptId(UUID receiptId);

    List<ReceiptLine> findLinesByReceiptIdIn(Collection<UUID> receiptIds);

    /** Linhas que estornam as informadas ({@code reverses_line_id}). */
    List<ReceiptLine> findLinesByReversesLineIdIn(Collection<UUID> lineIds);

    /**
     * Grava a disponibilidade se o recebimento ainda não tiver uma (idempotente sob concorrência: lançamento, apuração e
     * conciliação podem disputar o mesmo recebimento).
     *
     * @return {@code true} se gravou
     */
    boolean insertAvailabilityIfAbsent(UUID tenantId, ReceiptAvailability availability);

    Optional<ReceiptAvailability> findAvailability(UUID receiptId);

    /** Grava a conciliação do pagamento se ainda não houver (idempotente). */
    void insertReconciliationIfAbsent(UUID tenantId, PaymentReconciliation reconciliation);

    Optional<PaymentReconciliation> findReconciliation(UUID paymentId);
}
