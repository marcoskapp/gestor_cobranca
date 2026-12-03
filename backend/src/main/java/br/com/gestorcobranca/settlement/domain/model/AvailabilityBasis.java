package br.com.gestorcobranca.settlement.domain.model;

/** Por que (e a partir de quando) o recebimento sai no arquivo de baixas do credor ({@link ReceiptAvailability}). */
public enum AvailabilityBasis {
    /** Carteira sem exigência de conciliação: data do registro. */
    NOT_REQUIRED,
    /** Carteira com exigência de conciliação (decisão 106): data da conciliação. */
    RECONCILED,
    /** Pago diretamente ao credor: data do registro. */
    CREDITOR_RECEIVED,
    /** Estorno: data do registro, depois do original disponível. */
    REVERSAL
}
