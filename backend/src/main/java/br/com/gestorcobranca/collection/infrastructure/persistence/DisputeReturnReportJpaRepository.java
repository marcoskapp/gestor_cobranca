package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.collection.domain.model.DisputeReturnReport;
import br.com.gestorcobranca.collection.domain.repository.DisputeReturnReportRepository;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Índices: {@code uq_dispute_return_report_open} e {@code ix_dispute_return_report_dispute} (V0616). */
interface DisputeReturnReportJpaRepository extends JpaRepository<DisputeReturnReport, UUID>,
        DisputeReturnReportRepository {
}
