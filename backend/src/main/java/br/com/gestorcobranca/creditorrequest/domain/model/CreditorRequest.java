package br.com.gestorcobranca.creditorrequest.domain.model;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ClosedReason;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Effect;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Stage;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Status;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Theme;
import br.com.gestorcobranca.shared.domain.CreditorSuspension;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import org.hibernate.annotations.DynamicUpdate;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Pedido da pessoa do credor à assessoria num contexto (ADR 0016 e 0018). Na fase C2, a conversa da contestação (uma
 * aberta por contestação; guarda o "aguardando a assessoria" desde a primeira mensagem do credor sem resposta e fecha
 * quando o contexto encerra). No Portal 3, a instrução: tema escolhido (imutável) e tema encaminhado (muda na
 * reclassificação), efeito, protocolo, etapa (recebido → em análise), "Ciente", conclusão ou recusa. A suspensão imediata
 * nasce fechada ({@code IMMEDIATE_APPLIED}) e pendente de "Ciente". O credor vem sempre do contexto.
 */
@Entity
@DynamicUpdate
@Table(name = "request", schema = "creditorrequest")
public class CreditorRequest extends TenantScopedEntity {

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "context_type", nullable = false, length = 20, updatable = false)
    private ContextType contextType;

    @Column(name = "context_id", updatable = false)
    private UUID contextId;

    @Column(name = "context_reference", length = 20, updatable = false)
    private String contextReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "theme", nullable = false, length = 30, updatable = false)
    private Theme theme;

    @Column(name = "debtor_id", updatable = false)
    private UUID debtorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "closed_reason", length = 20)
    private ClosedReason closedReason;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "awaiting_agency_since")
    private Instant awaitingAgencySince;

    @Column(name = "agency_due_on")
    private LocalDate agencyDueOn;

    @Column(name = "awaiting_creditor_since")
    private Instant awaitingCreditorSince;

    @Column(name = "creditor_due_on")
    private LocalDate creditorDueOn;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    @Column(name = "last_sequence", nullable = false)
    private int lastSequence;

    @Column(name = "opened_by", nullable = false, updatable = false)
    private UUID openedBy;

    @Column(name = "protocol", length = 14, updatable = false)
    private String protocol;

    @Enumerated(EnumType.STRING)
    @Column(name = "routed_theme", length = 30)
    private Theme routedTheme;

    @Enumerated(EnumType.STRING)
    @Column(name = "effect", length = 15, updatable = false)
    private Effect effect;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage", length = 15)
    private Stage stage;

    @Column(name = "assignee_user_id")
    private UUID assigneeUserId;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "acknowledged_by")
    private UUID acknowledgedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", length = 30, updatable = false)
    private CreditorSuspension.Reason reasonCode;

    @Column(name = "effect_reference", length = 80)
    private String effectReference;

    @Column(name = "title_id", updatable = false)
    private UUID titleId;

    @Column(name = "case_id", updatable = false)
    private UUID caseId;

    protected CreditorRequest() {
    }

    private CreditorRequest(UUID id) {
        super(id);
    }

    /** Conversa da contestação, aberta pela primeira mensagem (do credor ou da assessoria). */
    public static CreditorRequest forDispute(UUID creditorId, UUID disputeId, String protocol, UUID debtorId,
                                             UUID openedBy, Instant now) {
        Guard.require(creditorId != null && disputeId != null && openedBy != null && now != null && protocol != null
                        && !protocol.isBlank() && protocol.length() <= 20,
                "creditor_request.context_required", "Contexto da conversa obrigatório");
        CreditorRequest r = new CreditorRequest();
        r.creditorId = creditorId;
        r.contextType = ContextType.DISPUTE;
        r.contextId = disputeId;
        r.contextReference = protocol;
        r.theme = Theme.DISPUTE_MESSAGE;
        r.debtorId = debtorId;
        r.status = Status.OPEN;
        r.lastMessageAt = now;
        r.lastSequence = 0;
        r.openedBy = openedBy;
        return r;
    }

    /**
     * Instrução do credor (Portal 3), aguardando a assessoria até o prazo desde a abertura.
     *
     * @param location contexto, credor, devedor, título e caso já conferidos pelo dono
     */
    public static CreditorRequest instruction(Location location, Theme theme, String protocol, UUID openedBy,
                                              Instant now, LocalDate agencyDueOn) {
        Guard.require(location != null && theme != null && theme != Theme.DISPUTE_MESSAGE && openedBy != null
                        && now != null && agencyDueOn != null && protocol != null,
                "creditor_request.context_required", "Contexto do pedido obrigatório");
        Effect effect = effectOf(theme, location.type());
        Guard.require(effect != Effect.IMMEDIATE, "creditor_request.immediate_route",
                "A suspensão do título ou do caso vale na hora: use \"Suspender cobrança\" na ficha do título");
        Guard.require(theme != Theme.DEBTOR_SITUATION
                        || location.type() == ContextType.TITLE || location.type() == ContextType.CASE,
                "creditor_request.location_invalid", "A situação do devedor é informada a partir da ficha do título");
        CreditorRequest r = located(new CreditorRequest(), location, theme, protocol, openedBy, now);
        r.effect = effect;
        r.status = Status.OPEN;
        r.stage = Stage.RECEIVED;
        r.awaitingAgencySince = now;
        r.agencyDueOn = agencyDueOn;
        return r;
    }

    /**
     * Suspensão imediata do título ou do caso pelo credor: nasce fechada como aplicada (o efeito já foi gravado na mesma
     * transação pelo dono) e pendente de "Ciente" do responsável.
     */
    public static CreditorRequest immediate(UUID reservedId, Location location, CreditorSuspension.Reason reason,
                                            String protocol, UUID openedBy, Instant now, String effectReference) {
        Guard.require(reservedId != null && location != null && reason != null && openedBy != null && now != null
                        && protocol != null
                        && (location.type() == ContextType.TITLE || location.type() == ContextType.CASE),
                "creditor_request.context_required", "Suspensão imediata só de título ou caso");
        CreditorRequest r = located(new CreditorRequest(reservedId), location, Theme.SUSPEND, protocol, openedBy, now);
        r.effect = Effect.IMMEDIATE;
        r.reasonCode = reason;
        r.status = Status.CLOSED;
        r.closedReason = ClosedReason.IMMEDIATE_APPLIED;
        r.closedAt = now;
        r.effectReference = effectReference;
        return r;
    }

    private static CreditorRequest located(CreditorRequest r, Location location, Theme theme, String protocol,
                                           UUID openedBy, Instant now) {
        Guard.require(location.creditorId() != null, "creditor_request.context_required", "Credor obrigatório");
        r.creditorId = location.creditorId();
        r.contextType = location.type();
        r.contextId = location.contextId();
        r.theme = theme;
        r.routedTheme = theme;
        r.debtorId = location.debtorId();
        r.titleId = location.titleId();
        r.caseId = location.caseId();
        r.protocol = protocol;
        r.lastMessageAt = now;
        r.lastSequence = 0;
        r.openedBy = openedBy;
        return r;
    }

    /** Efeito do tema na localização (D15/D16): a suspensão é imediata no título ou caso e regra na carteira ou credor. */
    public static Effect effectOf(Theme theme, ContextType location) {
        return switch (theme) {
            case SUSPEND -> location == ContextType.TITLE || location == ContextType.CASE ? Effect.IMMEDIATE
                    : Effect.RULE;
            case RESUME, OTHER -> Effect.OPERATIONAL;
            case INFORMATION, DEBTOR_SITUATION -> Effect.INFORMATION;
            case DISPUTE_MESSAGE -> throw new IllegalArgumentException("A mensagem da contestação não é instrução");
        };
    }

    /**
     * Localização conferida da instrução.
     *
     * @param contextId título, caso ou carteira; nulo no credor todo
     * @param titleId   título de origem (título ou caso); nulo na carteira e no credor
     * @param caseId    caso (no título: o caso ativo, se houver); nulo na carteira e no credor
     */
    public record Location(ContextType type, UUID contextId, UUID creditorId, UUID debtorId, UUID titleId,
                           UUID caseId) {
    }

    /**
     * Mensagem do credor: a conversa passa (ou continua) a aguardar a assessoria; o prazo é o da primeira mensagem sem
     * resposta.
     *
     * @return número da mensagem na conversa
     */
    public int creditorMessage(Instant now, LocalDate agencyDueOn) {
        requireOpen();
        Guard.require(agencyDueOn != null, "creditor_request.due_required", "Prazo da assessoria obrigatório");
        if (awaitingAgencySince == null) {
            awaitingAgencySince = now;
            this.agencyDueOn = agencyDueOn;
        }
        return next(now);
    }

    /**
     * Resposta da assessoria (mensagem ou pedido formal): a conversa deixa de aguardar a assessoria.
     *
     * @return número da mensagem na conversa
     */
    public int agencyAnswer(Instant now) {
        requireOpen();
        awaitingAgencySince = null;
        agencyDueOn = null;
        return next(now);
    }

    /** Mensagem do credor numa instrução aberta: responde à pergunta da assessoria (se havia). @return número */
    public int creditorInstructionMessage(Instant now) {
        requireInstructionOpen();
        awaitingCreditorSince = null;
        creditorDueOn = null;
        return next(now);
    }

    /**
     * Mensagem da assessoria numa instrução aberta; com {@code question}, o pedido passa a aguardar o credor ("Aguardando
     * você") até ele responder. A instrução continua aguardando a conclusão da assessoria. @return número
     */
    public int agencyInstructionMessage(Instant now, boolean question, LocalDate creditorDueOn) {
        requireInstructionOpen();
        if (question) {
            Guard.require(creditorDueOn != null, "creditor_request.due_required", "Prazo do credor obrigatório");
            awaitingCreditorSince = now;
            this.creditorDueOn = creditorDueOn;
        }
        return next(now);
    }

    /** Registro do sistema na conversa (ação aplicada, reclassificação, situação), aberta ou não. @return número */
    public int systemRecord(Instant now) {
        return next(now);
    }

    /** Alguém da assessoria assumiu o pedido ("Em análise"). @return se mudou */
    public boolean take(UUID userId) {
        requireInstructionOpen();
        Guard.require(userId != null, "creditor_request.assignee_required", "Responsável obrigatório");
        if (stage == Stage.IN_ANALYSIS && userId.equals(assigneeUserId)) {
            return false;
        }
        stage = Stage.IN_ANALYSIS;
        assigneeUserId = userId;
        return true;
    }

    /**
     * "Ciente": no registro (tema encaminhado Informação ou Situação do devedor) fecha o pedido; na suspensão imediata
     * (já fechada) só grava quem e quando. Uma vez.
     */
    public void acknowledge(UUID userId, Instant now) {
        Guard.require(userId != null, "creditor_request.assignee_required", "Responsável obrigatório");
        Guard.requireState(acknowledgedAt == null, "creditor_request.already_acknowledged",
                "Alguém já marcou \"Ciente\" neste pedido");
        Guard.requireState(effect == Effect.IMMEDIATE || (isOpen() && isInformationRouted()),
                "creditor_request.not_acknowledgeable", "Este pedido se conclui ou se recusa, não com \"Ciente\"");
        acknowledgedAt = now;
        acknowledgedBy = userId;
        if (isOpen()) {
            close(ClosedReason.ACKNOWLEDGED, now);
        }
    }

    /** Concluído pela assessoria (ação feita ou resposta), com a referência da mudança quando houver. */
    public void complete(String reference, Instant now) {
        requireInstructionOpen();
        Guard.requireState(!isInformationRouted(), "creditor_request.acknowledge_instead",
                "Registro se encerra com \"Ciente\"");
        String ref = reference == null || reference.isBlank() ? null : reference.strip();
        Guard.require(ref == null || ref.length() <= 80, "creditor_request.reference_too_long",
                "Referência da mudança com até 80 caracteres");
        effectReference = ref;
        close(ClosedReason.COMPLETED, now);
    }

    /** Recusado com motivo (o motivo vai como mensagem de texto da assessoria, que o credor vê). */
    public void decline(Instant now) {
        requireDeclinable();
        close(ClosedReason.DECLINED, now);
    }

    /**
     * Só o pedido aberto que pede uma ação se recusa: o registro (tema encaminhado Informação ou Situação do devedor)
     * fecha só com "Ciente" — o credor nunca lê "recusado" numa informação (decisões 1942 e 1961).
     */
    public void requireDeclinable() {
        requireInstructionOpen();
        Guard.requireState(!isInformationRouted(), "creditor_request.acknowledge_instead",
                "Registro (informação ou situação do devedor) se encerra com \"Ciente\"");
    }

    /** Reclassificação pela assessoria, só entre os temas que admitem (nunca imediata, conformidade ou contestação). */
    public Theme reclassify(Theme target) {
        requireInstructionOpen();
        Guard.require(target != null && Theme.RECLASSIFIABLE.contains(target)
                        && Theme.RECLASSIFIABLE.contains(routedTheme),
                "creditor_request.reclassify_invalid",
                "Só é possível reclassificar entre Retomar cobrança, Informação e Outro");
        Guard.require(target != routedTheme, "creditor_request.reclassify_same", "O pedido já está neste tema");
        Theme previous = routedTheme;
        routedTheme = target;
        return previous;
    }

    /** Devedor anonimizado: a instrução aberta fecha (o texto já foi apagado). @return se estava aberta */
    public boolean closeByAnonymization(Instant now) {
        if (status == Status.CLOSED || contextType == ContextType.DISPUTE) {
            return false;
        }
        close(ClosedReason.ANONYMIZED, now);
        return true;
    }

    /** O contexto encerrou: a conversa fica só leitura e sai da pendência. @return se estava aberta */
    public boolean closeByContext(Instant now) {
        if (status == Status.CLOSED) {
            return false;
        }
        close(ClosedReason.CONTEXT_CLOSED, now);
        return true;
    }

    private void close(ClosedReason reason, Instant now) {
        status = Status.CLOSED;
        closedReason = reason;
        closedAt = now;
        stage = null;
        assigneeUserId = null;
        awaitingAgencySince = null;
        agencyDueOn = null;
        awaitingCreditorSince = null;
        creditorDueOn = null;
    }

    private boolean isInformationRouted() {
        return routedTheme == Theme.INFORMATION || routedTheme == Theme.DEBTOR_SITUATION;
    }

    public boolean isOpen() {
        return status == Status.OPEN;
    }

    public boolean isInstruction() {
        return contextType != ContextType.DISPUTE;
    }

    public boolean isAwaitingAgency() {
        return awaitingAgencySince != null;
    }

    public boolean isAwaitingCreditor() {
        return awaitingCreditorSince != null;
    }

    /** Lembrete vencido: hoje já passou do "responde até". */
    public boolean isAgencyOverdue(LocalDate today) {
        return agencyDueOn != null && today.isAfter(agencyDueOn);
    }

    public void requireOpen() {
        Guard.requireState(status == Status.OPEN, "creditor_request.closed",
                "A conversa está encerrada: a contestação já foi resolvida ou retirada");
    }

    private void requireInstructionOpen() {
        Guard.requireState(contextType != ContextType.DISPUTE, "creditor_request.not_instruction",
                "Ação só para instruções do credor");
        Guard.requireState(status == Status.OPEN, "creditor_request.closed", "O pedido já foi encerrado");
    }

    private int next(Instant now) {
        lastSequence++;
        lastMessageAt = now;
        return lastSequence;
    }

    public UUID getCreditorId() { return creditorId; }
    public ContextType getContextType() { return contextType; }
    public UUID getContextId() { return contextId; }
    public String getContextReference() { return contextReference; }
    public Theme getTheme() { return theme; }
    public UUID getDebtorId() { return debtorId; }
    public Status getStatus() { return status; }
    public ClosedReason getClosedReason() { return closedReason; }
    public Instant getClosedAt() { return closedAt; }
    public Instant getAwaitingAgencySince() { return awaitingAgencySince; }
    public LocalDate getAgencyDueOn() { return agencyDueOn; }
    public Instant getAwaitingCreditorSince() { return awaitingCreditorSince; }
    public LocalDate getCreditorDueOn() { return creditorDueOn; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public int getLastSequence() { return lastSequence; }
    public UUID getOpenedBy() { return openedBy; }
    public String getProtocol() { return protocol; }
    public Theme getRoutedTheme() { return routedTheme; }
    public Effect getEffect() { return effect; }
    public Stage getStage() { return stage; }
    public UUID getAssigneeUserId() { return assigneeUserId; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public UUID getAcknowledgedBy() { return acknowledgedBy; }
    public CreditorSuspension.Reason getReasonCode() { return reasonCode; }
    public String getEffectReference() { return effectReference; }
    public UUID getTitleId() { return titleId; }
    public UUID getCaseId() { return caseId; }
}
