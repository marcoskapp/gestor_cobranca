package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource;
import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource.Download;
import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource.RemoteFile;
import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource.SourceException;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceArchive;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase.DatabaseException;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase.FileEntry;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase.Session;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase.StagingCounts;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase.TargetCounts;
import br.com.gestorcobranca.companyregistry.domain.model.CompanyRecord;
import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.LoadCounts;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.companyregistry.domain.model.RejectionReason;
import br.com.gestorcobranca.companyregistry.domain.model.Snapshot;
import br.com.gestorcobranca.companyregistry.domain.model.SnapshotStatus;
import br.com.gestorcobranca.companyregistry.domain.model.SpecialStatus;
import br.com.gestorcobranca.companyregistry.domain.model.TargetTable;
import br.com.gestorcobranca.companyregistry.domain.service.PlausibilityRules;
import br.com.gestorcobranca.companyregistry.domain.service.ReceitaLayout;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Ids;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Function;

/**
 * Passos do job mensal da base do CNPJ ({@code companyregistry.md} §6): descoberta → download → staging → carga →
 * validação → troca. Cada passo é retomável pelo estado em {@code snapshot}; uma falha guarda só o passo e um código
 * fechado. Nenhum CNPJ, linha do arquivo ou mensagem do banco vai para log ou métrica (SEG-20261204-43).
 */
@Service
public class RegistryRefreshService {

    /** Arquivos baixados de cada mês (lista fechada; Sócios, Simples e tabelas de domínio nunca). */
    public static final List<String> COMPANY_FILES = numbered("Empresas");
    public static final List<String> ESTABLISHMENT_FILES = numbered("Estabelecimentos");
    public static final List<String> FILES;

    static {
        List<String> all = new ArrayList<>(COMPANY_FILES);
        all.addAll(ESTABLISHMENT_FILES);
        FILES = List.copyOf(all);
    }

    /** Prefixos de CNPJ em ordem de bytes ({@code collate "C"}): a carga anda por eles, uma transação cada. */
    static final List<String> PREFIXES = prefixes();

    private static final Logger LOG = LoggerFactory.getLogger(RegistryRefreshService.class);
    private static final int TRUNCATE_ATTEMPTS = 5;
    private static final Duration TRUNCATE_RETRY_WAIT = Duration.ofSeconds(30);

    private final CompanyRegistrySource source;
    private final ReferenceArchive archive;
    private final ReferenceDatabase database;
    private final CompanyRegistryProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Sleeper sleeper;

    /** Espera entre tentativas (substituível em testes). */
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    @Autowired
    public RegistryRefreshService(CompanyRegistrySource source, ReferenceArchive archive, ReferenceDatabase database,
                                  CompanyRegistryProperties properties, Clock clock, MeterRegistry meterRegistry) {
        this(source, archive, database, properties, clock, meterRegistry, d -> Thread.sleep(d.toMillis()));
    }

    RegistryRefreshService(CompanyRegistrySource source, ReferenceArchive archive, ReferenceDatabase database,
                           CompanyRegistryProperties properties, Clock clock, MeterRegistry meterRegistry,
                           Sleeper sleeper) {
        this.source = source;
        this.archive = archive;
        this.database = database;
        this.properties = properties;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.sleeper = sleeper;
    }

    /** Resultado de uma execução (para o log técnico e os testes). */
    public enum Outcome {
        DISABLED, BUSY, UP_TO_DATE, PAUSED, ACTIVATED, REJECTED, STEP_FAILED, FAILED, STAGING_LOST, SOURCE_CHANGED
    }

    /**
     * Modo da execução, decidido pelo executor pelo relógio (AQ-03): {@code FULL} na janela da noite (decisão 1831);
     * {@code LIGHT} fora dela — só aplica o pedido da plataforma: não consulta a Receita, não baixa nem carrega; o que
     * o pedido deixou pronto (tentar de novo) anda na próxima janela (decisão 1968, ADR 0019 §2).
     */
    public enum Mode {
        FULL, LIGHT
    }

    /** Executa os passos pendentes até o prazo; o que faltar continua na próxima execução. */
    public Outcome runOnce(Instant deadline) {
        return runOnce(deadline, Mode.FULL);
    }

