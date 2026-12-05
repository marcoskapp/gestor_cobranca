package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.collection.domain.model.DisputeReturnReport;
import br.com.gestorcobranca.collection.domain.repository.DisputeReturnReportRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Índices: {@code uq_dispute_return_report_open} e {@code ix_dispute_return_report_dispute} (V0616). */
interface DisputeReturnReportJpaRepository extends JpaRepository<DisputeReturnReport, UUID>,
        DisputeReturnReportRepository {

    @Override
    @Query("select r from DisputeReturnReport r where r.disputeId in :ids and r.reportedAt = "
            + "(select max(x.reportedAt) from DisputeReturnReport x where x.disputeId = r.disputeId)")
    List<DisputeReturnReport> findLatestByDisputeIdIn(@Param("ids") Collection<UUID> disputeIds);
}
