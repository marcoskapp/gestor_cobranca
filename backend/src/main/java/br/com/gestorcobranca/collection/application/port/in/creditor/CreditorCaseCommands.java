package br.com.gestorcobranca.collection.application.port.in.creditor;

import java.util.UUID;

/**
 * Suspensão imediata da cobrança do caso pela pessoa do credor no portal (Portal 3, ADR 0018; decisão 1934): uma marca
 * própria no caso ({@code creditor_hold_*}), que tira o caso da fila e da régua sem usar a retenção {@code SUSPENDED}
 * da assessoria e sobrevive ao jurídico e às demais retenções. O credor indica o título; o caso é o ativo do devedor na
 * carteira do título — o id do caso nunca sai para o credor. Só o ator {@code CREDITOR} com
 * {@code CREDITOR_TITLE_SUSPEND}; título de outro credor ou inexistente → 404. Exige a transação do chamador
 * ({@code creditorportal}), a mesma do pedido e da nova verificação do MFA.
 */
public interface CreditorCaseCommands {

    /**
     * Confere sem efeito, antes da nova verificação do MFA (não gasta tentativa), já sob a trava do devedor no
     * collection: título do credor, caso ativo (senão 409 {@code case.no_active_collection}) e sem a marca (senão 409
     * {@code case.already_creditor_suspended}).
     */
    void requireCanHold(UUID titleId);

    /**
     * Põe a marca: consome o comprovante do MFA ({@code CASE_SUSPEND}, alvo {@link #subjectRef}), confere de novo,
     * reavalia a elegibilidade e grava a auditoria {@code collection_case.creditor_hold_placed} com o pedido de origem;
     * publica {@code CaseCreditorHoldChanged} (e {@code CaseStatusChanged} se o "elegível" mudou).
     *
     * @return id do caso (só para a referência interna do pedido; nunca exposto ao credor)
     */
    UUID placeCreditorHold(UUID titleId, String reasonCode, UUID requestId, String stepUpProof);

    /** Alvo da nova verificação do MFA da suspensão do caso (o credor só conhece o título). */
    static String subjectRef(UUID titleId) {
        return "case-of-title:" + titleId;
    }
}
