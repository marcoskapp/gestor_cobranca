package br.com.gestorcobranca.collection.domain.model;

/** O que o devedor pede na contestação de produto ou serviço (decisão 1851). */
public enum ProductRequest {
    /** Devolver o produto (e cancelar a dívida). */
    RETURN,
    /** Trocar o produto. */
    EXCHANGE,
    /** Consertar o produto ou refazer o serviço. */
    REPAIR,
    /** Ficar com o produto com abatimento no valor. */
    DISCOUNT
}
