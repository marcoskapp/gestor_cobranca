package br.com.gestorcobranca.portal.domain.model;

import br.com.gestorcobranca.shared.crypto.EncryptedStringConverter;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.Locale;

/**
 * Pedido do devedor que foge do portal (falar com atendente, contestação, nenhuma condição cabe).
 * Encaminhado à fila humana do communication: uma mensagem de confirmação abre/reutiliza a conversa
 * do devedor e um {@code HandoffRequested} a transfere para a fila com o motivo e um resumo sem dados
 * pessoais. A observação livre do devedor fica só aqui, criptografada.
 */
@Entity
@Table(name = "service_request", schema = "portal")
public class ServiceRequest extends TenantScopedEntity {

    public static final int MAX_NOTE = 500;

    @Column(name = "configuration_id", nullable = false, updatable = false)
    private UUID configurationId;

    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "portfolio_id", updatable = false)
    private UUID portfolioId;

    @Column(name = "debtor_id", nullable = false, updatable = false)
    private UUID debtorId;

    @Column(name = "protocol", nullable = false, length = 20, updatable = false)
    private String protocol;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 20, updatable = false)
    private ServiceRequestReason reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_channel", nullable = false, length = 20, updatable = false)
    private PortalChannel preferredChannel;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "note_encrypted", columnDefinition = "text")
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private ServiceRequestStatus status;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "failure_code", length = 60)
    private String failureCode;

    @Column(name = "forwarded_at")
    private Instant forwardedAt;

    /**
     * Motivo da contestação escolhido pelo devedor (só {@code DISPUTE}). O registro no collection fica em
     * {@link ServiceRequestDispute} (linha própria: o job da contestação e o do atendimento não disputam esta).
     */
    @Column(name = "dispute_type", length = 20, updatable = false)
    private String disputeType;

    /**
     * Contestação de produto ou serviço (decisão 1851): dados estruturados informados pelo devedor. O relato livre é a
     * observação ({@link #note}). A nota fiscal é apagada na anonimização.
     */
    /** Cifrada (identifica a compra; o devedor pode digitar dado pessoal aqui). */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "product_invoice_encrypted", length = 512)
    private String productInvoice;

    @Column(name = "product_received_on", updatable = false)
    private LocalDate productReceivedOn;

    @Column(name = "product_request", length = 20, updatable = false)
    private String productRequest;

    @Column(name = "product_amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal productAmount;

    protected ServiceRequest() {
    }

    public ServiceRequest(UUID configurationId, UUID sessionId, UUID creditorId, UUID portfolioId, UUID debtorId,
                          String protocol, ServiceRequestReason reason, PortalChannel preferredChannel, String note) {
        this.configurationId = configurationId;
        this.sessionId = sessionId;
        this.creditorId = creditorId;
        this.portfolioId = portfolioId;
        this.debtorId = Guard.requireNonNull(debtorId, "portal.debtor_required", "Devedor obrigatório");
        this.protocol = protocol;
        this.reason = Guard.requireNonNull(reason, "portal.request_reason_required", "Motivo obrigatório");
        this.preferredChannel = Guard.requireNonNull(preferredChannel, "portal.channel_required", "Canal obrigatório");
        String trimmed = note == null || note.isBlank() ? null : note.strip();
        Guard.require(trimmed == null || trimmed.length() <= MAX_NOTE, "portal.request_note_too_long",
                "Mensagem até " + MAX_NOTE + " caracteres");
        Guard.require(reason != ServiceRequestReason.OTHER || trimmed != null, "portal.request_note_required",
                "Conte em poucas palavras o que você precisa");
        this.note = trimmed;
        this.status = ServiceRequestStatus.OPEN;
    }

    /** Contestação: motivo escolhido no portal (nulo = OTHER). */
    public void disputeOf(String type) {
        Guard.requireState(reason == ServiceRequestReason.DISPUTE, "portal.request_not_dispute",
                "Pedido não é contestação");
        Guard.require(type == null || DISPUTE_TYPES.contains(type), "portal.dispute_type_invalid",
                "Motivo da contestação inválido");
        this.disputeType = type == null ? "OTHER" : type;
    }

    /** Motivos que o devedor escolhe no portal (mesmos códigos do collection). */
    public static final Set<String> DISPUTE_TYPES = Set.of("NOT_RECOGNIZED", "ALREADY_PAID",
            "WRONG_AMOUNT", "PRODUCT_OR_SERVICE", "OTHER");

    public static final String PRODUCT_TYPE = "PRODUCT_OR_SERVICE";
    public static final int PRODUCT_INVOICE_MAX = 60;
    /** O que o devedor pede (mesmos códigos do collection). */
    public static final Set<String> PRODUCT_REQUESTS = Set.of("RETURN", "EXCHANGE", "REPAIR",
            "DISCOUNT");
    private static final java.util.regex.Pattern INVOICE = java.util.regex.Pattern.compile(
            "[A-Za-z0-9./ -]{1," + PRODUCT_INVOICE_MAX + "}");

    /**
     * Dados da contestação de produto ou serviço (antes de gravar). O que o devedor pede é obrigatório nesse motivo;
     * em outro motivo, qualquer dado do produto é recusado (nunca ignorado).
     *
     * @param today hoje, no fuso do negócio (a data do recebimento não pode ser futura nem ter mais de 5 anos)
     */
    public void productClaim(String invoice, LocalDate receivedOn, String request,
                             BigDecimal amount, LocalDate today) {
        boolean any = (invoice != null && !invoice.isBlank()) || receivedOn != null
                || (request != null && !request.isBlank()) || amount != null;
        if (!PRODUCT_TYPE.equals(disputeType)) {
            Guard.require(!any, "portal.product_claim_wrong_type", "Dados do produto só no motivo de produto ou serviço");
            return;
        }
        String code = request == null ? null : request.strip().toUpperCase(Locale.ROOT);
        Guard.require(code != null && PRODUCT_REQUESTS.contains(code), "portal.product_request_required",
                "Conte o que você quer: devolver, trocar, consertar ou abatimento");
        String inv = invoice == null || invoice.isBlank() ? null : invoice.strip();
        Guard.require(inv == null || INVOICE.matcher(inv).matches(), "portal.product_invoice_invalid",
                "Nota fiscal: até " + PRODUCT_INVOICE_MAX + " caracteres (letras, números, ponto, barra e hífen)");
        Guard.require(receivedOn == null || !receivedOn.isAfter(today), "portal.product_received_future",
                "A data do recebimento não pode ser futura");
        Guard.require(receivedOn == null || !receivedOn.isBefore(today.minusYears(5)), "portal.product_received_too_old",
                "Data do recebimento até 5 anos atrás");
        Guard.require(amount == null || (amount.signum() > 0 && amount.stripTrailingZeros().scale() <= 2
                        && amount.compareTo(new BigDecimal("9999999999999")) < 0),
                "portal.product_amount_invalid", "Valor maior que zero, com até 2 casas decimais");
        this.productInvoice = inv;
        this.productReceivedOn = receivedOn;
        this.productRequest = code;
        this.productAmount = amount;
    }

    public String getProductInvoice() { return productInvoice; }
    public LocalDate getProductReceivedOn() { return productReceivedOn; }
    public String getProductRequest() { return productRequest; }
    public BigDecimal getProductAmount() { return productAmount; }


    public void forwarded(UUID conversationId, UUID messageId, Instant now) {
        this.status = ServiceRequestStatus.FORWARDED;
        this.conversationId = conversationId;
        this.messageId = messageId;
        this.failureCode = null;
        this.forwardedAt = now;
    }

    public void undelivered(String failureCode, Instant now) {
        this.status = ServiceRequestStatus.UNDELIVERED;
        this.failureCode = failureCode == null ? null : failureCode.length() > 60 ? failureCode.substring(0, 60) : failureCode;
        this.forwardedAt = now;
    }

    /** LGPD: a observação livre do devedor é apagada na anonimização. */
    public void anonymize() {
        this.note = null;
        this.productInvoice = null;
    }

    public UUID getConfigurationId() { return configurationId; }
    public UUID getSessionId() { return sessionId; }
    public UUID getCreditorId() { return creditorId; }
    public UUID getPortfolioId() { return portfolioId; }
    public UUID getDebtorId() { return debtorId; }
    public String getProtocol() { return protocol; }
    public ServiceRequestReason getReason() { return reason; }
    public PortalChannel getPreferredChannel() { return preferredChannel; }
    public String getNote() { return note; }
    public boolean hasNote() { return note != null; }
    public ServiceRequestStatus getStatus() { return status; }
    public UUID getConversationId() { return conversationId; }
    public UUID getMessageId() { return messageId; }
    public String getFailureCode() { return failureCode; }
    public Instant getForwardedAt() { return forwardedAt; }
    public String getDisputeType() { return disputeType; }
}
