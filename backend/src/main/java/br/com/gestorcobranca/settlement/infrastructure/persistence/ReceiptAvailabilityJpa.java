package br.com.gestorcobranca.settlement.infrastructure.persistence;

import br.com.gestorcobranca.settlement.domain.model.ReceiptAvailability;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

interface ReceiptAvailabilityJpa extends JpaRepository<ReceiptAvailability, UUID> {
    Optional<ReceiptAvailability> findByReceiptId(UUID receiptId);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into settlement.receipt_availability (id, tenant_id, version, created_at, updated_at, receipt_id,
                                                         creditor_id, available_on, basis)
            values (:id, :tenantId, 0, now(), now(), :receiptId, :creditorId, :availableOn, :basis)
            on conflict (tenant_id, receipt_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(UUID id, UUID tenantId, UUID receiptId, UUID creditorId, LocalDate availableOn, String basis);
}