    /** Executa, no modo dado, o pedido da plataforma pendente e os passos pendentes até o prazo. */
    public Outcome runOnce(Instant deadline, Mode mode) {
        if (properties.source().provider() == CompanyRegistryProperties.Provider.NONE || !database.configured()) {
            LOG.atInfo().addKeyValue("event", "companyregistry.loader.disabled")
                    .log("Base do CNPJ: fonte ou credencial do job não configurada; carga desligada");
            return Outcome.DISABLED;
        }
        return database.inSession(session -> {
            applyPending(session);
            if (mode == Mode.LIGHT) {
                return Outcome.PAUSED;
            }
            return run(session, deadline, mode);
        }).orElse(Outcome.BUSY);
    }

    private Outcome run(Session session, Instant deadline, Mode mode) {
        Optional<Snapshot> pending = session.inProgress();
        Snapshot snapshot;
        if (pending.isPresent()) {
            snapshot = pending.get();
        } else {
            Optional<Snapshot> discovered = discover(session);
            if (discovered.isEmpty()) {
                return Outcome.UP_TO_DATE;
            }
            snapshot = discovered.get();
        }
        while (snapshot.status().inProgress()) {
            if (clock.instant().isAfter(deadline)) {
                return Outcome.PAUSED;
            }
            SnapshotStatus before = snapshot.status();
            String step = stepOf(before);
            Instant started = clock.instant();
            try {
                Outcome special = switch (before) {
                    case DISCOVERED -> download(session, snapshot, deadline);
                    case DOWNLOADED -> stage(session, snapshot);
                    case STAGED -> load(session, snapshot, deadline);
                    case LOADED -> validate(session, snapshot);
                    case VALIDATED -> activate(session, snapshot);
                    default -> throw new IllegalStateException();
                };
                if (special != null) {
                    return special;
                }
                stepDone(snapshot, step, started);
            } catch (StepException | SourceException | DatabaseException | ArchiveLines.LimitException e) {
                return stepFailed(session, snapshot, step, failureOf(e), e);
            } catch (RuntimeException e) {
                return stepFailed(session, snapshot, step, RefreshFailure.UNEXPECTED, e);
            }
        }
        return switch (snapshot.status()) {
            case ACTIVE -> Outcome.ACTIVATED;
            case REJECTED -> Outcome.REJECTED;
            default -> Outcome.FAILED;
        };
    }

    // ------------------------------------------------------------------ descoberta

    private Optional<Snapshot> discover(Session session) {
        YearMonth current = YearMonth.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        Optional<YearMonth> latest = source.releases().stream().filter(m -> !m.isAfter(current)).max(YearMonth::compareTo);
        if (latest.isEmpty()) {
            return Optional.empty();
        }
        Optional<YearMonth> attempted = session.latestAttemptedMonth();
        if (attempted.isPresent() && !latest.get().isAfter(attempted.get())) {
            return Optional.empty();
        }
        // mês descartado pela plataforma: só volta como carga nova se a Receita o republicou (manifesto diferente; AQ-01)
        List<FileEntry> discarded = session.lastDiscardedFiles(latest.get());
        if (!discarded.isEmpty() && sameManifest(discarded, source.files(latest.get()))) {
            return Optional.empty();
        }
        TargetTable target = session.active().map(a -> a.target().other()).orElse(TargetTable.A);
        Snapshot snapshot = Snapshot.discovered(Ids.newId(), latest.get(), target, clock.instant());
        session.insert(snapshot, clock.instant());
        LOG.atInfo().addKeyValue("event", "companyregistry.refresh.step").addKeyValue("step", "discovery")
                .addKeyValue("month", snapshot.referenceMonth().toString())
                .log("Base do CNPJ: novo mês da Receita encontrado");
        return Optional.of(snapshot);
    }

