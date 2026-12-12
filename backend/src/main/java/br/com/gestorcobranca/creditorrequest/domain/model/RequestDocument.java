package br.com.gestorcobranca.creditorrequest.domain.model;

import br.com.gestorcobranca.shared.crypto.EncryptedStringConverter;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import org.hibernate.annotations.DynamicUpdate;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Documento de uma mensagem do credor (fase C2), com quarentena própria: tipo conferido pelo conteúdo na chegada (PDF,
 * PNG ou JPEG), gravado na quarentena e verificado pelo job {@code creditorrequest.document_scan}; limpo (ou com a
 * verificação desligada, {@code NOT_SCANNED}) vai para a categoria {@code CREDITOR_REQUEST_DOCUMENT} — nunca para
 * EVIDENCE: só vira evidência da contestação quando o analista aceita a juntada (D5). Infectado → conteúdo apagado
 * ({@code REJECTED}); verificação esgotada → {@code FAILED}, conteúdo apagado. O nome do arquivo é cifrado; a
 * atualização só grava as colunas alteradas ({@code @DynamicUpdate}): a cifra é aleatória e o gatilho do banco recusa
 * nome regravado.
 */
@Entity
@DynamicUpdate
@Table(name = "request_document", schema = "creditorrequest")
public class RequestDocument extends TenantScopedEntity {

    public static final Set<String> TYPES = Set.of("application/pdf", "image/png", "image/jpeg");

    /**
     * {@code REMOVED}: arquivo apagado pelo prazo de retenção ou pela anonimização do devedor numa instrução (fica só o
     * registro: tipo, tamanho e SHA-256).
     */
    public enum Status { PENDING_SCAN, AVAILABLE, REJECTED, FAILED, REMOVED }

