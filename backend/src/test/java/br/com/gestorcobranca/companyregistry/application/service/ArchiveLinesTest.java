package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArchiveLinesTest {

    private static final long GB = 1024L * 1024 * 1024;

    private static byte[] zip(String... entriesAndContents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < entriesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry(entriesAndContents[i]));
                zip.write(entriesAndContents[i + 1].getBytes(StandardCharsets.ISO_8859_1));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static List<String> readAll(ArchiveLines lines) {
        List<String> all = new ArrayList<>();
        for (String line = lines.next(); line != null; line = lines.next()) {
            all.add(line);
        }
        return all;
    }

    @Test
    void readsLatin1LinesAndHashesTheWholeFile() throws Exception {
        byte[] zip = zip("K3241.ESTABELE", "\"A\";\"SÃO\"\n\"B\";\"C\"\r\n\"ultima\"");
        try (ArchiveLines lines = new ArchiveLines(new ByteArrayInputStream(zip), GB, 50)) {
            assertThat(readAll(lines)).containsExactly("\"A\";\"SÃO\"", "\"B\";\"C\"", "\"ultima\"");
            assertThat(lines.finish()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip)));
        }
    }

    @Test
    void overlongLineIsDiscardedWithoutKeepingItInMemory() throws Exception {
        String longLine = "x".repeat(1024 * 1024);
        byte[] zip = zip("f", "\"ok\"\n" + longLine + "\n\"depois\"\n");
        try (ArchiveLines lines = new ArchiveLines(new ByteArrayInputStream(zip), GB, 50_000)) {
            assertThat(readAll(lines)).containsExactly("\"ok\"", ArchiveLines.OVERLONG, "\"depois\"");
        }
    }

    @Test
    void refusesASecondEntryUnsafeNamesAndDirectories() throws Exception {
        byte[] two = zip("a", "\"1\"\n", "b", "\"2\"\n");
        try (ArchiveLines lines = new ArchiveLines(new ByteArrayInputStream(two), GB, 50)) {
            readAll(lines);
            assertThatThrownBy(lines::finish).isInstanceOf(ArchiveLines.LimitException.class)
                    .extracting("failure").isEqualTo(RefreshFailure.ZIP_INVALID);
        }
        for (String name : List.of("../x", "dir/x", "/abs", "pasta/")) {
            byte[] zip = zip(name, "\"1\"\n");
            assertThatThrownBy(() -> new ArchiveLines(new ByteArrayInputStream(zip), GB, 50))
                    .as(name).isInstanceOf(ArchiveLines.LimitException.class);
        }
        assertThatThrownBy(() -> new ArchiveLines(new ByteArrayInputStream(new byte[]{1, 2, 3}), GB, 50))
                .isInstanceOf(ArchiveLines.LimitException.class);
    }

    @Test
    void decompressionBombIsRefusedByTheMeasuredRatio() throws Exception {
        // 64 MB de zeros comprimem para ~64 KB: razão ~1000×, muito acima de 50×
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("bomba"));
            byte[] zeros = new byte[1024 * 1024];
            for (int i = 0; i < 64; i++) {
                zip.write(zeros);
            }
            zip.closeEntry();
        }
        try (ArchiveLines lines = new ArchiveLines(new ByteArrayInputStream(bytes.toByteArray()), GB, 50)) {
            assertThatThrownBy(() -> readAll(lines)).isInstanceOf(ArchiveLines.LimitException.class)
                    .extracting("failure").isEqualTo(RefreshFailure.ZIP_LIMIT);
        }
        // e o teto absoluto descompactado
        byte[] zip = zip("f", "\"linha\"\n".repeat(1000));
        try (ArchiveLines lines = new ArchiveLines(new ByteArrayInputStream(zip), 100, 50_000)) {
            assertThatThrownBy(() -> readAll(lines)).isInstanceOf(ArchiveLines.LimitException.class)
                    .extracting("failure").isEqualTo(RefreshFailure.ZIP_LIMIT);
        }
    }

    @Test
    void corruptedContentFailsTheCrc() throws Exception {
        byte[] zip = zip("f", "\"conteudo com bastante texto para comprimir\"\n".repeat(200));
        zip[60] ^= 0x55;
        try (ArchiveLines lines = new ArchiveLines(new ByteArrayInputStream(zip), GB, 50_000)) {
            assertThatThrownBy(() -> {
                readAll(lines);
                lines.finish();
            }).isInstanceOf(ArchiveLines.LimitException.class);
        }
    }
}
