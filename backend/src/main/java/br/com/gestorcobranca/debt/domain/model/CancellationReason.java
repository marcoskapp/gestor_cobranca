package br.com.gestorcobranca.debt.domain.model;

/**
 * Motivo padronizado do cancelamento do título (decisão 1856), além do texto livre. Só classificação: não muda
 * comissão, repasse nem prestação de contas.
 */
public enum CancellationReason {
    /** Devolução do produto ou vício reconhecido pelo credor. */
    PRODUCT_RETURN,
    /** O devedor pagou direto ao credor. */
    PAID_TO_CREDITOR,
    /** Título enviado por engano ou com dados errados. */
    REGISTRATION_ERROR,
    /** Acordo comercial do credor com o devedor, fora da assessoria. */
    CREDITOR_AGREEMENT,
    /** Contestação julgada procedente. */
    DISPUTE_UPHELD,
    OTHER
}
