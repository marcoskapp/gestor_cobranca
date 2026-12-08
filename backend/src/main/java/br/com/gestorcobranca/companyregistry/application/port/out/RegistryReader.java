package br.com.gestorcobranca.companyregistry.application.port.out;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Leitura da base ativa pelo papel da aplicação ({@code app_runtime}, só a visão e {@code snapshot}). */
public interface RegistryReader {

    List<Row> find(Collection<String> cnpjs);

    Optional<Active> active();

    /** Cargas descartadas, mais recente primeiro. */
    List<Discarded> discarded();

    /** Meses mais recentes, com andamento e contagens (tela da plataforma). */
    List<SnapshotRow> recent(int limit);

    /** Mês pelo id da carga. */
    Optional<SnapshotRow> snapshot(UUID id);

    record Row(String cnpj, int registrationStatus, LocalDate statusDate, Integer statusReason, String specialStatus,
               LocalDate specialStatusDate, Integer legalNature, LocalDate openedOn, Integer mainCnae,
               YearMonth referenceMonth, UUID loadId) {
    }

    record Active(YearMonth referenceMonth, Instant activatedAt, UUID loadId) {
    }

    record Discarded(UUID loadId, YearMonth referenceMonth, Instant discardedAt) {
    }

    /** Mês como gravado em {@code snapshot}: só códigos, contagens e instantes. */
    record SnapshotRow(UUID id, YearMonth referenceMonth, String target, String status, Map<String, Long> stats,
                       Long loadedRows, String failureStep, String failureCode, Instant updatedAt,
                       Instant discoveredAt, Instant stagedAt, Instant validatedAt, Instant activatedAt, Instant retiredAt,
                       Instant discardedAt) {
    }
}
