package br.com.gestorcobranca.negotiation.domain.model.term;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Link de leitura do termo de acordo enviado ao devedor antes do aceite. O token existe só na URL enviada; aqui fica o
 * SHA-256. O PDF (documento mascarado) é gerado na emissão e guardado em {@code fileKey}; o resumo do conteúdo
 * ({@code termDigest}) é o mesmo que o aceite confere — o devedor aceita o termo que recebeu.
 * <p>
 * Um link vale enquanto não vence, não é revogado e não esgota as aberturas; a proposta também precisa continuar
 * aceitável (conferido na abertura). Um novo link da mesma proposta revoga o anterior.
 */
@Entity
@Table(name = "term_reading_link", schema = "negotiation")
public class TermReadingLink extends TenantScopedEntity {

    public static final Set<String> ORIGINS = Set.of("ASSISTANT", "AGENT");
    public static final Set<String> CHANNELS = Set.of("WHATSAPP", "EMAIL", "SMS", "CHAT");
    public static final String REISSUED = "REISSUED";
    public static final String DISPATCH_FAILED = "DISPATCH_FAILED";
    public static final String TERM_CHANGED = "TERM_CHANGED";
    public static final String PROPOSAL_CLOSED = "PROPOSAL_CLOSED";
    public static final String DEBTOR_ANONYMIZED = "DEBTOR_ANONYMIZED";
    private static final Set<String> REASONS = Set.of(REISSUED, DISPATCH_FAILED, TERM_CHANGED, PROPOSAL_CLOSED,
            DEBTOR_ANONYMIZED);

    @Column(name = "proposal_id", nullable = false, updatable = false)
    private UUID proposalId;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "debtor_id", nullable = false, updatable = false)
    private UUID debtorId;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "term_model", nullable = false, updatable = false, length = 60)
    private String termModel;

    @Column(name = "term_template_id", updatable = false)
    private UUID termTemplateId;

    @Column(name = "term_digest", nullable = false, updatable = false, length = 64)
    private String termDigest;

    @Column(name = "file_key", length = 300)
    private String fileKey;

    @Column(name = "file_sha256", length = 64)
    private String fileSha256;

    @Column(name = "origin", nullable = false, updatable = false, length = 20)
    private String origin;

    @Column(name = "issued_by_type", nullable = false, updatable = false, length = 20)
    private String issuedByType;

    @Column(name = "issued_by_id", nullable = false, updatable = false)
    private UUID issuedById;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "channel", length = 20)
    private String channel;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "dispatch_status", length = 20)
    private String dispatchStatus;

    @Column(name = "open_count", nullable = false)
    private int openCount;

    @Column(name = "last_opened_at")
    private Instant lastOpenedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoke_reason", length = 30)
    private String revokeReason;

    protected TermReadingLink() {
    }

    /**
     * @param term origem do termo: modelo ({@code PLATFORM:1}/{@code CREDITOR:n}), id da versão e resumo do conteúdo
     */
    public TermReadingLink(UUID proposalId, UUID creditorId, UUID debtorId, String tokenHash, Term term,
                           String origin, String issuedByType, UUID issuedById, Instant expiresAt) {
        Guard.require(proposalId != null && creditorId != null && debtorId != null, "term_link.subject_required",
                "Proposta, credor e devedor obrigatórios");
        Guard.require(tokenHash != null && tokenHash.matches("[0-9a-f]{64}"), "term_link.token_invalid",
                "Resumo do token inválido");
        Guard.require(term != null && term.model() != null && term.digest() != null
                && term.digest().matches("[0-9a-f]{64}"), "term_link.term_invalid", "Referência do termo inválida");
        Guard.require(ORIGINS.contains(origin), "term_link.origin_invalid", "Origem do link inválida");
        Guard.require(issuedByType != null && issuedById != null, "term_link.issuer_required", "Emissor obrigatório");
        Guard.require(expiresAt != null, "term_link.expiry_required", "Validade obrigatória");
        this.proposalId = proposalId;
        this.creditorId = creditorId;
        this.debtorId = debtorId;
        this.tokenHash = tokenHash;
        this.termModel = term.model();
        this.termTemplateId = term.templateId();
        this.termDigest = term.digest();
        this.origin = origin;
        this.issuedByType = issuedByType;
        this.issuedById = issuedById;
        this.expiresAt = expiresAt;
    }

    /** Arquivo de leitura guardado na emissão. */
    public void attachFile(String key, String sha256) {
        Guard.require(key != null && !key.isBlank() && sha256 != null && sha256.matches("[0-9a-f]{64}"),
                "term_link.file_invalid", "Arquivo do termo inválido");
        this.fileKey = key;
        this.fileSha256 = sha256;
    }

    /** Registra o envio ao devedor (mensagem na conversa). */
    public void dispatched(String channel, UUID messageId, String status, Instant at) {
        Guard.require(CHANNELS.contains(channel), "term_link.channel_invalid", "Canal do envio inválido");
        Guard.require("QUEUED".equals(status) || "SENT".equals(status) || "FAILED".equals(status),
                "term_link.dispatch_invalid", "Situação do envio inválida");
        Guard.require(at != null, "term_link.dispatch_invalid", "Instante do envio obrigatório");
        this.channel = channel;
        this.messageId = messageId;
        this.dispatchStatus = status;
        this.dispatchedAt = this.dispatchedAt == null ? at : this.dispatchedAt;
    }

    /** Atualiza a situação do envio (consumo da situação da mensagem). */
    public void dispatchStatus(String status) {
        if (this.dispatchedAt != null && status != null && !status.equals(this.dispatchStatus)
                && ("SENT".equals(status) || "FAILED".equals(status))) {
            this.dispatchStatus = status;
        }
    }

    public void revoke(String reason, Instant at) {
        Guard.require(REASONS.contains(reason), "term_link.revoke_reason_invalid", "Motivo de revogação inválido");
        if (revokedAt == null) {
            this.revokedAt = at;
            this.revokeReason = reason;
        }
    }

    /** Abertura válida: conta e marca o instante. */
    public void opened(Instant at) {
        this.openCount++;
        this.lastOpenedAt = at;
    }

    /** Arquivo apagado (revogação, vencimento ou anonimização). */
    public void fileDeleted() {
        this.fileKey = null;
    }

    public boolean usableAt(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt) && fileKey != null;
    }

    /** O envio pode ter chegado ao devedor (registrado e sem falha). */
    public boolean delivered() {
        return dispatchedAt != null && !"FAILED".equals(dispatchStatus);
    }

    /** Referência do termo do link. */
    public record Term(String model, UUID templateId, String digest) {
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public UUID getProposalId() {
        return proposalId;
    }

    public UUID getCreditorId() {
        return creditorId;
    }

    public UUID getDebtorId() {
        return debtorId;
    }

    public String getTermModel() {
        return termModel;
    }

    public UUID getTermTemplateId() {
        return termTemplateId;
    }

    public String getTermDigest() {
        return termDigest;
    }

    public String getFileKey() {
        return fileKey;
    }

    public String getFileSha256() {
        return fileSha256;
    }

    public String getOrigin() {
        return origin;
    }

    public String getIssuedByType() {
        return issuedByType;
    }

    public UUID getIssuedById() {
        return issuedById;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getChannel() {
        return channel;
    }

    public UUID getMessageId() {
        return messageId;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public String getDispatchStatus() {
        return dispatchStatus;
    }

    public int getOpenCount() {
        return openCount;
    }

    public Instant getLastOpenedAt() {
        return lastOpenedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevokeReason() {
        return revokeReason;
    }
}
