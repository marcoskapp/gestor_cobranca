package br.com.gestorcobranca.companyregistry.infrastructure.persistence;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase;
import br.com.gestorcobranca.companyregistry.domain.model.CompanyRecord;
import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;
import br.com.gestorcobranca.companyregistry.domain.model.Snapshot;
import br.com.gestorcobranca.companyregistry.domain.model.SnapshotStatus;
import br.com.gestorcobranca.companyregistry.domain.model.TargetTable;
import org.postgresql.PGConnection;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.Reader;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Function;

/**
 * Escrita da base do CNPJ com o papel {@code app_reference_loader} ({@code companyregistry.md} §5). Sem pool e sem
 * bean {@code DataSource}: uma conexão por execução do job, aberta só enquanto ele segura a trava, com
 * {@code logServerErrorDetail=false} (a mensagem de violação do PostgreSQL traria o CNPJ; SEG-20261204-43). Todo SQL é
 * constante; os nomes das tabelas vêm de {@link TargetTable}; o {@code COPY} recebe só valores tipados.
 */
@Component
class JdbcReferenceDatabase implements ReferenceDatabase {

    /** Trava consultiva de sessão do job (uma execução por vez, além do ShedLock). */
    static final long SESSION_LOCK = 27_000_002L;
    /** Trava consultiva da base (a mesma dos gatilhos de proteção da tabela ativa, V2700). */
    static final long BASE_LOCK = 27_000_001L;

    /** Prazo de leitura do socket (s): acima do {@code statement_timeout} de 30 min do papel do loader. */
    static final int SOCKET_TIMEOUT_SECONDS = 35 * 60;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Long>> STATS = new TypeReference<>() {
    };
    private static final Map<TargetTable, String> TABLES = new EnumMap<>(Map.of(
            TargetTable.A, "companyregistry.establishment_a",
            TargetTable.B, "companyregistry.establishment_b"));

    private static final String SNAPSHOT_COLUMNS = """
            id, reference_month, target_table, status, step_failures, load_cursor, stats, loaded_rows, failure_step,
            failure_code, discovered_at, downloaded_at, staged_at, loaded_at, validated_at, activated_at, retired_at""";

    private final CompanyRegistryProperties.Loader loader;
    private final String defaultUrl;

    JdbcReferenceDatabase(CompanyRegistryProperties properties, @Value("${spring.datasource.url}") String defaultUrl) {
        this.loader = properties.loader();
        this.defaultUrl = defaultUrl;
    }

    @Override
    public boolean configured() {
        return loader.configured();
    }

