package br.com.gestorcobranca.collection.domain.model;

/** O que a pessoa do credor declarou sobre o produto devolvido (fase C1, decisão 1876). */
public enum ReturnReportOutcome {
    /** Recebeu o produto (com a data do recebimento). */
    RECEIVED,
    /** Não recebeu o produto até o prazo da devolução (só depois do prazo, decisão 1878). */
    NOT_RECEIVED
}
