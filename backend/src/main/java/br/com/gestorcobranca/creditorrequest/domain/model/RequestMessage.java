package br.com.gestorcobranca.creditorrequest.domain.model;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.AuthorType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.MessageKind;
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
import java.util.UUID;

/**
 * Mensagem de uma conversa (imutável; gatilho {@code request_message_guard}): texto do credor ou da assessoria, ou o
 * registro automático do pedido formal enviado pela assessoria. O texto é cifrado e só sai no apagamento — o prazo de
 * retenção {@code CREDITOR_REQUESTS} ou, numa instrução do Portal 3, a anonimização do devedor (decisão 1892 revista: na
 * contestação a anonimização mantém o texto) — e fica nulo, com {@code anonymized_at}. Colunas que não mudam são
 * {@code updatable = false}: o papel da aplicação só pode atualizar as do apagamento.
 */
@Entity
@DynamicUpdate
@Table(name = "request_message", schema = "creditorrequest")
public class RequestMessage extends TenantScopedEntity {

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "sequence_number", nullable = false, updatable = false)
    private int sequenceNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 25, updatable = false)
    private MessageKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "author_type", nullable = false, length = 10, updatable = false)
    private AuthorType authorType;

    @Column(name = "author_id", updatable = false)
    private UUID authorId;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "body_encrypted")
    private String body;

    @Column(name = "anonymized_at")
    private Instant anonymizedAt;

    @Column(name = "formal_request_id", updatable = false)
    private UUID formalRequestId;

    /** Código do registro do sistema (lista fechada, nunca texto livre; V2802). */
    @Column(name = "system_code", length = 60, updatable = false)
    private String systemCode;

    protected RequestMessage() {
    }

    /** Texto do credor ou da assessoria, já normalizado ({@link MessageText#normalize}). */
    public static RequestMessage text(CreditorRequest request, int sequenceNumber, AuthorType author, UUID authorId,
                                      String body) {
        Guard.require(author == AuthorType.CREDITOR || author == AuthorType.USER, "creditor_request.author_invalid",
                "Autor inválido");
        Guard.require(authorId != null, "creditor_request.author_required", "Autor obrigatório");
        RequestMessage m = base(request, sequenceNumber);
        m.kind = MessageKind.TEXT;
        m.authorType = author;
        m.authorId = authorId;
        m.body = MessageText.normalize(body);
        return m;
    }

    /** Registro do pedido formal da assessoria ao credor (sem texto: o pedido está na contestação). */
    public static RequestMessage formalRequest(CreditorRequest request, int sequenceNumber, UUID formalRequestId) {
        Guard.require(formalRequestId != null, "creditor_request.formal_request_required", "Pedido formal obrigatório");
        RequestMessage m = base(request, sequenceNumber);
        m.kind = MessageKind.FORMAL_REQUEST_SENT;
        m.authorType = AuthorType.SYSTEM;
        m.formalRequestId = formalRequestId;
        return m;
    }

    /**
     * Registro do sistema numa instrução (Portal 3): ação aplicada, reclassificação ou mudança de situação, com o código
     * de lista fechada (o credor e a assessoria veem o texto traduzido pela tela).
     */
    public static RequestMessage system(CreditorRequest request, int sequenceNumber, MessageKind kind, String code) {
        Guard.require(kind == MessageKind.ACTION_APPLIED || kind == MessageKind.RECLASSIFIED
                        || kind == MessageKind.SITUATION_CHANGED, "creditor_request.kind_invalid", "Registro inválido");
        Guard.require(code != null && code.matches("[A-Z_]{1,30}(:[A-Z_]{1,29})?"), "creditor_request.code_invalid",
                "Código do registro inválido");
        RequestMessage m = base(request, sequenceNumber);
        m.kind = kind;
        m.authorType = AuthorType.SYSTEM;
        m.systemCode = code;
        return m;
    }

    private static RequestMessage base(CreditorRequest request, int sequenceNumber) {
        RequestMessage m = new RequestMessage();
        m.requestId = request.getId();
        m.creditorId = request.getCreditorId();
        m.sequenceNumber = sequenceNumber;
        return m;
    }

    /** Apagamento (retenção, ou anonimização do devedor numa instrução): o texto sai (uma vez). @return se mudou */
    public boolean eraseText(Instant now) {
        if (anonymizedAt != null || kind != MessageKind.TEXT) {
            return false;
        }
        body = null;
        anonymizedAt = now;
        return true;
    }

    public UUID getRequestId() { return requestId; }
    public UUID getCreditorId() { return creditorId; }
    public int getSequenceNumber() { return sequenceNumber; }
    public MessageKind getKind() { return kind; }
    public AuthorType getAuthorType() { return authorType; }
    public UUID getAuthorId() { return authorId; }
    public String getBody() { return body; }
    public Instant getAnonymizedAt() { return anonymizedAt; }
    public UUID getFormalRequestId() { return formalRequestId; }
    public String getSystemCode() { return systemCode; }
}
