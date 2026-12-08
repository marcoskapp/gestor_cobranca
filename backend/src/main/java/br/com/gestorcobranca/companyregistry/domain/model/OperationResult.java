package br.com.gestorcobranca.companyregistry.domain.model;

/**
 * Resultado de um pedido da plataforma, em código fechado (vai para o pedido, a métrica e o log técnico). Os três
 * primeiros aplicam a ação; os demais a recusam sem mudar nada.
 */
public enum OperationResult {
    RELEASED, ROLLED_BACK, RETRY_ARMED,
    /** Pedido mais velho que a validade (24 h). */
    EXPIRED,
    /** O mês mudou depois que a pessoa viu a tela (estado ou versão diferente). */
    STALE,
    /** Não é o mês mais recente (liberar ou tentar de novo só vale para ele). */
    NOT_LATEST,
    /** A tabela do mês (recusado a liberar ou anterior a voltar) já foi reaproveitada por outra carga. */
    TABLE_REUSED,
    /** Há um mês em andamento que usa a tabela envolvida. */
    IN_PROGRESS,
    /** Não há mês anterior inteiro para voltar. */
    NO_PREVIOUS,
    /** O mês passa dos limites duros da liberação. */
    LIMIT_EXCEEDED;

    public boolean applied() {
        return this == RELEASED || this == ROLLED_BACK || this == RETRY_ARMED;
    }
}
