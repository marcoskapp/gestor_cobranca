package br.com.gestorcobranca.companyregistry.infrastructure.archive;

import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceArchive;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.shared.storage.StorageProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Zips da Receita no bucket da aplicação, prefixo {@code reference/companyregistry/} (ADR 0014 §7; decisão 1770):
 * upload multipart em fluxo (uma parte em memória por vez, sem arquivo temporário do tamanho do zip), mesma criptografia
 * da aplicação; expiração em 70 dias pela regra de ciclo de vida do prefixo (Terraform, módulo {@code storage}). Sem
 * {@code DeleteObject}: quem apaga é o ciclo de vida.
 */
@Component
@ConditionalOnProperty(prefix = "app.storage", name = "provider", havingValue = "s3", matchIfMissing = true)
class S3ReferenceArchive implements ReferenceArchive {

    static final int PART_BYTES = 16 * 1024 * 1024;

    private final S3Client s3;
    private final StorageProperties properties;

    S3ReferenceArchive(S3Client s3, StorageProperties properties) {
        this.s3 = s3;
        this.properties = properties;
    }

    @Override
    public Optional<ArchivedFile> find(String key) {
        String full = ArchiveKeys.full(key);
        try {
            ResponseBytes<GetObjectResponse> meta = s3.getObjectAsBytes(GetObjectRequest.builder()
                    .bucket(properties.bucket()).key(full + ArchiveMeta.SUFFIX).build());
            Optional<ArchivedFile> file = ArchiveMeta.read(meta.asByteArray());
            if (file.isEmpty()) {
                return Optional.empty();
            }
            long size = s3.headObject(HeadObjectRequest.builder().bucket(properties.bucket()).key(full).build())
                    .contentLength();
            return size == file.get().size() ? file : Optional.empty();
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw failure(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    @Override
    public ArchivedFile store(String key, InputStream content, long expectedSize, String sourceEtag) {
        String full = ArchiveKeys.full(key);
        MessageDigest digest = sha256();
        CreateMultipartUploadRequest.Builder create = CreateMultipartUploadRequest.builder()
                .bucket(properties.bucket()).key(full).contentType("application/zip");
        encrypt(create);
        String uploadId = s3.createMultipartUpload(create.build()).uploadId();
        try {
            List<CompletedPart> parts = new ArrayList<>();
            byte[] buffer = new byte[PART_BYTES];
            long total = 0;
            int partNumber = 1;
            while (true) {
                int filled = content.readNBytes(buffer, 0, PART_BYTES);
                if (filled == 0) {
                    break;
                }
                total += filled;
                if (total > expectedSize) {
                    throw failure(RefreshFailure.FILE_SIZE);
                }
                digest.update(buffer, 0, filled);
                String etag = s3.uploadPart(UploadPartRequest.builder().bucket(properties.bucket()).key(full)
                                .uploadId(uploadId).partNumber(partNumber).contentLength((long) filled).build(),
                        RequestBody.fromBytes(java.util.Arrays.copyOf(buffer, filled))).eTag();
                parts.add(CompletedPart.builder().partNumber(partNumber).eTag(etag).build());
                partNumber++;
                if (filled < PART_BYTES) {
                    break;
                }
            }
            if (total != expectedSize) {
                throw failure(RefreshFailure.FILE_SIZE);
            }
            s3.completeMultipartUpload(CompleteMultipartUploadRequest.builder().bucket(properties.bucket()).key(full)
                    .uploadId(uploadId).multipartUpload(CompletedMultipartUpload.builder().parts(parts).build()).build());
            ArchivedFile file = new ArchivedFile(total, HexFormat.of().formatHex(digest.digest()), sourceEtag);
            PutObjectRequest.Builder meta = PutObjectRequest.builder().bucket(properties.bucket())
                    .key(full + ArchiveMeta.SUFFIX).contentType("text/plain");
            encrypt(meta);
            s3.putObject(meta.build(), RequestBody.fromBytes(ArchiveMeta.write(file)));
            return file;
        } catch (IOException e) {
            abort(full, uploadId);
            throw failure(RefreshFailure.SOURCE_UNAVAILABLE);
        } catch (RuntimeException e) {
            abort(full, uploadId);
            if (e instanceof ArchiveException) {
                throw e;
            }
            throw failure(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    @Override
    public InputStream open(String key) {
        try {
            return s3.getObject(GetObjectRequest.builder().bucket(properties.bucket()).key(ArchiveKeys.full(key)).build());
        } catch (S3Exception e) {
            throw failure(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    private void encrypt(CreateMultipartUploadRequest.Builder request) {
        if (properties.kmsKeyId() != null && !properties.kmsKeyId().isBlank()) {
            request.serverSideEncryption(ServerSideEncryption.AWS_KMS).ssekmsKeyId(properties.kmsKeyId());
        } else {
            request.serverSideEncryption(ServerSideEncryption.AES256);
        }
    }

    private void encrypt(PutObjectRequest.Builder request) {
        if (properties.kmsKeyId() != null && !properties.kmsKeyId().isBlank()) {
            request.serverSideEncryption(ServerSideEncryption.AWS_KMS).ssekmsKeyId(properties.kmsKeyId());
        } else {
            request.serverSideEncryption(ServerSideEncryption.AES256);
        }
    }

    private void abort(String key, String uploadId) {
        try {
            s3.abortMultipartUpload(AbortMultipartUploadRequest.builder().bucket(properties.bucket()).key(key)
                    .uploadId(uploadId).build());
        } catch (RuntimeException ignored) {
            // a regra de ciclo de vida aborta o multipart incompleto em 1 dia
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static ArchiveException failure(RefreshFailure failure) {
        return new ArchiveException(failure);
    }
}
