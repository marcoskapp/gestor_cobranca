package br.com.gestorcobranca.creditorrequest.domain.model;

/**
 * Vocabulário fechado dos pedidos e mensagens do credor (ADR 0016). Os valores são os mesmos dos {@code check} da
 * {@code V2800}; ampliar um deles (contexto, tema) é decisão do Portal 3, com migration.
 */
public final class RequestEnums {

    private RequestEnums() {
    }

    /** Onde a conversa acontece. Na fase C2, só a contestação. */
    public enum ContextType { DISPUTE }

    /** Assunto da conversa. Na fase C2, só a mensagem da contestação. */
    public enum Theme { DISPUTE_MESSAGE }

    public enum Status { OPEN, CLOSED }

    /** Por que a conversa fechou: o contexto encerrou (contestação resolvida ou retirada). */
    public enum ClosedReason { CONTEXT_CLOSED }

    /** {@code FORMAL_REQUEST_SENT}: a assessoria mandou um pedido formal ao credor ("Solicitar ao credor"). */
    public enum MessageKind { TEXT, FORMAL_REQUEST_SENT }

    /** {@code USER}: pessoa da assessoria; {@code SYSTEM}: registro automático (pedido formal). */
    public enum AuthorType { CREDITOR, USER, SYSTEM }
}
