package br.com.gestorcobranca.settlement.infrastructure.persistence;

import br.com.gestorcobranca.settlement.domain.model.PaymentReconciliation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface PaymentReconciliationJpa extends JpaRepository<PaymentReconciliation, UUID> {
    Optional<PaymentReconciliation> findByPaymentId(UUID paymentId);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into settlement.payment_reconciliation (id, tenant_id, version, created_at, updated_at, payment_id,
                                                           creditor_id, reconciled_at)
            values (:id, :tenantId, 0, now(), now(), :paymentId, :creditorId, :reconciledAt)
            on conflict (tenant_id, payment_id) do nothing
            """, nativeQuery = true)
    void insertIfAbsent(UUID id, UUID tenantId, UUID paymentId, UUID creditorId, Instant reconciledAt);
}
