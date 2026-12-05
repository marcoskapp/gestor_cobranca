package br.com.gestorcobranca.collection.domain.model;

/** Etapa da devolução física do produto na contestação de produto ou serviço (decisão 1860). */
public enum ProductReturnStatus {
    /** Credor aceitou a devolução; a assessoria aguarda o produto até o prazo (cobrança continua parada). */
    AWAITING,
    /** Pessoa da assessoria confirmou que o credor recebeu o produto. */
    RECEIVED,
    /** Pessoa da assessoria confirmou que o produto não foi devolvido. */
    NOT_RETURNED,
    /** A contestação foi retirada (desistência) enquanto aguardava: espera encerrada sem confirmação (decisão 1866). */
    CANCELLED
}
