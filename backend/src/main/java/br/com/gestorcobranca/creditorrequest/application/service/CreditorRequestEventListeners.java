package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.shared.config.AsyncConfig;
import br.com.gestorcobranca.shared.events.TenantEventListener;
import br.com.gestorcobranca.shared.events.collection.CaseCreditorHoldChanged;
import br.com.gestorcobranca.shared.events.collection.DisputeCreditorRequested;
import br.com.gestorcobranca.shared.events.collection.DisputeStatusChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.shared.events.debt.TitleStatusChanged;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;

/**
 * Consumidores de eventos de integração, idempotentes por evento ({@code shared.consumed_event}). Nomes de consumidor
 * estáveis: renomear faz eventos já consumidos serem reprocessados.
 */
@Component
class CreditorRequestEventListeners extends TenantEventListener {

    /** Situações finais da contestação ({@code DisputeStatus} no collection). */
    private static final Set<String> CLOSED = Set.of("RESOLVED", "WITHDRAWN");

    private final CreditorRequestReactions reactions;

    CreditorRequestEventListeners(CreditorRequestReactions reactions) {
        this.reactions = reactions;
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DisputeStatusChanged event) {
        if (CLOSED.contains(event.status())) {
            handleOnce(event, "creditorrequest.dispute-closed", () -> reactions.disputeClosed(event.disputeId()));
        }
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DisputeCreditorRequested event) {
        handleOnce(event, "creditorrequest.formal-request", () -> reactions.formalRequestSent(event.disputeId(),
                event.creditorId(), event.requestId()));
    }

    /** Título que saiu da suspensão (Portal 3): a retomada de suspensão pedida no portal vira mensagem ao credor. */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(TitleStatusChanged event) {
        if ("SUSPENDED".equals(event.previousStatus()) && !"SUSPENDED".equals(event.newStatus())) {
            handleOnce(event, "creditorrequest.title-resumed", () -> reactions.titleLeftSuspension(event.titleId()));
        }
    }

    /**
     * Marca do credor retirada do caso pela assessoria (Portal 3, decisão 1957): a mensagem ao credor no pedido de
     * origem. A marca posta não pede reação aqui (o pedido nasce com o efeito).
     */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(CaseCreditorHoldChanged event) {
        if (!event.held()) {
            handleOnce(event, "creditorrequest.case-hold-released", () -> reactions.caseHoldReleased(event.caseId()));
        }
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorAnonymized event) {
        handleOnce(event, "creditorrequest.debtor-anonymized", () -> reactions.debtorAnonymized(event.debtorId(), event.eventId()));
    }
}
