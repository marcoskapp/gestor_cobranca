package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * Evidência anexada a uma contestação (append-only): arquivo no armazenamento de evidências
 * (S3, categoria EVIDENCE) com hash SHA-256 para prova de integridade.
 */
@Entity
@Table(name = "dispute_evidence", schema = "collection")
public class DisputeEvidence extends TenantScopedEntity {

    public static final int MAX_PER_DISPUTE = 20;

    @Column(name = "dispute_id", nullable = false, updatable = false)
    private UUID disputeId;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "file_key", nullable = false, length = 512, updatable = false)
    private String fileKey;

    @Column(name = "file_name", nullable = false, length = 200, updatable = false)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 100, updatable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long size;

    @Column(name = "sha256", nullable = false, length = 64, updatable = false)
    private String sha256;

    /** Resposta do credor que trouxe o documento (nulo = anexado pela assessoria). */
    @Column(name = "creditor_response_id", updatable = false)
    private UUID creditorResponseId;

    /** E-mail do credor que trouxe o documento como anexo (nulo = não veio por e-mail). */
    @Column(name = "mail_reply_id", updatable = false)
    private UUID mailReplyId;

    /**
     * Documento de uma mensagem do credor no portal juntado por uma pessoa da assessoria (fase C2; módulo
     * {@code creditorrequest}): nulo = outra origem.
     */
    @Column(name = "creditor_message_document_id", updatable = false)
    private UUID creditorMessageDocumentId;

    protected DisputeEvidence() {
    }

    /**
     * Documento de mensagem do credor aceito como evidência pelo analista (decisão D5 da fase C2): só com a contestação
     * aberta; o arquivo já é a cópia conferida (tipo e SHA-256) na categoria EVIDENCE.
     */
    public static DisputeEvidence fromCreditorMessage(Dispute dispute, String fileKey, String fileName,
                                                      String contentType, long size, String sha256,
                                                      UUID creditorMessageDocumentId) {
        Guard.require(creditorMessageDocumentId != null, "dispute.evidence_invalid", "Documento de origem obrigatório");
        DisputeEvidence evidence = new DisputeEvidence(dispute, fileKey, fileName, contentType, size, sha256, null, true);
        evidence.creditorMessageDocumentId = creditorMessageDocumentId;
        return evidence;
    }

    public UUID getCreditorMessageDocumentId() {
        return creditorMessageDocumentId;
    }

    public DisputeEvidence(Dispute dispute, String fileKey, String fileName, String contentType, long size,
                           String sha256) {
        this(dispute, fileKey, fileName, contentType, size, sha256, null);
    }

    public DisputeEvidence(Dispute dispute, String fileKey, String fileName, String contentType, long size,
                           String sha256, UUID creditorResponseId) {
        this(dispute, fileKey, fileName, contentType, size, sha256, creditorResponseId, true);
    }

    /**
     * Documento do credor liberado da quarentena: chegou com a contestação aberta (conferido no recebimento) e vira
     * evidência mesmo que a contestação tenha sido resolvida durante a verificação.
     *
     * @param mailReplyId e-mail do credor que trouxe o anexo (nulo = documento enviado pela API)
     */
    public static DisputeEvidence fromQuarantine(Dispute dispute, String fileKey, String fileName, String contentType,
                                                 long size, String sha256, UUID creditorResponseId, UUID mailReplyId) {
        DisputeEvidence evidence = new DisputeEvidence(dispute, fileKey, fileName, contentType, size, sha256,
                creditorResponseId, false);
        evidence.mailReplyId = mailReplyId;
        return evidence;
    }

    private DisputeEvidence(Dispute dispute, String fileKey, String fileName, String contentType, long size,
                            String sha256, UUID creditorResponseId, boolean requireOpen) {
        if (requireOpen) {
            dispute.requireOpenForEvidence();
        }
        Guard.require(fileKey != null && sha256 != null, "dispute.evidence_invalid", "Arquivo de evidência inválido");
        this.disputeId = dispute.getId();
        this.creditorId = dispute.getCreditorId();
        this.fileKey = fileKey;
        this.fileName = fileName == null || fileName.isBlank() ? "evidencia"
                : fileName.length() > 200 ? fileName.substring(0, 200) : fileName;
        this.contentType = contentType;
        this.size = size;
        this.sha256 = sha256;
        this.creditorResponseId = creditorResponseId;
    }

    public UUID getCreditorResponseId() {
        return creditorResponseId;
    }

    public UUID getMailReplyId() {
        return mailReplyId;
    }

    public UUID getDisputeId() {
        return disputeId;
    }

    public UUID getCreditorId() {
        return creditorId;
    }

    public String getFileKey() {
        return fileKey;
    }

    public String getFileName() {
        return fileName;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSize() {
        return size;
    }

    public String getSha256() {
        return sha256;
    }
}