    @Override
    public <T> Optional<T> inSession(Function<Session, T> work) {
        Properties props = new Properties();
        props.setProperty("user", loader.username());
        props.setProperty("password", loader.password());
        props.setProperty("logServerErrorDetail", "false");
        props.setProperty("ApplicationName", "gestor-cobranca-reference-loader");
        // conexão meio-aberta (queda de rede, failover) não prende a execução nem a trava renovada para sempre (AQ-02):
        // leitura com prazo um pouco acima do statement_timeout do papel (30 min) e keepalive do TCP
        props.setProperty("connectTimeout", "20");
        props.setProperty("socketTimeout", String.valueOf(SOCKET_TIMEOUT_SECONDS));
        props.setProperty("tcpKeepAlive", "true");
        String url = loader.url() == null || loader.url().isBlank() ? defaultUrl : loader.url();
        try (Connection connection = DriverManager.getConnection(url, props)) {
            try (PreparedStatement lock = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
                lock.setLong(1, SESSION_LOCK);
                try (ResultSet rs = lock.executeQuery()) {
                    if (!rs.next() || !rs.getBoolean(1)) {
                        return Optional.empty();
                    }
                }
            }
            connection.setAutoCommit(false);
            return Optional.ofNullable(work.apply(new JdbcSession(connection)));
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    static DatabaseException failure(SQLException e) {
        String state = e.getSQLState();
        RefreshFailure failure = switch (state == null ? "" : state) {
            case "55P03" -> RefreshFailure.LOCK_TIMEOUT;
            case "42501" -> RefreshFailure.ACTIVE_TABLE_PROTECTED;
            default -> RefreshFailure.DATABASE_ERROR;
        };
        // a causa não é repassada: a mensagem do PostgreSQL pode trazer o valor da linha
        return new DatabaseException(failure, state, null);
    }

    /** Operação numa transação curta. */
    @FunctionalInterface
    private interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    private static final class JdbcSession implements Session {

        private final Connection connection;

        JdbcSession(Connection connection) {
            this.connection = connection;
        }

        private <T> T tx(Work<T> work) {
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException e) {
                try {
                    connection.rollback();
                } catch (SQLException ignored) {
                    // conexão perdida: a próxima execução reabre
                }
                throw failure(e);
            } catch (RuntimeException e) {
                // falha na leitura dos arquivos durante o COPY: desfaz e repassa o código fechado de quem lia
                try {
                    connection.rollback();
                } catch (SQLException ignored) {
                    // conexão perdida: a próxima execução reabre
                }
                throw e;
            }
        }

        @Override
        public Optional<Snapshot> active() {
            return querySnapshot("where status = 'ACTIVE'");
        }

        @Override
        public Optional<Snapshot> inProgress() {
            return querySnapshot("where status in ('DISCOVERED', 'DOWNLOADED', 'STAGED', 'LOADED', 'VALIDATED') "
                    + "order by reference_month desc limit 1");
        }

        @Override
        public Optional<YearMonth> latestAttemptedMonth() {
            return tx(c -> {
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery(
                             "select max(reference_month) from companyregistry.snapshot where status <> 'DISCARDED'")) {
                    rs.next();
                    Date value = rs.getDate(1);
                    return value == null ? Optional.<YearMonth>empty() : Optional.of(YearMonth.from(value.toLocalDate()));
                }
            });
        }

        private Optional<Snapshot> querySnapshot(String clause) {
            return tx(c -> {
                try (Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery("select " + SNAPSHOT_COLUMNS
                             + ", discarded_at from companyregistry.snapshot " + clause)) {
                    return rs.next() ? Optional.of(snapshot(rs)) : Optional.<Snapshot>empty();
                }
            });
        }

        @Override
        public void insert(Snapshot snapshot, Instant now) {
            tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("""
                        insert into companyregistry.snapshot (%s, created_at, updated_at)
                        values (?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
                        .formatted(SNAPSHOT_COLUMNS))) {
                    int i = bindSnapshot(ps, snapshot);
                    ps.setTimestamp(i++, Timestamp.from(now));
                    ps.setTimestamp(i, Timestamp.from(now));
                    ps.executeUpdate();
                }
                return null;
            });
        }

        @Override
        public void save(Snapshot snapshot, Instant now) {
            tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("""
                        update companyregistry.snapshot set status = ?, step_failures = ?, load_cursor = ?,
                            stats = cast(? as jsonb), loaded_rows = ?, failure_step = ?, failure_code = ?,
                            downloaded_at = ?, staged_at = ?, loaded_at = ?, validated_at = ?, updated_at = ?
                        where id = ? and status not in ('ACTIVE', 'RETIRED', 'PURGED')""")) {
                    Map<SnapshotStatus, Instant> at = snapshot.reachedAt();
                    ps.setString(1, snapshot.status().name());
                    ps.setInt(2, snapshot.stepFailures());
                    ps.setString(3, snapshot.loadCursor());
                    ps.setString(4, JSON.writeValueAsString(snapshot.stats()));
                    setLong(ps, 5, snapshot.loadedRows());
                    ps.setString(6, snapshot.failureStep());
                    ps.setString(7, snapshot.failureCode());
                    ps.setTimestamp(8, ts(at.get(SnapshotStatus.DOWNLOADED)));
                    ps.setTimestamp(9, ts(at.get(SnapshotStatus.STAGED)));
                    ps.setTimestamp(10, ts(at.get(SnapshotStatus.LOADED)));
                    ps.setTimestamp(11, ts(at.get(SnapshotStatus.VALIDATED)));
                    ps.setTimestamp(12, Timestamp.from(now));
                    ps.setObject(13, snapshot.id());
                    ps.executeUpdate();
                }
                return null;
            });
        }

        @Override
        public List<FileEntry> files(UUID snapshotId) {
            return tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("""
                        select name, size_bytes, source_etag, sha256, storage_key, status, downloaded_at
                        from companyregistry.snapshot_file where snapshot_id = ? order by name""")) {
                    ps.setObject(1, snapshotId);
                    List<FileEntry> entries = new ArrayList<>();
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Timestamp downloadedAt = rs.getTimestamp("downloaded_at");
                            entries.add(new FileEntry(rs.getString("name"), rs.getLong("size_bytes"),
                                    rs.getString("source_etag"), rs.getString("sha256"), rs.getString("storage_key"),
                                    "DOWNLOADED".equals(rs.getString("status")),
                                    downloadedAt == null ? null : downloadedAt.toInstant()));
                        }
                    }
                    return entries;
                }
            });
        }

        @Override
        public void saveFile(UUID snapshotId, FileEntry entry) {
            tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("""
                        insert into companyregistry.snapshot_file
                            (snapshot_id, name, size_bytes, source_etag, sha256, storage_key, status, downloaded_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?)
                        on conflict (snapshot_id, name) do update set size_bytes = excluded.size_bytes,
                            source_etag = excluded.source_etag, sha256 = excluded.sha256,
                            storage_key = excluded.storage_key, status = excluded.status,
                            downloaded_at = excluded.downloaded_at""")) {
                    ps.setObject(1, snapshotId);
                    ps.setString(2, entry.name());
                    ps.setLong(3, entry.size());
                    ps.setString(4, entry.etag());
                    ps.setString(5, entry.sha256());
                    ps.setString(6, entry.storageKey());
                    ps.setString(7, entry.downloaded() ? "DOWNLOADED" : "PENDING");
                    ps.setTimestamp(8, ts(entry.downloadedAt()));
                    ps.executeUpdate();
                }
                return null;
            });
        }

        @Override
        public void resetFiles(UUID snapshotId) {
            tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("""
                        update companyregistry.snapshot_file set status = 'PENDING', sha256 = null, downloaded_at = null
                        where snapshot_id = ?""")) {
                    ps.setObject(1, snapshotId);
                    ps.executeUpdate();
                }
                return null;
            });
        }

        @Override
        public void truncateStaging() {
            tx(c -> {
                try (Statement st = c.createStatement()) {
                    st.execute("set local lock_timeout = '5s'");
                    st.execute("truncate companyregistry.stg_company, companyregistry.stg_establishment");
                }
                return null;
            });
        }

        @Override
        public long copyCompanies(Iterator<CompanyRecord> records) {
            return copy("copy companyregistry.stg_company (cnpj_base, legal_nature) from stdin",
                    new RowReader<>(records, r -> r.cnpjBase() + '\t' + r.legalNature()));
        }

        @Override
        public long copyEstablishments(Iterator<EstablishmentRecord> records) {
            return copy("""
                    copy companyregistry.stg_establishment (cnpj, registration_status, status_date, status_reason,
                        special_status, special_status_date, opened_on, main_cnae) from stdin""",
                    new RowReader<>(records, r -> r.cnpj() + '\t' + r.status().code() + '\t' + text(r.statusDate())
                            + '\t' + text(r.statusReason()) + '\t'
                            + (r.specialStatus() == null ? "\\N" : r.specialStatus().name()) + '\t'
                            + text(r.specialStatusDate()) + '\t' + text(r.openedOn()) + '\t' + text(r.mainCnae())));
        }

        private long copy(String sql, Reader rows) {
            return tx(c -> {
                try {
                    return c.unwrap(PGConnection.class).getCopyAPI().copyIn(sql, rows);
                } catch (IOException e) {
                    throw new SQLException("leitura das linhas interrompida", "58030");
                }
            });
        }

        @Override
        public StagingCounts stagingCounts() {
            return tx(c -> {
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("""
                        select (select count(*) from companyregistry.stg_company),
                               (select count(*) from companyregistry.stg_establishment),
                               (select count(*) from (select 1 from companyregistry.stg_company
                                                      group by cnpj_base having count(*) > 1) d)""")) {
                    rs.next();
                    return new StagingCounts(rs.getLong(1), rs.getLong(2), rs.getLong(3));
                }
            });
        }

        @Override
        public void truncateTarget(TargetTable table) {
            tx(c -> {
                try (Statement st = c.createStatement()) {
                    // SEG-20261204-40: transação curta; sem esperar leituras longas da visão
                    st.execute("set local lock_timeout = '5s'");
                }
                try (PreparedStatement ps = c.prepareStatement("""
                        update companyregistry.snapshot set status = 'PURGED', updated_at = now()
                        where status = 'RETIRED' and target_table = ?""")) {
                    ps.setString(1, table.name());
                    ps.executeUpdate();
                }
                try (Statement st = c.createStatement()) {
                    st.execute("truncate " + TABLES.get(table));
                }
                return null;
            });
        }

        @Override
        public long loadRange(UUID snapshotId, TargetTable table, String from, String to) {
            String bound = to == null ? "" : " and s.cnpj < ?";
            String companyBound = to == null ? "" : " and cnpj_base < ?";
            String sql = """
                    insert into %s (cnpj, registration_status, status_date, status_reason, special_status,
                                    special_status_date, legal_nature, opened_on, main_cnae)
                    select e.cnpj, e.registration_status, e.status_date,
                           case when p.is_natural then null else e.status_reason end,
                           case when p.is_natural then null else e.special_status end,
                           case when p.is_natural then null else e.special_status_date end,
                           c.legal_nature,
                           case when p.is_natural then null else e.opened_on end,
                           case when p.is_natural then null else e.main_cnae end
                    from (select s.*, count(*) over (partition by s.cnpj) as occurrences
                          from companyregistry.stg_establishment s where s.cnpj >= ?%s) e
                    left join (select cnpj_base, case when count(*) = 1 then min(legal_nature) end as legal_nature
                               from companyregistry.stg_company where cnpj_base >= ?%s
                               group by cnpj_base) c on c.cnpj_base = substr(e.cnpj, 1, 8)
                    cross join lateral (select (c.legal_nature is null or c.legal_nature = 2135
                                                or c.legal_nature between 4000 and 4999) as is_natural) p
                    where e.occurrences = 1
                    order by e.cnpj""".formatted(TABLES.get(table), bound, companyBound);
            return tx(c -> {
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    int i = 1;
                    ps.setString(i++, from);
                    if (to != null) {
                        ps.setString(i++, to);
                    }
                    ps.setString(i++, from);
                    if (to != null) {
                        ps.setString(i, to);
                    }
                    long inserted = ps.executeUpdate();
                    try (PreparedStatement cursor = c.prepareStatement("""
                            update companyregistry.snapshot set load_cursor = ?, updated_at = now()
                            where id = ? and status = 'STAGED'""")) {
                        cursor.setString(1, from);
                        cursor.setObject(2, snapshotId);
                        if (cursor.executeUpdate() != 1) {
                            throw new SQLException("mês fora da carga", "55000");
                        }
                    }
                    return inserted;
                }
            });
        }

        @Override
        public TargetCounts targetCounts(TargetTable table) {
            return tx(c -> {
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("""
                        select count(*), count(*) filter (where registration_status = 2),
                               count(*) filter (where legal_nature is null) from %s""".formatted(TABLES.get(table)))) {
                    rs.next();
                    return new TargetCounts(rs.getLong(1), rs.getLong(2), rs.getLong(3));
                }
            });
        }

        @Override
        public void activate(Snapshot snapshot, Instant now) {
            tx(c -> {
                try (PreparedStatement lock = c.prepareStatement("select pg_advisory_xact_lock(?)")) {
                    lock.setLong(1, BASE_LOCK);
                    lock.execute();
                }
                try (PreparedStatement retire = c.prepareStatement("""
                        update companyregistry.snapshot set status = 'RETIRED', retired_at = ?, updated_at = ?
                        where status = 'ACTIVE'""")) {
                    retire.setTimestamp(1, Timestamp.from(now));
                    retire.setTimestamp(2, Timestamp.from(now));
                    retire.executeUpdate();
                }
                try (PreparedStatement activate = c.prepareStatement("""
                        update companyregistry.snapshot set status = 'ACTIVE', activated_at = ?, updated_at = ?,
                            step_failures = 0, failure_step = null, failure_code = null
                        where id = ? and status = 'VALIDATED'""")) {
                    activate.setTimestamp(1, Timestamp.from(now));
                    activate.setTimestamp(2, Timestamp.from(now));
                    activate.setObject(3, snapshot.id());
                    if (activate.executeUpdate() != 1) {
                        throw new SQLException("mês não está validado", "55000");
                    }
                }
                return null;
            });
        }

        @Override
        public Optional<Snapshot> snapshot(UUID id) {
            return tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("select " + SNAPSHOT_COLUMNS
                        + ", discarded_at from companyregistry.snapshot where id = ?")) {
                    ps.setObject(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? Optional.of(snapshot(rs)) : Optional.<Snapshot>empty();
                    }
                }
            });
        }

        @Override
        public List<FileEntry> lastDiscardedFiles(YearMonth month) {
            return tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("""
                        select f.name, f.size_bytes, f.source_etag, f.sha256, f.storage_key, f.status, f.downloaded_at
                        from companyregistry.snapshot_file f
                        where f.snapshot_id = (select s.id from companyregistry.snapshot s
                                                where s.reference_month = ? and s.status = 'DISCARDED'
                                                order by s.discarded_at desc limit 1)
                        order by f.name""")) {
                    ps.setDate(1, Date.valueOf(month.atDay(1)));
                    List<FileEntry> entries = new ArrayList<>();
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Timestamp downloadedAt = rs.getTimestamp("downloaded_at");
                            entries.add(new FileEntry(rs.getString("name"), rs.getLong("size_bytes"),
                                    rs.getString("source_etag"), rs.getString("sha256"), rs.getString("storage_key"),
                                    "DOWNLOADED".equals(rs.getString("status")),
                                    downloadedAt == null ? null : downloadedAt.toInstant()));
                        }
                    }
                    return entries;
                }
            });
        }

        @Override
        public Optional<OperationRequest> pendingRequest() {
            return tx(c -> {
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("""
                        select id, action, snapshot_id, expected_updated_at, requested_by, requested_at, mfa_verified_at,
                               expires_at
                        from companyregistry.operation_request where status = 'PENDING'""")) {
                    return rs.next() ? Optional.of(new OperationRequest((UUID) rs.getObject("id"),
                            OperationAction.valueOf(rs.getString("action")), (UUID) rs.getObject("snapshot_id"),
                            rs.getTimestamp("expected_updated_at").toInstant(), (UUID) rs.getObject("requested_by"),
                            rs.getTimestamp("requested_at").toInstant(), rs.getTimestamp("mfa_verified_at").toInstant(),
                            rs.getTimestamp("expires_at").toInstant())) : Optional.<OperationRequest>empty();
                }
            });
        }

        @Override
        public void refuse(OperationRequest request, OperationResult result, Instant now) {
            tx(c -> {
                finish(c, request, result, now);
                return null;
            });
        }

        @Override
        public OperationResult rollback(OperationRequest request, Instant now) {
            return operation(request, now, c -> {
                SnapshotRef active = lockSnapshot(c, "status = 'ACTIVE'", null);
                if (active == null || !active.id().equals(request.snapshotId())
                        || !active.updatedAt().equals(request.expectedUpdatedAt())) {
                    return OperationResult.STALE;
                }
                SnapshotRef previous = lockSnapshot(c, "status = 'RETIRED' and reference_month < ? "
                        + "order by reference_month desc limit 1", active.month());
                if (previous == null) {
                    return OperationResult.NO_PREVIOUS;
                }
                if (inProgressOn(c, previous.table(), null)) {
                    return OperationResult.IN_PROGRESS;
                }
                if (reusedAfter(c, previous)) {
                    return OperationResult.TABLE_REUSED;
                }
                update(c, """
                        update companyregistry.snapshot set status = 'DISCARDED', discarded_at = ?, updated_at = ?
                        where id = ?""", now, active.id());
                update(c, """
                        update companyregistry.snapshot set status = 'ACTIVE', activated_at = ?, retired_at = null,
                            updated_at = ?
                        where id = ?""", now, previous.id());
                return OperationResult.ROLLED_BACK;
            });
        }

        @Override
        public OperationResult release(OperationRequest request, Instant now) {
            return operation(request, now, c -> {
                SnapshotRef target = lockSnapshot(c, "id = ?", request.snapshotId());
                if (target == null || !"REJECTED".equals(target.status())
                        || !target.updatedAt().equals(request.expectedUpdatedAt())) {
                    return OperationResult.STALE;
                }
                if (newerExists(c, target) || activeNotOlder(c, target)) {
                    return OperationResult.NOT_LATEST;
                }
                if (inProgressOn(c, target.table(), target.id()) || reusedSince(c, target)) {
                    return OperationResult.TABLE_REUSED;
                }
                update(c, """
                        update companyregistry.snapshot set status = 'RETIRED', retired_at = ?, updated_at = ?
                        where status = 'ACTIVE' and id <> ?""", now, target.id());
                update(c, """
                        update companyregistry.snapshot set status = 'ACTIVE', activated_at = ?, updated_at = ?,
                            step_failures = 0, failure_step = null,
                            stats = stats || '{"released": 1}'::jsonb, failure_code = null
                        where id = ?""", now, target.id());
                return OperationResult.RELEASED;
            });
        }

        @Override
        public OperationResult retry(OperationRequest request, SnapshotStatus resumeFrom, Instant now) {
            return operation(request, now, c -> {
                SnapshotRef target = lockSnapshot(c, "id = ?", request.snapshotId());
                if (target == null || !("FAILED".equals(target.status()) || "REJECTED".equals(target.status()))
                        || !target.updatedAt().equals(request.expectedUpdatedAt())) {
                    return OperationResult.STALE;
                }
                if (newerExists(c, target)) {
                    return OperationResult.NOT_LATEST;
                }
                if (inProgressOn(c, null, target.id())) {
                    return OperationResult.IN_PROGRESS;
                }
                // a tabela do mês voltou a ser a ativa (volta ao anterior): refaz na outra; a tabela ou o staging (um
                // só para as duas tabelas) usados por outra carga depois dele, mesmo descartada: refaz desde o
                // download (decisão 1978)
                boolean tableActive = activeOn(c, target.table());
                boolean pastStaging = resumeFrom.compareTo(SnapshotStatus.DOWNLOADED) > 0;
                SnapshotStatus from = pastStaging && (tableActive || reusedSince(c, target) || stagedSince(c, target))
                        ? SnapshotStatus.DISCOVERED : resumeFrom;
                TargetTable table = tableActive ? target.table().other() : target.table();
                try (PreparedStatement ps = c.prepareStatement("""
                        update companyregistry.snapshot set status = ?, target_table = ?, step_failures = 0,
                            failure_step = null, failure_code = null, load_cursor = null,
                            stats = stats || '{"target_truncated": 0}'::jsonb, updated_at = ?
                        where id = ?""")) {
                    ps.setString(1, from.name());
                    ps.setString(2, table.name());
                    ps.setTimestamp(3, Timestamp.from(now));
                    ps.setObject(4, target.id());
                    ps.executeUpdate();
                }
                return OperationResult.RETRY_ARMED;
            });
        }

        /** Mês travado para a operação (estado e versão relidos sob a trava). */
        private record SnapshotRef(UUID id, String status, Instant updatedAt, LocalDate month, TargetTable table) {
        }

        @FunctionalInterface
        private interface Operation {
            OperationResult run(Connection connection) throws SQLException;
        }

        /**
         * Uma operação da plataforma: trava da base, pedido ainda pendente travado, decisão e resultado gravado no
         * pedido — tudo na mesma transação (a mudança e o resultado nunca se separam).
         */
        private OperationResult operation(OperationRequest request, Instant now, Operation operation) {
            return tx(c -> {
                try (Statement st = c.createStatement()) {
                    st.execute("set local lock_timeout = '10s'");
                }
                try (PreparedStatement lock = c.prepareStatement("select pg_advisory_xact_lock(?)")) {
                    lock.setLong(1, BASE_LOCK);
                    lock.execute();
                }
                try (PreparedStatement ps = c.prepareStatement("""
                        select 1 from companyregistry.operation_request where id = ? and status = 'PENDING'
                        for update""")) {
                    ps.setObject(1, request.id());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("pedido já tratado", "55000");
                        }
                    }
                }
                OperationResult result = operation.run(c);
                finish(c, request, result, now);
                return result;
            });
        }

        private static void finish(Connection c, OperationRequest request, OperationResult result, Instant now)
                throws SQLException {
            try (PreparedStatement ps = c.prepareStatement("""
                    update companyregistry.operation_request set status = ?, result_code = ?, applied_at = ?
                    where id = ? and status = 'PENDING'""")) {
                ps.setString(1, result.applied() ? "APPLIED" : "REFUSED");
                ps.setString(2, result.name());
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setObject(4, request.id());
                ps.executeUpdate();
            }
        }

        private static SnapshotRef lockSnapshot(Connection c, String where, Object param) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement("""
                    select id, status, updated_at, reference_month, target_table from companyregistry.snapshot
                    where %s for update""".formatted(where))) {
                if (param instanceof UUID id) {
                    ps.setObject(1, id);
                } else if (param instanceof LocalDate date) {
                    ps.setDate(1, Date.valueOf(date));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? new SnapshotRef((UUID) rs.getObject("id"), rs.getString("status"),
                            rs.getTimestamp("updated_at").toInstant(), rs.getDate("reference_month").toLocalDate(),
                            TargetTable.valueOf(rs.getString("target_table"))) : null;
                }
            }
        }

        /** Há mês não descartado mais recente que o alvo. */
        private static boolean newerExists(Connection c, SnapshotRef target) throws SQLException {
            return exists(c, """
                    select 1 from companyregistry.snapshot
                    where status <> 'DISCARDED' and reference_month > ? and id <> ?""", target.month(), target.id());
        }

        /**
         * Outra carga passou pela tabela do mês depois dele: o carregamento esvazia a tabela de destino, então o mês
         * não está mais inteiro nela (ex.: mês seguinte recusado depois de carregado na tabela do anterior).
         */
        private static boolean reusedAfter(Connection c, SnapshotRef snapshot) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement("""
                    select 1 from companyregistry.snapshot
                    where target_table = ? and id <> ? and reference_month > ? and staged_at is not null""")) {
                ps.setString(1, snapshot.table().name());
                ps.setObject(2, snapshot.id());
                ps.setDate(3, Date.valueOf(snapshot.month()));
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        /**
         * Outra carga, em qualquer estado (inclusive descartada, recusada ou com falha), chegou ao staging na tabela do
         * mês depois dele: staging e carga esvaziam o destino, então o conteúdo já não é o do mês (RC-01).
         */
        private static boolean reusedSince(Connection c, SnapshotRef target) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement("""
                    select 1 from companyregistry.snapshot o
                    join companyregistry.snapshot t on t.id = ?
                    where o.id <> t.id and o.target_table = t.target_table and o.staged_at is not null
                      and (t.staged_at is null or o.staged_at >= t.staged_at)""")) {
                ps.setObject(1, target.id());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        /** Outra carga, de qualquer tabela e em qualquer estado, passou pelo staging (compartilhado) depois do mês. */
        private static boolean stagedSince(Connection c, SnapshotRef target) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement("""
                    select 1 from companyregistry.snapshot o
                    join companyregistry.snapshot t on t.id = ?
                    where o.id <> t.id and o.staged_at is not null
                      and (t.staged_at is null or o.staged_at >= t.staged_at)""")) {
                ps.setObject(1, target.id());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        /** O mês ativo é do mesmo mês ou mais recente que o alvo (liberar seria voltar no tempo). */
        private static boolean activeNotOlder(Connection c, SnapshotRef target) throws SQLException {
            return exists(c, """
                    select 1 from companyregistry.snapshot
                    where status = 'ACTIVE' and reference_month >= ? and id <> ?""", target.month(), target.id());
        }

        /** Mês em andamento (com passo pendente) na tabela dada, ou em qualquer tabela se nula. */
        private static boolean inProgressOn(Connection c, TargetTable table, UUID except) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement("""
                    select 1 from companyregistry.snapshot
                    where status in ('DISCOVERED', 'DOWNLOADED', 'STAGED', 'LOADED', 'VALIDATED')
                      and (cast(? as varchar) is null or target_table = cast(? as varchar))
                      and (cast(? as uuid) is null or id <> cast(? as uuid))""")) {
                String name = table == null ? null : table.name();
                ps.setString(1, name);
                ps.setString(2, name);
                ps.setObject(3, except);
                ps.setObject(4, except);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        private static boolean activeOn(Connection c, TargetTable table) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement(
                    "select 1 from companyregistry.snapshot where status = 'ACTIVE' and target_table = ?")) {
                ps.setString(1, table.name());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        private static boolean exists(Connection c, String sql, LocalDate month, UUID id) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setDate(1, Date.valueOf(month));
                ps.setObject(2, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        private static void update(Connection c, String sql, Instant now, UUID id) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int params = (int) sql.chars().filter(ch -> ch == '?').count();
                for (int i = 1; i < params; i++) {
                    ps.setTimestamp(i, Timestamp.from(now));
                }
                ps.setObject(params, id);
                ps.executeUpdate();
            }
        }

        private static int bindSnapshot(PreparedStatement ps, Snapshot s) throws SQLException {
            Map<SnapshotStatus, Instant> at = s.reachedAt();
            int i = 1;
            ps.setObject(i++, s.id());
            ps.setDate(i++, Date.valueOf(s.referenceMonth().atDay(1)));
            ps.setString(i++, s.target().name());
            ps.setString(i++, s.status().name());
            ps.setInt(i++, s.stepFailures());
            ps.setString(i++, s.loadCursor());
            ps.setString(i++, JSON.writeValueAsString(s.stats()));
            setLong(ps, i++, s.loadedRows());
            ps.setString(i++, s.failureStep());
            ps.setString(i++, s.failureCode());
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.DISCOVERED)));
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.DOWNLOADED)));
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.STAGED)));
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.LOADED)));
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.VALIDATED)));
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.ACTIVE)));
            ps.setTimestamp(i++, ts(at.get(SnapshotStatus.RETIRED)));
            return i;
        }

        private static Snapshot snapshot(ResultSet rs) throws SQLException {
            Map<SnapshotStatus, Instant> at = new EnumMap<>(SnapshotStatus.class);
            put(at, SnapshotStatus.DISCOVERED, rs.getTimestamp("discovered_at"));
            put(at, SnapshotStatus.DOWNLOADED, rs.getTimestamp("downloaded_at"));
            put(at, SnapshotStatus.STAGED, rs.getTimestamp("staged_at"));
            put(at, SnapshotStatus.LOADED, rs.getTimestamp("loaded_at"));
            put(at, SnapshotStatus.VALIDATED, rs.getTimestamp("validated_at"));
            put(at, SnapshotStatus.ACTIVE, rs.getTimestamp("activated_at"));
            put(at, SnapshotStatus.RETIRED, rs.getTimestamp("retired_at"));
            put(at, SnapshotStatus.DISCARDED, rs.getTimestamp("discarded_at"));
            long loaded = rs.getLong("loaded_rows");
            Long loadedRows = rs.wasNull() ? null : loaded;
            return new Snapshot((UUID) rs.getObject("id"), YearMonth.from(rs.getDate("reference_month").toLocalDate()),
                    TargetTable.valueOf(rs.getString("target_table")), SnapshotStatus.valueOf(rs.getString("status")),
                    rs.getInt("step_failures"), rs.getString("load_cursor"),
                    JSON.readValue(rs.getString("stats"), STATS), loadedRows, rs.getString("failure_step"),
                    rs.getString("failure_code"), at);
        }

        private static void put(Map<SnapshotStatus, Instant> at, SnapshotStatus status, Timestamp value) {
            if (value != null) {
                at.put(status, value.toInstant());
            }
        }

        private static void setLong(PreparedStatement ps, int index, Long value) throws SQLException {
            if (value == null) {
                ps.setNull(index, java.sql.Types.BIGINT);
            } else {
                ps.setLong(index, value);
            }
        }

        private static Timestamp ts(Instant instant) {
            return instant == null ? null : Timestamp.from(instant);
        }

        private static String text(LocalDate date) {
            return date == null ? "\\N" : date.toString();
        }

        private static String text(Integer value) {
            return value == null ? "\\N" : value.toString();
        }
    }

    /** Linhas do {@code COPY} em formato texto, geradas sob demanda a partir dos registros já tipados. */
    private static final class RowReader<T> extends Reader {
        private final Iterator<T> records;
        private final Function<T, String> format;
        private String current = "";
        private int offset;

        RowReader(Iterator<T> records, Function<T, String> format) {
            this.records = records;
            this.format = format;
        }

        @Override
        public int read(char[] buffer, int off, int len) {
            if (len == 0) {
                return 0;
            }
            int written = 0;
            while (written < len) {
                if (offset == current.length()) {
                    if (!records.hasNext()) {
                        break;
                    }
                    current = format.apply(records.next()) + '\n';
                    offset = 0;
                }
                int n = Math.min(len - written, current.length() - offset);
                current.getChars(offset, offset + n, buffer, off + written);
                offset += n;
                written += n;
            }
            return written == 0 ? -1 : written;
        }

        @Override
        public void close() {
            // os registros vêm de um iterador; quem abriu o arquivo fecha
        }
    }
}
