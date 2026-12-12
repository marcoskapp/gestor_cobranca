package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.shared.config.AsyncConfig;
import br.com.gestorcobranca.shared.events.TenantEventListener;
import br.com.gestorcobranca.shared.events.communication.MessageStatusChanged;
import br.com.gestorcobranca.shared.events.compliance.ContactPolicyPublished;
import br.com.gestorcobranca.shared.events.compliance.ContactRestrictionChanged;
import br.com.gestorcobranca.shared.events.compliance.VulnerabilityMarkerChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.shared.events.debt.CompanyQualificationAvailabilityChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorContactNoveltyChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorQualificationChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorInsolvencyChanged;
import br.com.gestorcobranca.shared.events.debt.PortfolioLoaded;
import br.com.gestorcobranca.shared.events.debt.TitleStatusChanged;
import br.com.gestorcobranca.shared.events.identity.TenantProvisioned;
import br.com.gestorcobranca.shared.events.incentive.NegotiatorTierChanged;
import br.com.gestorcobranca.shared.events.negotiation.AgreementStatusChanged;
import br.com.gestorcobranca.shared.events.organization.PortfolioStatusChanged;
import br.com.gestorcobranca.shared.events.payment.PaymentConfirmed;
import br.com.gestorcobranca.shared.events.payment.PaymentReversed;
import br.com.gestorcobranca.shared.events.scoring.CaseScoreChanged;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Consumidores dos eventos de integração (linguagem publicada em {@code shared.events}).
 * Idempotentes por evento ({@code shared.consumed_event}); a sincronização de casos é também
 * idempotente pelo estado (sincronizar sem mudança não gera efeito), de modo que a ordem de
 * chegada de eventos do mesmo devedor não importa: cada consumo lê a posição atual dos títulos.
 */
@Component
class CollectionEventListeners extends TenantEventListener {

    private static final java.util.Set<String> NOTICE_STATUSES = java.util.Set.of("SENT", "DELIVERED", "READ", "FAILED");

    private final CollectionReactions reactions;
    private final PromiseService promises;
    private final NegotiatorTierProjection tiers;
    private final DisputeAnonymizer disputeAnonymizer;

    CollectionEventListeners(CollectionReactions reactions, PromiseService promises, NegotiatorTierProjection tiers,
                             DisputeAnonymizer disputeAnonymizer) {
        this.disputeAnonymizer = disputeAnonymizer;
        this.reactions = reactions;
        this.promises = promises;
        this.tiers = tiers;
    }

    /**
     * Só mensagens de saída de usuários com situação final podem ser respostas de contestação ao devedor; as demais
     * nem abrem transação.
     */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(MessageStatusChanged event) {
        if (!"OUTBOUND".equals(event.direction()) || !"USER".equals(event.senderActorType())
                || !NOTICE_STATUSES.contains(event.status())) {
            return;
        }
        handleOnce(event, "collection.dispute-notice-status", () -> reactions.messageStatusChanged(event));
    }

    /**
     * Devedor anonimizado: apaga a nota fiscal das alegações de produto (SEG-20261205-60) e a cópia da situação da
     * empresa nos casos (SEG-20261209-12).
     */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorAnonymized event) {
        handleOnce(event, "collection.debtor-anonymized", () -> {
            disputeAnonymizer.anonymize(event.debtorId(), event.eventId());
            reactions.debtorAnonymized(event.debtorId());
        });
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(TitleStatusChanged event) {
        handleOnce(event, "collection.title-status", () -> reactions.titleStatusChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(PortfolioLoaded event) {
        handleOnce(event, "collection.portfolio-loaded", () -> reactions.portfolioLoaded(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(PortfolioStatusChanged event) {
        handleOnce(event, "collection.portfolio-status", () -> reactions.portfolioStatusChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(ContactRestrictionChanged event) {
        handleOnce(event, "collection.contact-restriction", () -> reactions.contactRestrictionChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(VulnerabilityMarkerChanged event) {
        handleOnce(event, "collection.vulnerability-marker", () -> reactions.vulnerabilityMarkerChanged(event));
    }

    /** Recuperação judicial, extrajudicial ou falência da empresa devedora (cobrança B2B §7). */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorInsolvencyChanged event) {
        handleOnce(event, "collection.debtor-insolvency", () -> reactions.debtorInsolvencyChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorContactNoveltyChanged event) {
        handleOnce(event, "collection.contact-novelty", () -> reactions.contactNoveltyChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorQualificationChanged event) {
        handleOnce(event, "collection.company-qualification", () -> reactions.qualificationChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(CompanyQualificationAvailabilityChanged event) {
        handleOnce(event, "collection.company-qualification-availability",
                () -> reactions.qualificationAvailabilityChanged(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(ContactPolicyPublished event) {
        handleOnce(event, "collection.contact-policy", () -> reactions.contactPolicyPublished(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(PaymentConfirmed event) {
        handleOnce(event, "collection.payment-confirmed", () -> promises.paymentConfirmed(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(PaymentReversed event) {
        handleOnce(event, "collection.payment-reversed", () -> promises.paymentReversed(event));
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(AgreementStatusChanged event) {
        handleOnce(event, "collection.agreement-status", () -> reactions.agreementStatusChanged(event));
    }

    /** Score de propensão (módulo scoring): ordem e critério de faixa das filas. */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(CaseScoreChanged event) {
        handleOnce(event, "collection.case-score", () -> reactions.caseScoreChanged(event));
    }

    /** Nível de desempenho publicado (incentive): projeção usada na distribuição por nível. */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(NegotiatorTierChanged event) {
        handleOnce(event, "collection.negotiator-tier", () -> tiers.record(event));
    }

    /** Catálogo padrão de tabulações na nova assessoria. */
    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(TenantProvisioned event) {
        handleOnce(event, "collection.tenant-provisioned", reactions::tenantProvisioned);
    }
}
