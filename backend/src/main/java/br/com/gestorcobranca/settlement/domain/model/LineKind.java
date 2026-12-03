package br.com.gestorcobranca.settlement.domain.model;

/**
 * Tipo do movimento de uma linha do recebimento ({@link ReceiptLine}). No arquivo de baixas cada um tem um código
 * estável em português (layout v1): PAGAMENTO, ESTORNO, DESCONTO, ESTORNO_DESCONTO e PERDAO (reservado).
 */
public enum LineKind {
    /** Parte do pagamento aplicada ao título. */
    PAYMENT("PAGAMENTO"),
    /** Estorno da linha de pagamento (negativo). */
    REVERSAL("ESTORNO"),
    /** Desconto concedido ao título pelo pagamento que quitou o acordo. */
    DISCOUNT("DESCONTO"),
    /** Estorno do desconto, junto com o estorno do pagamento que o concedeu (negativo). */
    DISCOUNT_REVERSAL("ESTORNO_DESCONTO"),
    /** Perdão do saldo (reservado: não ocorre hoje). */
    WRITE_OFF("PERDAO");

    private final String fileCode;

    LineKind(String fileCode) {
        this.fileCode = fileCode;
    }

    /** Código do tipo no arquivo de baixas (estável; nunca o nome do enum). */
    public String fileCode() {
        return fileCode;
    }

    public boolean isReversal() {
        return this == REVERSAL || this == DISCOUNT_REVERSAL;
    }
}
