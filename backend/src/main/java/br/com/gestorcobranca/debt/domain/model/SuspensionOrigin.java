package br.com.gestorcobranca.debt.domain.model;

/**
 * Quem pediu a suspensão do título (Portal 2, decisão 1904; {@code check} na {@code V0329}): o portal do credor mostra
 * "Suspenso a pedido do credor" ou "Cobrança suspensa pela assessoria" por este código, nunca pelo texto do motivo.
 * Gravada na transição para {@code SUSPENDED} a partir do tipo do ator e limpa em toda saída de {@code SUSPENDED}.
 */
public enum SuspensionOrigin {
    /** Carga do credor (situação "suspenso"/"contestado" ou "pago"/"cancelado" informada na carga). */
    CREDITOR_IMPORT,
    /** API pública (token de integração do credor). */
    CREDITOR_API,
    /** Pessoa da assessoria (tela interna). */
    AGENCY,
    /** Pessoa do credor pelo portal (reservado ao Portal 3, suspensão imediata pelo credor). */
    CREDITOR_PORTAL;

    /** A suspensão foi pedida pelo credor (por qualquer canal dele). */
    public boolean byCreditor() {
        return this != AGENCY;
    }
}
