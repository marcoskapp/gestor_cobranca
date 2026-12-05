package br.com.gestorcobranca.collection.domain.repository;

import br.com.gestorcobranca.collection.domain.model.DisputeReturnReport;
import br.com.gestorcobranca.collection.domain.model.ReturnReportStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Declarações de recebimento do produto devolvido feitas pelo credor no portal (fase C1). */
public interface DisputeReturnReportRepository {

    DisputeReturnReport save(DisputeReturnReport report);

    /** Grava já: a substituição da aberta precisa chegar ao banco antes da nova (índice único da aberta). */
    DisputeReturnReport saveAndFlush(DisputeReturnReport report);

    Optional<DisputeReturnReport> findById(UUID id);

    Optional<DisputeReturnReport> findFirstByDisputeIdAndStatus(UUID disputeId, ReturnReportStatus status);

    /** A mais recente da contestação (a aberta, se houver, é sempre a mais recente). */
    Optional<DisputeReturnReport> findFirstByDisputeIdOrderByReportedAtDesc(UUID disputeId);

    /** Só a mais recente de cada contestação (listas: uma linha por contestação, sem carregar o histórico). */
    List<DisputeReturnReport> findLatestByDisputeIdIn(Collection<UUID> disputeIds);
}