    public enum Verdict { CLEAN, NOT_SCANNED, INFECTED }

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "file_key", length = 512)
    private String fileKey;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "file_name_encrypted")
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 30, updatable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long size;

    @Column(name = "sha256", nullable = false, length = 64, updatable = false)
    private String sha256;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict", length = 15)
    private Verdict verdict;

    @Column(name = "engine", length = 30)
    private String engine;

    @Column(name = "signature", length = 200)
    private String signature;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "scanned_at")
    private Instant scannedAt;

    @Column(name = "attached_evidence_id")
    private UUID attachedEvidenceId;

    @Column(name = "attached_at")
    private Instant attachedAt;

    @Column(name = "attached_by")
    private UUID attachedBy;

    protected RequestDocument() {
    }

    /** Documento na quarentena, aguardando a verificação. */
    public RequestDocument(CreditorRequest request, RequestMessage message, String quarantineKey, String fileName,
                           String contentType, long size, String sha256) {
        Guard.require(TYPES.contains(contentType), "creditor_request.document_type_invalid",
                "Documento deve ser PDF, PNG ou JPEG");
        Guard.require(size > 0 && sha256 != null && quarantineKey != null, "creditor_request.document_invalid",
                "Documento inválido");
        this.requestId = request.getId();
        this.messageId = message.getId();
        this.creditorId = request.getCreditorId();
        this.fileKey = quarantineKey;
        this.fileName = displayName(fileName);
        this.contentType = contentType;
        this.size = size;
        this.sha256 = sha256;
        this.status = Status.PENDING_SCAN;
    }

    /**
     * Nome exibido: só o último segmento do caminho, sem caracteres de controle nem de direção do texto (bidi), até 255
     * caracteres; vazio → "documento". O nome nunca vai para a chave do armazenamento.
     */
    static String displayName(String fileName) {
        String name = fileName == null ? "" : fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1)
                .replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069\\u200E\\u200F]", "").strip();
        if (name.isEmpty()) {
            return "documento";
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    public void attempt() {
        attempts++;
    }

    /** Liberado (limpo ou sem verificação): passa a apontar para o arquivo em {@code CREDITOR_REQUEST_DOCUMENT}. */
    public void release(Verdict result, String engineName, String releasedKey, Instant now) {
        requirePending();
        Guard.require(result == Verdict.CLEAN || result == Verdict.NOT_SCANNED, "creditor_request.verdict_invalid",
                "Veredito inválido");
        this.verdict = result;
        this.engine = engineName;
        this.fileKey = releasedKey;
        this.status = Status.AVAILABLE;
        this.scannedAt = now;
    }

    /** Malware: o chamador apaga o conteúdo da quarentena. @return a chave a apagar */
    public String infected(String engineName, String threat, Instant now) {
        requirePending();
        String key = fileKey;
        this.verdict = Verdict.INFECTED;
        this.engine = engineName;
        this.signature = threat == null ? null : threat.length() > 200 ? threat.substring(0, 200) : threat;
        this.fileKey = null;
        this.status = Status.REJECTED;
        this.scannedAt = now;
        return key;
    }

    /** Verificador indisponível em todas as tentativas: nunca liberado sem veredito. @return a chave a apagar */
    public String failed(Instant now) {
        if (status != Status.PENDING_SCAN) {
            return null;
        }
        String key = fileKey;
        this.fileKey = null;
        this.status = Status.FAILED;
        this.scannedAt = now;
        return key;
    }

    /**
     * Apagamento (retenção, ou anonimização do devedor numa instrução): arquivo apagado pelo chamador e nome fora; vale
     * também para a cópia do documento já juntado (a evidência é do collection). @return a chave a apagar (ou nula)
     */
    public String remove(Instant now) {
        String key = fileKey;
        this.fileKey = null;
        this.fileName = null;
        this.status = Status.REMOVED;
        this.scannedAt = scannedAt == null ? now : scannedAt;
        return key;
    }

    /**
     * Anonimização do devedor na conversa da contestação (decisão 1892 revista): o documento fica, em qualquer situação,
     * e só o nome original sai (pode trazer nome ou CPF; a tela e o download passam a usar o nome neutro).
     * @return se mudou
     */
    public boolean forgetName() {
        if (fileName == null) {
            return false;
        }
        fileName = null;
        return true;
    }

    /** Juntada aceita pelo analista (uma vez; o documento precisa estar disponível). */
    public void attach(UUID evidenceId, UUID by, Instant now) {
        Guard.requireState(status == Status.AVAILABLE, "creditor_request.document_unavailable",
                "O documento ainda não está disponível (em verificação ou recusado)");
        Guard.requireState(attachedEvidenceId == null, "creditor_request.document_attached",
                "O documento já foi juntado");
        Guard.require(evidenceId != null && by != null, "creditor_request.attach_invalid", "Juntada inválida");
        this.attachedEvidenceId = evidenceId;
        this.attachedBy = by;
        this.attachedAt = now;
    }

    public boolean isPending() {
        return status == Status.PENDING_SCAN;
    }

    public boolean isAvailable() {
        return status == Status.AVAILABLE;
    }

    private void requirePending() {
        Guard.requireState(status == Status.PENDING_SCAN, "creditor_request.document_not_pending",
                "Documento já verificado");
    }

    public UUID getRequestId() { return requestId; }
    public UUID getMessageId() { return messageId; }
    public UUID getCreditorId() { return creditorId; }
    public String getFileKey() { return fileKey; }
    public String getFileName() { return fileName; }
    public String getContentType() { return contentType; }
    public long getSize() { return size; }
    public String getSha256() { return sha256; }
    public Status getStatus() { return status; }
    public Verdict getVerdict() { return verdict; }
    public String getEngine() { return engine; }
    public String getSignature() { return signature; }
    public int getAttempts() { return attempts; }
    public Instant getScannedAt() { return scannedAt; }
    public UUID getAttachedEvidenceId() { return attachedEvidenceId; }
    public Instant getAttachedAt() { return attachedAt; }
    public UUID getAttachedBy() { return attachedBy; }
}
