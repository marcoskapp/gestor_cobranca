package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceArchive;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase;
import br.com.gestorcobranca.companyregistry.domain.model.CompanyRecord;
import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.companyregistry.domain.model.Snapshot;
import br.com.gestorcobranca.companyregistry.domain.model.SnapshotStatus;
import br.com.gestorcobranca.companyregistry.domain.model.TargetTable;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Passos do job com fonte, guarda e banco em memória ({@code companyregistry.md} §6). */
class RegistryRefreshServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T23:20:00Z");
    private static final YearMonth MONTH = YearMonth.of(2026, 11);

    private FakeSource source;
    private FakeArchive archive;
    private FakeDatabase database;
    private SimpleMeterRegistry meters;

    @BeforeEach
    void setUp() {
        source = new FakeSource();
        archive = new FakeArchive();
        database = new FakeDatabase();
        meters = new SimpleMeterRegistry();
    }

    private RegistryRefreshService service(long firstLoadMinimum) {
        CompanyRegistryProperties properties = new CompanyRegistryProperties(null,
                new CompanyRegistryProperties.Source(CompanyRegistryProperties.Provider.FIXTURE, null, null, null, null,
                        null, null, null),
                new CompanyRegistryProperties.Limits(null, null, null, null, firstLoadMinimum),
                new CompanyRegistryProperties.Loader(null, null, "x"));
        return new RegistryRefreshService(source, archive, database, properties, Clock.fixed(NOW, ZoneOffset.UTC), meters,
                d -> { });
    }

    @Test
    void loadsAndActivatesAndThenHasNothingToDo() {
        RegistryRefreshService service = service(1);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.ACTIVATED);
        assertThat(database.activated).hasSize(1);
        assertThat(database.snapshots.get(0).stat("establishments_read")).isEqualTo(10);
        assertThat(database.snapshots.get(0).stat("establishments_rejected")).isZero();
        assertThat(database.stagingTruncations).isGreaterThanOrEqualTo(2);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.UP_TO_DATE);
    }

    @Test
    void implausibleMonthIsRejectedAndNeverRetried() {
        RegistryRefreshService service = service(1_000);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.REJECTED);
        assertThat(database.snapshots.get(0).status()).isEqualTo(SnapshotStatus.REJECTED);
        assertThat(database.snapshots.get(0).failureCode()).isEqualTo("TOO_FEW_ROWS");
        assertThat(database.activated).isEmpty();
        assertThat(meters.counter("companyregistry.refresh.failures", "step", "validation", "code", "TOO_FEW_ROWS")
                .count()).isEqualTo(1);
        // o mesmo mês não volta; só um mês novo da Receita
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.UP_TO_DATE);
    }

    @Test
    void republishedFilesRestartTheDownloadInsteadOfMixingVersions() {
        RegistryRefreshService service = service(1);
        source.changeEtagAfterListings = 1; // a listagem do staging já vê outro ETag
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.SOURCE_CHANGED);
        assertThat(database.snapshots.get(0).status()).isEqualTo(SnapshotStatus.DISCOVERED);
        assertThat(database.files.values()).allMatch(f -> !f.downloaded());
    }

    @Test
    void downloadWhoseEtagDiffersFromTheListingIsRefused() {
        RegistryRefreshService service = service(1);
        source.openEtag = "\"v2\"";
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.STEP_FAILED);
        assertThat(database.snapshots.get(0).failureCode()).isEqualTo(RefreshFailure.SOURCE_CHANGED.name());
        assertThat(archive.stored).isEmpty();
    }

    @Test
    void threeFailuresOfTheSameStepLeaveTheMonthFailedWithAClosedCode() {
        RegistryRefreshService service = service(1);
        source.failOpen = true;
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.STEP_FAILED);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.STEP_FAILED);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.FAILED);
        Snapshot snapshot = database.snapshots.get(0);
        assertThat(snapshot.status()).isEqualTo(SnapshotStatus.FAILED);
        assertThat(snapshot.failureStep()).isEqualTo("download");
        assertThat(snapshot.failureCode()).isEqualTo(RefreshFailure.SOURCE_UNAVAILABLE.name());
    }

    @Test
    void lostStagingGoesBackToReadingTheStoredFiles() {
        RegistryRefreshService service = service(1);
        database.loseStagingOnce = true;
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.STAGING_LOST);
        assertThat(database.snapshots.get(0).status()).isEqualTo(SnapshotStatus.DOWNLOADED);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.ACTIVATED);
    }

    @Test
    void stopsAtTheDeadlineAndResumesFromTheSavedStep() {
        RegistryRefreshService service = service(1);
        assertThat(service.runOnce(NOW.minusSeconds(1))).isEqualTo(RegistryRefreshService.Outcome.PAUSED);
        assertThat(database.snapshots.get(0).status()).isEqualTo(SnapshotStatus.DISCOVERED);
        assertThat(service.runOnce(NOW.plusSeconds(3600))).isEqualTo(RegistryRefreshService.Outcome.ACTIVATED);
    }

    // ------------------------------------------------------------------ dublês

    private static byte[] zip(List<String> lines) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("ARQUIVO"));
            for (String line : lines) {
                zip.write((line + "\n").getBytes(StandardCharsets.ISO_8859_1));
            }
            zip.closeEntry();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }

    private static String establishment(String base, String status) {
        String[] f = new String[30];
        java.util.Arrays.fill(f, "");
        f[0] = base;
        f[1] = "0001";
        f[2] = dv(base + "0001");
        f[5] = status;
        f[6] = "20200101";
        return "\"" + String.join("\";\"", f) + "\"";
    }

    private static String dv(String twelve) {
        int first = digit(twelve);
        return "" + first + digit(twelve + first);
    }

    private static int digit(String base) {
        int sum = 0;
        int weight = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            sum += (base.charAt(i) - '0') * weight;
            weight = weight == 9 ? 2 : weight + 1;
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    private static final class FakeSource implements CompanyRegistrySource {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        int listings;
        int changeEtagAfterListings = -1;
        boolean failOpen;
        String openEtag = "\"v1\"";

        FakeSource() {
            for (int i = 0; i < 10; i++) {
                files.put("Empresas" + i + ".zip", zip(List.of("\"FK00000" + i + "\";\"X\";\"2062\";\"49\";\"0,00\";\"01\";\"\"")));
                List<String> lines = new ArrayList<>();
                lines.add(establishment("FK00000" + i, i % 2 == 0 ? "02" : "08"));
                files.put("Estabelecimentos" + i + ".zip", zip(lines));
            }
        }

        @Override
        public List<YearMonth> releases() {
            return List.of(MONTH, YearMonth.of(2099, 1));
        }

        @Override
        public Map<String, RemoteFile> files(YearMonth month) {
            boolean changed = changeEtagAfterListings >= 0 && listings++ >= changeEtagAfterListings;
            Map<String, RemoteFile> remote = new LinkedHashMap<>();
            files.forEach((name, bytes) -> remote.put(name, new RemoteFile(name, bytes.length, changed ? "\"v2\"" : "\"v1\"")));
            return remote;
        }

        @Override
        public Download open(YearMonth month, String name) {
            if (failOpen) {
                throw new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "fora", null);
            }
            byte[] bytes = files.get(name);
            return new Download(new ByteArrayInputStream(bytes), bytes.length, openEtag);
        }
    }

    private static final class FakeArchive implements ReferenceArchive {
        final Map<String, byte[]> stored = new LinkedHashMap<>();
        final Map<String, ArchivedFile> meta = new LinkedHashMap<>();

        @Override
        public Optional<ArchivedFile> find(String key) {
            return Optional.ofNullable(meta.get(key));
        }

        @Override
        public ArchivedFile store(String key, InputStream content, long expectedSize, String sourceEtag) {
            try {
                byte[] bytes = content.readAllBytes();
                ArchivedFile file = new ArchivedFile(bytes.length,
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), sourceEtag);
                stored.put(key, bytes);
                meta.put(key, file);
                return file;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public InputStream open(String key) {
            return new ByteArrayInputStream(stored.get(key));
        }
    }

    private static final class FakeDatabase implements ReferenceDatabase, ReferenceDatabase.Session {
        final List<Snapshot> snapshots = new ArrayList<>();
        final Map<String, FileEntry> files = new LinkedHashMap<>();
        final List<UUID> activated = new ArrayList<>();
        long stagedCompanies;
        long stagedEstablishments;
        int stagingTruncations;
        boolean loseStagingOnce;

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public <T> Optional<T> inSession(Function<Session, T> work) {
            return Optional.ofNullable(work.apply(this));
        }

        @Override
        public Optional<Snapshot> active() {
            return snapshots.stream().filter(s -> s.status() == SnapshotStatus.ACTIVE).findFirst();
        }

        @Override
        public Optional<Snapshot> inProgress() {
            return snapshots.stream().filter(s -> s.status().inProgress()).findFirst();
        }

        @Override
        public Optional<YearMonth> latestAttemptedMonth() {
            return snapshots.stream().map(Snapshot::referenceMonth).max(YearMonth::compareTo);
        }

        @Override
        public void insert(Snapshot snapshot, Instant now) {
            snapshots.add(snapshot);
        }

        @Override
        public void save(Snapshot snapshot, Instant now) {
            // em memória: o objeto já é o gravado
        }

        @Override
        public List<FileEntry> files(UUID snapshotId) {
            return List.copyOf(files.values());
        }

        @Override
        public void saveFile(UUID snapshotId, FileEntry entry) {
            files.put(entry.name(), entry);
        }

        @Override
        public void resetFiles(UUID snapshotId) {
            files.replaceAll((name, f) -> new FileEntry(name, f.size(), f.etag(), null, f.storageKey(), false, null));
        }

        @Override
        public void truncateStaging() {
            stagingTruncations++;
            stagedCompanies = 0;
            stagedEstablishments = 0;
        }

        @Override
        public long copyCompanies(Iterator<CompanyRecord> records) {
            long n = 0;
            while (records.hasNext()) {
                records.next();
                n++;
            }
            stagedCompanies += n;
            return n;
        }

        @Override
        public long copyEstablishments(Iterator<EstablishmentRecord> records) {
            long n = 0;
            while (records.hasNext()) {
                records.next();
                n++;
            }
            stagedEstablishments += n;
            return n;
        }

        @Override
        public StagingCounts stagingCounts() {
            if (loseStagingOnce && stagedEstablishments > 0 && inProgress().map(s -> s.status() == SnapshotStatus.STAGED).orElse(false)) {
                loseStagingOnce = false;
                stagedCompanies = 0;
                stagedEstablishments = 0;
            }
            return new StagingCounts(stagedCompanies, stagedEstablishments, 0);
        }

        @Override
        public void truncateTarget(TargetTable table) {
        }

        @Override
        public long loadRange(UUID snapshotId, TargetTable table, String from, String to) {
            return 0;
        }

        @Override
        public TargetCounts targetCounts(TargetTable table) {
            return new TargetCounts(stagedEstablishments, stagedEstablishments / 2, 0);
        }

        @Override
        public void activate(Snapshot snapshot, Instant now) {
            activated.add(snapshot.id());
        }
    }
}
