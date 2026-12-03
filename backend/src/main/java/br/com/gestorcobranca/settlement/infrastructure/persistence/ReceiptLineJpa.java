package br.com.gestorcobranca.settlement.infrastructure.persistence;

import br.com.gestorcobranca.settlement.domain.model.ReceiptLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ReceiptLineJpa extends JpaRepository<ReceiptLine, UUID> {
    List<ReceiptLine> findByReceiptIdOrderByCreatedAtAscIdAsc(UUID receiptId);

    List<ReceiptLine> findByReceiptIdIn(Collection<UUID> receiptIds);

    List<ReceiptLine> findByReversesLineIdIn(Collection<UUID> lineIds);
}
