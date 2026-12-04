package br.com.gestorcobranca.companyregistry.domain.model;

import java.time.Instant;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Um mês da base da Receita e o andamento da carga dele ({@code companyregistry.md} §6). Guarda só números e códigos
 * fechados: nenhuma linha do arquivo, nenhum CNPJ, nenhuma mensagem de exceção.
 */
public final class Snapshot {

    /** Falhas seguidas no mesmo passo até o mês ficar {@link SnapshotStatus#FAILED}. */
    public static final int MAX_STEP_FAILURES = 3;

    private final UUID id;
    private final YearMonth referenceMonth;
    private final TargetTable target;
    private SnapshotStatus status;
    private int stepFailures;
    private String loadCursor;
    private final Map<String, Long> stats;
    private Long loadedRows;
    private String failureStep;
    private String failureCode;
    private final Map<SnapshotStatus, Instant> reachedAt;

    public Snapshot(UUID id, YearMonth referenceMonth, TargetTable target, SnapshotStatus status, int stepFailures,
                    String loadCursor, Map<String, Long> stats, Long loadedRows, String failureStep, String failureCode,
                    Map<SnapshotStatus, Instant> reachedAt) {
        this.id = Objects.requireNonNull(id);
        this.referenceMonth = Objects.requireNonNull(referenceMonth);
        this.target = Objects.requireNonNull(target);
        this.status = Objects.requireNonNull(status);
        this.stepFailures = stepFailures;
        this.loadCursor = loadCursor;
        this.stats = new LinkedHashMap<>(stats);
        this.loadedRows = loadedRows;
        this.failureStep = failureStep;
        this.failureCode = failureCode;
        this.reachedAt = new LinkedHashMap<>(reachedAt);
    }

    public static Snapshot discovered(UUID id, YearMonth month, TargetTable target, Instant now) {
        return new Snapshot(id, month, target, SnapshotStatus.DISCOVERED, 0, null, Map.of(), null, null, null,
                Map.of(SnapshotStatus.DISCOVERED, now));
    }

    /** Passo concluído: avança o estado e zera as falhas do passo. */
    public void reached(SnapshotStatus next, Instant now) {
        this.status = next;
        this.stepFailures = 0;
        this.failureStep = null;
        this.failureCode = null;
        this.reachedAt.put(next, now);
    }

    /**
     * Falha de um passo; depois de {@link #MAX_STEP_FAILURES} seguidas o mês fica {@link SnapshotStatus#FAILED}.
     *
     * @return verdadeiro se o mês ficou {@code FAILED}
     */
    public boolean failed(String step, RefreshFailure failure, Instant now) {
        this.stepFailures++;
        this.failureStep = step;
        this.failureCode = failure.name();
        if (stepFailures >= MAX_STEP_FAILURES) {
            this.status = SnapshotStatus.FAILED;
            this.reachedAt.put(SnapshotStatus.FAILED, now);
            return true;
        }
        return false;
    }

    /** Mês recusado pela plausibilidade (ou pela fonte): não é ativado e a base anterior continua. */
    public void rejected(String code, Instant now) {
        this.status = SnapshotStatus.REJECTED;
        this.failureStep = "validation";
        this.failureCode = code;
        this.reachedAt.put(SnapshotStatus.REJECTED, now);
    }

    /** Volta o mês a um passo anterior (ex.: staging perdido depois de queda do banco). */
    public void backTo(SnapshotStatus earlier) {
        this.status = earlier;
        this.loadCursor = null;
    }

    public void recordStat(String key, long value) {
        stats.put(key, value);
    }

    public long stat(String key) {
        return stats.getOrDefault(key, 0L);
    }

    public void loadCursor(String cursor) {
        this.loadCursor = cursor;
    }

    public void loadedRows(long rows) {
        this.loadedRows = rows;
    }

    public UUID id() {
        return id;
    }

    public YearMonth referenceMonth() {
        return referenceMonth;
    }

    public TargetTable target() {
        return target;
    }

    public SnapshotStatus status() {
        return status;
    }

    public int stepFailures() {
        return stepFailures;
    }

    public String loadCursor() {
        return loadCursor;
    }

    public Map<String, Long> stats() {
        return Map.copyOf(stats);
    }

    public Long loadedRows() {
        return loadedRows;
    }

    public String failureStep() {
        return failureStep;
    }

    public String failureCode() {
        return failureCode;
    }

    public Map<SnapshotStatus, Instant> reachedAt() {
        return Map.copyOf(reachedAt);
    }
}