    private static boolean sameManifest(List<FileEntry> discarded, Map<String, RemoteFile> remote) {
        if (discarded.size() != remote.size()) {
            return false;
        }
        for (FileEntry entry : discarded) {
            RemoteFile file = remote.get(entry.name());
            if (file == null || file.size() != entry.size() || !file.etag().equals(entry.etag())) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ pedidos da plataforma

    /**
     * Aplica o pedido da plataforma pendente sob a trava de sessão do job (nenhuma carga anda ao mesmo tempo), com tudo
     * conferido de novo: validade, estado e versão do mês, mês mais recente, tabela intacta e limites duros
     * (SEG-20261207-11/-14). O resultado vai para o pedido, a métrica e o log técnico (só códigos e o mês).
     */
    private void applyPending(Session session) {
        Optional<OperationRequest> pending = session.pendingRequest();
        if (pending.isEmpty()) {
            return;
        }
        OperationRequest request = pending.get();
        Instant now = clock.instant();
        Optional<Snapshot> target = session.snapshot(request.snapshotId());
        OperationResult result;
        try {
            if (request.expired(now)) {
                result = OperationResult.EXPIRED;
                session.refuse(request, result, now);
            } else {
                result = switch (request.action()) {
                    case ROLLBACK -> session.rollback(request, now);
                    case RETRY -> target.map(s -> session.retry(request, resumeFrom(s), now))
                            .orElseGet(() -> refuse(session, request, OperationResult.STALE, now));
                    case RELEASE -> release(session, request, target.orElse(null), now);
                };
            }
        } catch (DatabaseException e) {
            meterRegistry.counter("companyregistry.operation", "action", request.action().name().toLowerCase(java.util.Locale.ROOT),
                    "outcome", "error").increment();
            LOG.atError().addKeyValue("event", "companyregistry.operation.failed")
                    .addKeyValue("action", request.action().name()).addKeyValue("code", e.failure().name())
                    .addKeyValue("sqlState", e.sqlState()).addKeyValue("requestId", request.id())
                    .log("Base do CNPJ: falha ao aplicar o pedido da plataforma; ele continua pendente");
            return;
        }
        meterRegistry.counter("companyregistry.operation", "action", request.action().name().toLowerCase(java.util.Locale.ROOT),
                "outcome", result.name().toLowerCase(java.util.Locale.ROOT)).increment();
        LOG.atInfo().addKeyValue("event", "companyregistry.operation.applied")
                .addKeyValue("action", request.action().name()).addKeyValue("result", result.name())
                .addKeyValue("requestId", request.id())
                .addKeyValue("month", target.map(s -> s.referenceMonth().toString()).orElse(null))
                .addKeyValue("securityAlert", result.applied() && request.action() != OperationAction.RETRY)
                .log("Base do CNPJ: pedido da plataforma tratado");
    }

    private OperationResult release(Session session, OperationRequest request, Snapshot target, Instant now) {
        if (target == null || target.status() != SnapshotStatus.REJECTED || target.loadedRows() == null) {
            return refuse(session, request, OperationResult.STALE, now);
        }
        Optional<Long> previous = session.active().map(Snapshot::loadedRows);
        if (PlausibilityRules.releaseLimit(countsOf(target), previous, properties.limits().firstLoadMinimum())
                .isPresent()) {
            return refuse(session, request, OperationResult.LIMIT_EXCEEDED, now);
        }
        // tabela intacta: conferida sob a trava pelo histórico das cargas na tabela (session.release, TABLE_REUSED)
        return session.release(request, now);
    }

    private static OperationResult refuse(Session session, OperationRequest request, OperationResult result,
                                          Instant now) {
        session.refuse(request, result, now);
        return result;
    }

    /** Onde o mês volta a andar: do passo que falhou; o recusado é refeito desde o download (só baixa o que mudou). */
    static SnapshotStatus resumeFrom(Snapshot snapshot) {
        if (snapshot.status() != SnapshotStatus.FAILED || snapshot.failureStep() == null) {
            return SnapshotStatus.DISCOVERED;
        }
        return switch (snapshot.failureStep()) {
            case "staging" -> SnapshotStatus.DOWNLOADED;
            case "load" -> SnapshotStatus.STAGED;
            case "validation" -> SnapshotStatus.LOADED;
            case "activation" -> SnapshotStatus.VALIDATED;
            default -> SnapshotStatus.DISCOVERED;
        };
    }

    /** Contagens da carga gravadas no mês (as mesmas da validação). */
    static LoadCounts countsOf(Snapshot snapshot) {
        long rejected = snapshot.stat("establishments_rejected") + snapshot.stat("establishments_duplicate");
        return new LoadCounts(snapshot.stat("establishments_read"), rejected, snapshot.stat("loaded"),
                snapshot.stat("loaded_active"), snapshot.stat("loaded_without_nature"));
    }

    // ------------------------------------------------------------------ download

    private Outcome download(Session session, Snapshot snapshot, Instant deadline) {
        Map<String, RemoteFile> remote = expectedFiles(snapshot.referenceMonth());
        Map<String, FileEntry> entries = entriesByName(session.files(snapshot.id()));
        for (String name : FILES) {
            if (clock.instant().isAfter(deadline)) {
                return Outcome.PAUSED;
            }
            RemoteFile file = remote.get(name);
            String key = key(snapshot.referenceMonth(), name);
            FileEntry entry = entries.get(name);
            if (entry != null && entry.downloaded() && entry.size() == file.size() && entry.etag().equals(file.etag())
                    && archive.find(key).filter(a -> a.size() == file.size() && a.sha256().equals(entry.sha256())
                    && file.etag().equals(a.sourceEtag())).isPresent()) {
                continue;
            }
            session.saveFile(snapshot.id(), new FileEntry(name, file.size(), file.etag(), null, key, false, null));
            ReferenceArchive.ArchivedFile stored;
            try (Download download = source.open(snapshot.referenceMonth(), name)) {
                if (download.size() != file.size() || !file.etag().equals(download.etag())) {
                    throw new StepException(RefreshFailure.SOURCE_CHANGED);
                }
                stored = archive.store(key, download.body(), file.size(), file.etag());
            } catch (IOException e) {
                throw new StepException(RefreshFailure.SOURCE_UNAVAILABLE);
            }
            session.saveFile(snapshot.id(), new FileEntry(name, stored.size(), file.etag(), stored.sha256(), key, true,
                    clock.instant()));
            meterRegistry.counter("companyregistry.download.bytes").increment(stored.size());
        }
        snapshot.reached(SnapshotStatus.DOWNLOADED, clock.instant());
        session.save(snapshot, clock.instant());
        return null;
    }

    // ------------------------------------------------------------------ staging

    private Outcome stage(Session session, Snapshot snapshot) {
        // a Receita pode republicar durante o download: tudo precisa ser da mesma versão (SEG-20261204-47)
        Map<String, RemoteFile> remote = expectedFiles(snapshot.referenceMonth());
        Map<String, FileEntry> entries = entriesByName(session.files(snapshot.id()));
        for (String name : FILES) {
            FileEntry entry = entries.get(name);
            RemoteFile file = remote.get(name);
            if (entry == null || !entry.downloaded() || entry.size() != file.size() || !entry.etag().equals(file.etag())) {
                session.resetFiles(snapshot.id());
                snapshot.backTo(SnapshotStatus.DISCOVERED);
                session.save(snapshot, clock.instant());
                // conta no alarme de falha: ETag que diverge sempre baixaria a base todo dia sem sinal
                meterRegistry.counter("companyregistry.refresh.failures", "step", "staging",
                        "code", RefreshFailure.SOURCE_CHANGED.name()).increment();
                LOG.atWarn().addKeyValue("event", "companyregistry.refresh.source_changed")
                        .addKeyValue("month", snapshot.referenceMonth().toString())
                        .log("Base do CNPJ: a Receita republicou arquivos do mês; o download recomeça");
                return Outcome.SOURCE_CHANGED;
            }
        }
        session.truncateStaging();
        Map<String, Long> stats = new LinkedHashMap<>();
        long monthUncompressed = 0;
        for (String name : COMPANY_FILES) {
            monthUncompressed += readFile(entries.get(name), monthUncompressed, lines -> {
                Counter<CompanyRecord> counter = new Counter<>(lines, ReceitaLayout::company);
                session.copyCompanies(counter);
                counter.addTo(stats, "companies");
                return null;
            });
        }
        Map<SpecialStatus, Long> special = new EnumMap<>(SpecialStatus.class);
        for (String name : ESTABLISHMENT_FILES) {
            monthUncompressed += readFile(entries.get(name), monthUncompressed, lines -> {
                Counter<EstablishmentRecord> counter = new Counter<>(lines, line -> {
                    ReceitaLayout.Parsed<EstablishmentRecord> parsed = ReceitaLayout.establishment(line);
                    if (parsed.accepted() && parsed.record().specialStatus() != null) {
                        special.merge(parsed.record().specialStatus(), 1L, Long::sum);
                    }
                    return parsed;
                });
                session.copyEstablishments(counter);
                counter.addTo(stats, "establishments");
                return null;
            });
        }
        StagingCounts staged = session.stagingCounts();
        stats.forEach(snapshot::recordStat);
        special.forEach((status, count) -> snapshot.recordStat("special_" + status.name().toLowerCase(java.util.Locale.ROOT), count));
        snapshot.recordStat("staged_companies", staged.companies());
        snapshot.recordStat("staged_establishments", staged.establishments());
        snapshot.recordStat("companies_duplicate_bases", staged.duplicateCompanyBases());
        snapshot.recordStat("uncompressed_bytes", monthUncompressed);
        snapshot.reached(SnapshotStatus.STAGED, clock.instant());
        session.save(snapshot, clock.instant());
        return null;
    }

    /** Lê um zip guardado conferindo o hash do manifesto; devolve os bytes descompactados. */
    private long readFile(FileEntry entry, long monthSoFar, Function<ArchiveLines, Void> consumer) {
        CompanyRegistryProperties.Limits limits = properties.limits();
        long remaining = limits.maxMonthUncompressedBytes() - monthSoFar;
        try (InputStream in = archive.open(entry.storageKey());
             ArchiveLines lines = new ArchiveLines(in, Math.min(limits.maxUncompressedBytes(), remaining),
                     limits.maxCompressionRatio())) {
            consumer.apply(lines);
            String sha256 = lines.finish();
            if (!sha256.equals(entry.sha256())) {
                throw new StepException(RefreshFailure.ARCHIVE_MISMATCH);
            }
            return lines.uncompressedBytes();
        } catch (IOException e) {
            throw new StepException(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    // ------------------------------------------------------------------ carga

    private Outcome load(Session session, Snapshot snapshot, Instant deadline) {
        StagingCounts staged = session.stagingCounts();
        if (staged.companies() != snapshot.stat("staged_companies")
                || staged.establishments() != snapshot.stat("staged_establishments")) {
            // staging UNLOGGED esvaziado (queda ou failover do banco): refaz a partir dos arquivos guardados
            snapshot.backTo(SnapshotStatus.DOWNLOADED);
            snapshot.recordStat("target_truncated", 0);
            session.save(snapshot, clock.instant());
            LOG.atWarn().addKeyValue("event", "companyregistry.refresh.staging_lost")
                    .addKeyValue("month", snapshot.referenceMonth().toString())
                    .log("Base do CNPJ: staging vazio depois de reinício do banco; a leitura dos arquivos recomeça");
            return Outcome.STAGING_LOST;
        }
        if (snapshot.stat("target_truncated") == 0) {
            truncateWithRetry(session, snapshot.target());
            snapshot.recordStat("target_truncated", 1);
            snapshot.loadCursor(null);
            session.save(snapshot, clock.instant());
        }
        int start = snapshot.loadCursor() == null ? 0 : PREFIXES.indexOf(snapshot.loadCursor()) + 1;
        for (int i = start; i < PREFIXES.size(); i++) {
            if (clock.instant().isAfter(deadline)) {
                return Outcome.PAUSED;
            }
            String from = PREFIXES.get(i);
            String to = i + 1 < PREFIXES.size() ? PREFIXES.get(i + 1) : null;
            // faixa e progresso na mesma transação (a retomada nunca repete uma faixa gravada)
            session.loadRange(snapshot.id(), snapshot.target(), from, to);
            snapshot.loadCursor(from);
        }
        TargetCounts counts = session.targetCounts(snapshot.target());
        snapshot.loadedRows(counts.loaded());
        snapshot.recordStat("loaded", counts.loaded());
        snapshot.recordStat("loaded_active", counts.active());
        snapshot.recordStat("loaded_without_nature", counts.withoutNature());
        snapshot.recordStat("establishments_duplicate", Math.max(0, snapshot.stat("staged_establishments") - counts.loaded()));
        session.truncateStaging();
        snapshot.reached(SnapshotStatus.LOADED, clock.instant());
        session.save(snapshot, clock.instant());
        return null;
    }

    private void truncateWithRetry(Session session, TargetTable target) {
        for (int attempt = 1; ; attempt++) {
            try {
                session.truncateTarget(target);
                return;
            } catch (DatabaseException e) {
                if (e.failure() != RefreshFailure.LOCK_TIMEOUT || attempt >= TRUNCATE_ATTEMPTS) {
                    throw e;
                }
                try {
                    sleeper.sleep(TRUNCATE_RETRY_WAIT);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    // ------------------------------------------------------------------ validação e troca

    private Outcome validate(Session session, Snapshot snapshot) {
        LoadCounts counts = countsOf(snapshot);
        Optional<Long> previous = session.active().map(Snapshot::loadedRows);
        Optional<PlausibilityRules.Failure> failure = PlausibilityRules.check(counts, previous,
                properties.limits().firstLoadMinimum());
        if (failure.isPresent()) {
            snapshot.rejected(failure.get().name(), clock.instant());
            session.save(snapshot, clock.instant());
            meterRegistry.counter("companyregistry.refresh.failures", "step", "validation",
                    "code", failure.get().name()).increment();
            LOG.atWarn().addKeyValue("event", "companyregistry.refresh.rejected")
                    .addKeyValue("month", snapshot.referenceMonth().toString())
                    .addKeyValue("code", failure.get().name()).addKeyValue("loaded", counts.loaded())
                    .addKeyValue("rejected", counts.rejected()).addKeyValue("securityAlert", true)
                    .log("Base do CNPJ: mês recusado pela validação de plausibilidade; a base anterior continua");
            return Outcome.REJECTED;
        }
        snapshot.reached(SnapshotStatus.VALIDATED, clock.instant());
        session.save(snapshot, clock.instant());
        return null;
    }

    private Outcome activate(Session session, Snapshot snapshot) {
        session.activate(snapshot, clock.instant());
        snapshot.reached(SnapshotStatus.ACTIVE, clock.instant());
        LOG.atInfo().addKeyValue("event", "companyregistry.refresh.activated")
                .addKeyValue("month", snapshot.referenceMonth().toString())
                .addKeyValue("loaded", snapshot.loadedRows()).log("Base do CNPJ: novo mês ativado");
        return null;
    }

    // ------------------------------------------------------------------ apoio

    private Map<String, RemoteFile> expectedFiles(YearMonth month) {
        Map<String, RemoteFile> remote = source.files(month);
        for (String name : FILES) {
            RemoteFile file = remote.get(name);
            if (file == null) {
                throw new StepException(RefreshFailure.FILE_MISSING);
            }
            if (file.size() <= 0 || file.size() > properties.limits().maxFileBytes()) {
                throw new StepException(RefreshFailure.FILE_SIZE);
            }
        }
        return remote;
    }

    private Outcome stepFailed(Session session, Snapshot snapshot, String step, RefreshFailure failure, Exception e) {
        boolean dead = snapshot.failed(step, failure, clock.instant());
        if (dead) {
            safely(session::truncateStaging);
        }
        safely(() -> session.save(snapshot, clock.instant()));
        meterRegistry.counter("companyregistry.refresh.failures", "step", step, "code", failure.name()).increment();
        String sqlState = e instanceof DatabaseException db ? db.sqlState() : null;
        LOG.atError().addKeyValue("event", "companyregistry.refresh.failed").addKeyValue("step", step)
                .addKeyValue("code", failure.name()).addKeyValue("sqlState", sqlState)
                .addKeyValue("exception", e.getClass().getSimpleName())
                .addKeyValue("month", snapshot.referenceMonth().toString())
                .addKeyValue("attempt", snapshot.stepFailures()).addKeyValue("dead", dead)
                .log("Base do CNPJ: passo do job falhou");
        return dead ? Outcome.FAILED : Outcome.STEP_FAILED;
    }

    private void stepDone(Snapshot snapshot, String step, Instant started) {
        Duration duration = Duration.between(started, clock.instant());
        meterRegistry.timer("companyregistry.refresh.duration", "step", step).record(duration);
        LOG.atInfo().addKeyValue("event", "companyregistry.refresh.step").addKeyValue("step", step)
                .addKeyValue("month", snapshot.referenceMonth().toString())
                .addKeyValue("durationMs", duration.toMillis()).addKeyValue("stats", snapshot.stats())
                .log("Base do CNPJ: passo concluído");
    }

    private static void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
            // a falha original já está sendo registrada; a próxima execução retoma pelo estado gravado
        }
    }

    private static RefreshFailure failureOf(Exception e) {
        if (e instanceof StepException step) {
            return step.failure;
        }
        if (e instanceof DatabaseException db) {
            return db.failure();
        }
        if (e instanceof ArchiveLines.LimitException limit) {
            return limit.failure();
        }
        if (e instanceof SourceException source) {
            try {
                return RefreshFailure.valueOf(source.code());
            } catch (IllegalArgumentException ignored) {
                return RefreshFailure.SOURCE_INVALID;
            }
        }
        return RefreshFailure.UNEXPECTED;
    }

    private static String stepOf(SnapshotStatus status) {
        return switch (status) {
            case DISCOVERED -> "download";
            case DOWNLOADED -> "staging";
            case STAGED -> "load";
            case LOADED -> "validation";
            case VALIDATED -> "activation";
            default -> "none";
        };
    }

    static String key(YearMonth month, String name) {
        return month + "/" + name;
    }

    private static Map<String, FileEntry> entriesByName(List<FileEntry> entries) {
        Map<String, FileEntry> map = new LinkedHashMap<>();
        for (FileEntry entry : entries) {
            map.put(entry.name(), entry);
        }
        return map;
    }

    private static List<String> numbered(String prefix) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            names.add(prefix + i + ".zip");
        }
        return List.copyOf(names);
    }

    private static List<String> prefixes() {
        String alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        List<String> list = new ArrayList<>();
        for (char a : alphabet.toCharArray()) {
            for (char b : alphabet.toCharArray()) {
                list.add("" + a + b);
            }
        }
        return List.copyOf(list);
    }

    /** Falha de passo com código fechado. */
    static final class StepException extends RuntimeException {
        private final RefreshFailure failure;

        StepException(RefreshFailure failure) {
            super("Passo da base do CNPJ falhou (" + failure + ")", null, false, false);
            this.failure = failure;
        }
    }

    /**
     * Linhas do zip → registros aceitos, contando lidas e recusadas por motivo (só números). Linha longa demais conta
     * como recusada por coluna.
     */
    private static final class Counter<T> implements Iterator<T> {
        private final ArchiveLines lines;
        private final Function<String, ReceitaLayout.Parsed<T>> parser;
        private final Map<RejectionReason, Long> rejected = new EnumMap<>(RejectionReason.class);
        private long read;
        private T next;
        private boolean done;

        Counter(ArchiveLines lines, Function<String, ReceitaLayout.Parsed<T>> parser) {
            this.lines = lines;
            this.parser = parser;
        }

        @Override
        public boolean hasNext() {
            while (next == null && !done) {
                String line = lines.next();
                if (line == null) {
                    done = true;
                    break;
                }
                read++;
                if (line == ArchiveLines.OVERLONG) {
                    rejected.merge(RejectionReason.COLUMN_COUNT, 1L, Long::sum);
                    continue;
                }
                ReceitaLayout.Parsed<T> parsed = parser.apply(line);
                if (parsed.accepted()) {
                    next = parsed.record();
                } else {
                    rejected.merge(parsed.rejection(), 1L, Long::sum);
                }
            }
            return next != null;
        }

        @Override
        public T next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            T value = next;
            next = null;
            return value;
        }

        void addTo(Map<String, Long> stats, String prefix) {
            // drena o que o consumidor não leu (não deve acontecer; mantém a contagem certa)
            while (hasNext()) {
                next();
            }
            stats.merge(prefix + "_read", read, Long::sum);
            long total = 0;
            for (Map.Entry<RejectionReason, Long> entry : rejected.entrySet()) {
                stats.merge(prefix + "_rejected_" + entry.getKey().name().toLowerCase(java.util.Locale.ROOT), entry.getValue(), Long::sum);
                total += entry.getValue();
            }
            stats.merge(prefix + "_rejected", total, Long::sum);
        }
    }
}
