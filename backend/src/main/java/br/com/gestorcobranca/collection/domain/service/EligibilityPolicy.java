package br.com.gestorcobranca.collection.domain.service;

import br.com.gestorcobranca.collection.domain.model.CaseBalance;
import br.com.gestorcobranca.collection.domain.model.CaseStatus;
import br.com.gestorcobranca.collection.domain.model.Eligibility;
import br.com.gestorcobranca.collection.domain.model.EligibilityReason;
import br.com.gestorcobranca.collection.domain.model.InteractionChannel;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Elegibilidade do caso para contato de cobrança (RB02). O caso é elegível quando, ao mesmo
 * tempo:
 * <ol>
 *   <li>está ativo e fora de retenção (não suspenso, não jurídico, sem contestação bloqueante);</li>
 *   <li>a carteira está ativa e na vigência;</li>
 *   <li>há título em aberto não bloqueado por contestação;</li>
 *   <li>o devedor não foi anonimizado;</li>
 *   <li>a empresa devedora não está em recuperação judicial, extrajudicial ou falência (cobrança B2B §7);</li>
 *   <li>não há estorno de pagamento recebido pelo credor em conferência para o par devedor–credor (H07 parte 3);</li>
 *   <li>o credor não suspendeu a cobrança do caso pelo portal (marca própria do caso, Portal 3);</li>
 *   <li>ao menos um canal de contato não está restrito (opt-out, bloqueio) para o devedor e o
 *       credor.</li>
 * </ol>
 * Janela de horário, feriados e limites de frequência <strong>não</strong> entram: são regras
 * do momento do contato, verificadas pelo porteiro de contato (compliance) a cada tentativa.
 */
public final class EligibilityPolicy {

    private EligibilityPolicy() {
    }

    /** Disponibilidade de um canal para o devedor/credor, segundo as restrições de contato. */
    public enum ChannelAvailability { AVAILABLE, RESTRICTED }

    /**
     * @param channels resultado das restrições por canal; vazio quando não avaliado (caso
     *                 encerrado ou já inelegível por outro motivo estrutural)
     */
    /**
     * @param debtorInsolvent processo de insolvência ativo para o devedor (debt)
     * @param reversalHeld    estorno de pagamento recebido pelo credor em conferência para o par (debt, H07 parte 3)
     */
    /**
     * @param creditorHold suspensão pedida pelo credor no portal (marca do caso, Portal 3)
     */
    public record Input(CaseStatus status, boolean portfolioOperable, CaseBalance balance, boolean blockingDisputeOpen,
                        boolean debtorAnonymized, boolean debtorInsolvent,
                        Map<InteractionChannel, ChannelAvailability> channels, boolean reversalHeld,
                        boolean creditorHold) {

        public Input {
            channels = channels == null ? Map.of() : Map.copyOf(channels);
        }

        /** Sem a marca do credor. */
        public Input(CaseStatus status, boolean portfolioOperable, CaseBalance balance, boolean blockingDisputeOpen,
                     boolean debtorAnonymized, boolean debtorInsolvent,
                     Map<InteractionChannel, ChannelAvailability> channels, boolean reversalHeld) {
            this(status, portfolioOperable, balance, blockingDisputeOpen, debtorAnonymized, debtorInsolvent, channels,
                    reversalHeld, false);
        }

        /** Sem retenção por estorno. */
        public Input(CaseStatus status, boolean portfolioOperable, CaseBalance balance, boolean blockingDisputeOpen,
                     boolean debtorAnonymized, boolean debtorInsolvent,
                     Map<InteractionChannel, ChannelAvailability> channels) {
            this(status, portfolioOperable, balance, blockingDisputeOpen, debtorAnonymized, debtorInsolvent, channels,
                    false);
        }
    }

    public static Eligibility evaluate(Input in) {
        if (!in.status().isActive()) {
            return Eligibility.of(EnumSet.of(EligibilityReason.CASE_CLOSED), Set.of());
        }
        EnumSet<EligibilityReason> reasons = EnumSet.noneOf(EligibilityReason.class);
        if (in.status() == CaseStatus.SUSPENDED) {
            reasons.add(EligibilityReason.CASE_SUSPENDED);
        }
        if (in.status() == CaseStatus.LEGAL) {
            reasons.add(EligibilityReason.CASE_LEGAL);
        }
        if (in.status() == CaseStatus.DISPUTED || in.blockingDisputeOpen()) {
            reasons.add(EligibilityReason.DISPUTE_OPEN);
        }
        if (!in.portfolioOperable()) {
            reasons.add(EligibilityReason.PORTFOLIO_NOT_OPERABLE);
        }
        CaseBalance balance = in.balance();
        if (balance.openTitles() == 0) {
            reasons.add(EligibilityReason.NO_OPEN_TITLES);
        } else if (balance.disputedTitles() >= balance.openTitles()) {
            reasons.add(EligibilityReason.TITLES_DISPUTED);
        }
        if (in.debtorAnonymized()) {
            reasons.add(EligibilityReason.DEBTOR_ANONYMIZED);
        }
        if (in.debtorInsolvent()) {
            reasons.add(EligibilityReason.DEBTOR_INSOLVENCY);
        }
        if (in.reversalHeld()) {
            reasons.add(EligibilityReason.PAYMENT_REVERSAL_HOLD);
        }
        if (in.creditorHold()) {
            reasons.add(EligibilityReason.CREDITOR_SUSPENDED);
        }
        EnumSet<InteractionChannel> contactable = EnumSet.noneOf(InteractionChannel.class);
        in.channels().forEach((channel, availability) -> {
            if (availability == ChannelAvailability.AVAILABLE) {
                contactable.add(channel);
            }
        });
        if (!in.channels().isEmpty() && contactable.isEmpty() && !in.debtorAnonymized()) {
            reasons.add(EligibilityReason.CONTACT_RESTRICTED);
        }
        return Eligibility.of(reasons, contactable);
    }
}
