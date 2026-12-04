package br.com.gestorcobranca.companyregistry.infrastructure.archive;

import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceArchive;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.shared.storage.StorageProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/** Zips da base do CNPJ no disco (local, sandbox e testes), no mesmo formato de chave do S3. */
@Component
@ConditionalOnProperty(prefix = "app.storage", name = "provider", havingValue = "filesystem")
class FileSystemReferenceArchive implements ReferenceArchive {

    private final Path root;

    FileSystemReferenceArchive(StorageProperties properties) {
        this.root = properties.localRoot() == null ? Path.of("./var/storage") : properties.localRoot();
    }

    @Override
    public Optional<ArchivedFile> find(String key) {
        Path file = resolve(key);
        Path meta = file.resolveSibling(file.getFileName() + ArchiveMeta.SUFFIX);
        try {
            if (!Files.exists(file) || !Files.exists(meta)) {
                return Optional.empty();
            }
            Optional<ArchivedFile> archived = ArchiveMeta.read(Files.readAllBytes(meta));
            return archived.filter(a -> sizeOf(file) == a.size());
        } catch (IOException e) {
            throw S3ReferenceArchive.failure(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    @Override
    public ArchivedFile store(String key, InputStream content, long expectedSize, String sourceEtag) {
        Path file = resolve(key);
        Path temp = null;
        try {
            Files.createDirectories(file.getParent());
            temp = Files.createTempFile(file.getParent(), "download-", ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (OutputStream out = new DigestOutputStream(Files.newOutputStream(temp), digest)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = content.read(buffer)) >= 0) {
                    total += read;
                    if (total > expectedSize) {
                        throw S3ReferenceArchive.failure(RefreshFailure.FILE_SIZE);
                    }
                    out.write(buffer, 0, read);
                }
            }
            if (total != expectedSize) {
                throw S3ReferenceArchive.failure(RefreshFailure.FILE_SIZE);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            temp = null;
            ArchivedFile archived = new ArchivedFile(total, HexFormat.of().formatHex(digest.digest()), sourceEtag);
            Files.write(file.resolveSibling(file.getFileName() + ArchiveMeta.SUFFIX), ArchiveMeta.write(archived));
            return archived;
        } catch (IOException e) {
            throw S3ReferenceArchive.failure(RefreshFailure.SOURCE_UNAVAILABLE);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // arquivo parcial sobra na pasta local; o próximo download o substitui
                }
            }
        }
    }

    @Override
    public InputStream open(String key) {
        try {
            return Files.newInputStream(resolve(key));
        } catch (IOException e) {
            throw S3ReferenceArchive.failure(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    private Path resolve(String key) {
        Path base = root.toAbsolutePath().normalize();
        Path file = base.resolve(ArchiveKeys.full(key)).normalize();
        if (!file.startsWith(base)) {
            throw new IllegalArgumentException("chave fora da pasta");
        }
        return file;
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return -1;
        }
    }
}
