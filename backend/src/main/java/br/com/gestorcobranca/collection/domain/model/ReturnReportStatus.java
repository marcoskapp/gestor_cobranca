package br.com.gestorcobranca.collection.domain.model;

/** Situação da declaração de recebimento do credor na assessoria (fase C1, decisões 1876–1877). */
public enum ReturnReportStatus {
    /** Aguarda a confirmação de uma pessoa da assessoria (pendência). */
    OPEN,
    /** Uma pessoa confirmou: a espera foi encerrada com o que o credor declarou. */
    CONFIRMED,
    /** Uma pessoa não confirmou, com um motivo que o credor vê. */
    DECLINED,
    /** Substituída por outra declaração, pelo registro direto da devolução, pela prorrogação ou pela desistência. */
    SUPERSEDED
}
