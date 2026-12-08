package br.com.gestorcobranca.collection.domain.service;

import br.com.gestorcobranca.collection.domain.model.CaseStatus;
import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.model.EligibilityReason;

import java.util.EnumSet;
import java.util.Set;

/**
 * Retenção do caso como o portal do credor pode vê-la (Portal 2, ADR 0017; D13): uma lista fechada, sem o motivo
 * interno. Calculada aqui, no dono do caso, para que o credor nunca receba os motivos de inelegibilidade:
 * <ol>
 *   <li>{@code LEGAL}: caso no jurídico;</li>
 *   <li>{@code CONFORMITY}: caso sem contato por restrição de contato (inclusive falecimento), insolvência da empresa,
 *       estorno em conferência ou dados do devedor eliminados — "Cobrança suspensa por conformidade", sem motivo
 *       (LGPD art. 11, decisão 7);</li>
 *   <li>{@code CREDITOR_REQUEST}: o credor suspendeu a cobrança do caso pelo portal (marca própria do caso, Portal 3) —
 *       "Suspenso a seu pedido";</li>
 *   <li>{@code DISPUTED}: contestação aberta que bloqueia a cobrança;</li>
 *   <li>{@code AGENCY}: caso suspenso pela assessoria (a retenção {@code SUSPENDED}; nunca se afirma que o credor
 *       pediu);</li>
 *   <li>{@code NO_ACTIVE_COLLECTION}: sem caso ativo (título recém-carregado, antes da abertura do caso, ou caso
 *       encerrado) ou caso sem cobrança por carteira inativa/fora da vigência ou sem título em aberto — nunca se afirma
 *       uma cobrança que não está acontecendo (decisão 1922);</li>
 *   <li>{@code NONE}: em cobrança.</li>
 * </ol>
 * O marcador de vulnerabilidade <b>não</b> muda a retenção: ele só muda a fila (o devedor vulnerável em cobrança aparece
 * "Em cobrança").
 */
public final class CreditorCaseHold {

    public enum Hold { NONE, DISPUTED, LEGAL, CONFORMITY, CREDITOR_REQUEST, AGENCY, NO_ACTIVE_COLLECTION }

    /** Motivos de inelegibilidade que o credor vê só como "conformidade". */
    static final Set<EligibilityReason> CONFORMITY = EnumSet.of(EligibilityReason.CONTACT_RESTRICTED,
            EligibilityReason.DEBTOR_INSOLVENCY, EligibilityReason.PAYMENT_REVERSAL_HOLD,
            EligibilityReason.DEBTOR_ANONYMIZED);

    /** Motivos de inelegibilidade em que não há cobrança acontecendo, sem retenção que o credor precise saber. */
    static final Set<EligibilityReason> NO_COLLECTION = EnumSet.of(EligibilityReason.PORTFOLIO_NOT_OPERABLE,
            EligibilityReason.NO_OPEN_TITLES);

    private CreditorCaseHold() {
    }

    /** @param c caso ativo do título (nulo sem caso ativo → {@code NO_ACTIVE_COLLECTION}) */
    public static Hold of(CollectionCase c) {
        if (c == null || c.getStatus() == CaseStatus.CLOSED) {
            return Hold.NO_ACTIVE_COLLECTION;
        }
        Set<EligibilityReason> reasons = c.eligibility().reasons();
        if (c.getStatus() == CaseStatus.LEGAL || reasons.contains(EligibilityReason.CASE_LEGAL)) {
            return Hold.LEGAL;
        }
        if (!c.isEligible() && reasons.stream().anyMatch(CONFORMITY::contains)) {
            return Hold.CONFORMITY;
        }
        if (c.hasCreditorHold()) {
            return Hold.CREDITOR_REQUEST;
        }
        if (c.getStatus() == CaseStatus.DISPUTED || reasons.contains(EligibilityReason.DISPUTE_OPEN)) {
            return Hold.DISPUTED;
        }
        if (c.getStatus() == CaseStatus.SUSPENDED || reasons.contains(EligibilityReason.CASE_SUSPENDED)) {
            return Hold.AGENCY;
        }
        if (!c.isEligible() && reasons.stream().anyMatch(NO_COLLECTION::contains)) {
            return Hold.NO_ACTIVE_COLLECTION;
        }
        return Hold.NONE;
    }
}
