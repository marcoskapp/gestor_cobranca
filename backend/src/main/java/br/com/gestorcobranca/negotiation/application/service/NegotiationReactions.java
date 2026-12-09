package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.shared.config.AsyncConfig;
import br.com.gestorcobranca.shared.events.TenantEventListener;
import br.com.gestorcobranca.shared.events.communication.MessageStatusChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.shared.events.payment.PaymentConfirmed;
import br.com.gestorcobranca.shared.events.payment.PaymentReversed;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;

/**
 * Consumidores de eventos de acordos (idempotentes por {@code shared.consumed_event} e pelo registro
 * único por acordo e pagamento). Ficam em {@code application.service} para usar os serviços
 * internos do módulo sem expô-los como casos de uso.
 */
@Component
class NegotiationReactions extends TenantEventListener {

    private static final Set<String> TERM_LINK_SENDERS = Set.of("USER", "ASSISTANT");
    private static final Set<String> TERM_LINK_STATUSES = Set.of("SENT", "DELIVERED", "READ", "FAILED");


    private final AgreementPaymentService payments;
    private final NegotiationAnonymizer anonymizer;
    private final TermLinkMaintenance termLinks;

    NegotiationReactions(AgreementPaymentService payments, NegotiationAnonymizer anonymizer,
                         TermLinkMaintenance termLinks) {
        this.payments = payments;
        this.anonymizer = anonymizer;
        this.termLinks = termLinks;
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(PaymentConfirmed event) {
        handleOnce(event, "negotiation.payment-confirmed", () -> payments.paymentConfirmed(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(PaymentReversed event) {
        handleOnce(event, "negotiation.payment-reversed", () -> payments.paymentReversed(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorAnonymized event) {
        handleOnce(event, "negotiation.debtor-anonymized", () -> anonymizer.anonymize(event.debtorId()));
    }

    /**
     * Situação da mensagem que levou o link de leitura do termo. Só mensagens enviadas por usuário (atendente) ou pelo
     * assistente — os únicos autores do link —, com resultado final: campanhas e réguas nem abrem transação.
     */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(MessageStatusChanged event) {
        if (!"OUTBOUND".equals(event.direction()) || event.campaignExecutionId() != null
                || event.senderActorType() == null || !TERM_LINK_SENDERS.contains(event.senderActorType())
                || event.status() == null || !TERM_LINK_STATUSES.contains(event.status())) {
            return;
        }
        handleOnce(event, "negotiation.term-link-message",
                () -> termLinks.messageStatus(event.messageId(), event.status()));
    }
}
