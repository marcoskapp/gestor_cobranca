package br.com.gestorcobranca.debt.application.port.in.creditor;

import java.util.UUID;

/**
 * Suspensão imediata da cobrança de um título pela pessoa do credor no portal (Portal 3, ADR 0018; SEG-20261205-68):
 * só o ator {@code CREDITOR} com {@code CREDITOR_TITLE_SUSPEND}, só título do credor dele (outro credor ou inexistente →
 * 404 com {@code SCOPE_DENIED} para outro credor). Exige a transação do chamador ({@code creditorportal}), a mesma do
 * pedido e da nova verificação do MFA. Uma chamada, um título (sem lote).
 */
public interface CreditorTitleCommands {

    /**
     * Confere sem efeito, antes da nova verificação do MFA (não gasta tentativa): ator, permissão, título do credor e
     * em aberto. Já suspenso → 409 {@code title.already_suspended}; encerrado → 409 {@code title.not_open}.
     */
    void requireCanSuspend(UUID titleId);

    /**
     * Suspende: consome o comprovante do MFA ({@code TITLE_SUSPEND}, alvo {@link #subjectRef}), trava o título
     * ({@code FOR UPDATE}), grava a origem {@code CREDITOR_PORTAL}, o motivo do status montado do código (nunca o texto
     * do credor) e a auditoria {@code debt_title.suspended} com o pedido de origem; publica {@code TitleStatusChanged}.
     *
     * @param reasonCode motivo codificado ({@code CreditorSuspension.Reason})
     * @param requestId  pedido de origem no {@code creditorrequest}
     */
    void suspend(UUID titleId, String reasonCode, UUID requestId, String stepUpProof);

    /** Alvo da nova verificação do MFA da suspensão do título. */
    static String subjectRef(UUID titleId) {
        return "title:" + titleId;
    }
}
