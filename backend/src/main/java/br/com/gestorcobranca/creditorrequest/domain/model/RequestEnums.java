package br.com.gestorcobranca.creditorrequest.domain.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Vocabulário fechado dos pedidos e mensagens do credor (ADR 0016 e 0018). Os valores são os mesmos dos {@code check}
 * da {@code V2800} a {@code V2802}.
 */
public final class RequestEnums {

    private RequestEnums() {
    }

    /**
     * Onde o pedido acontece: a contestação (fase C2) ou a localização da instrução (Portal 3) — título, caso (o caso
     * ativo do título; o credor nunca recebe o id do caso), carteira ou o credor todo.
     */
    public enum ContextType { DISPUTE, TITLE, CASE, PORTFOLIO, CREDITOR }

    /**
     * Tema escolhido pelo credor (imutável). {@code DISPUTE_MESSAGE}: a mensagem da contestação (C2); os demais são as
     * instruções do Portal 3.
     */
    public enum Theme {
        DISPUTE_MESSAGE, SUSPEND, RESUME, INFORMATION, DEBTOR_SITUATION, OTHER;

        /** Temas entre os quais a assessoria pode reclassificar (nunca a imediata, a conformidade ou a contestação). */
        public static final Set<Theme> RECLASSIFIABLE = EnumSet.of(RESUME, INFORMATION, OTHER);

        /** Temas de conformidade: só quem tem a permissão de compliance vê (LGPD art. 11). */
        public boolean isConformity() {
            return this == DEBTOR_SITUATION;
        }
    }

    public enum Status { OPEN, CLOSED }

    /**
     * Como o pedido fechou: o contexto encerrou (contestação resolvida), concluído pela assessoria, recusado com motivo,
     * registro com "Ciente", ação imediata aplicada ou devedor anonimizado.
     */
    public enum ClosedReason { CONTEXT_CLOSED, COMPLETED, DECLINED, ACKNOWLEDGED, IMMEDIATE_APPLIED, ANONYMIZED }

    /** Efeito do tema escolhido (D15): fica registrado, vale na hora, a assessoria executa, ou muda regra. */
    public enum Effect { INFORMATION, IMMEDIATE, OPERATIONAL, RULE }

    /** Etapa do pedido aberto: recebido ou em análise (alguém assumiu). */
    public enum Stage { RECEIVED, IN_ANALYSIS }

    /**
     * {@code FORMAL_REQUEST_SENT}: a assessoria mandou um pedido formal ao credor ("Solicitar ao credor").
     * {@code ACTION_APPLIED}, {@code RECLASSIFIED} e {@code SITUATION_CHANGED}: registros do sistema com código.
     */
    public enum MessageKind { TEXT, FORMAL_REQUEST_SENT, ACTION_APPLIED, RECLASSIFIED, SITUATION_CHANGED }

    /** {@code USER}: pessoa da assessoria; {@code SYSTEM}: registro automático. */
    public enum AuthorType { CREDITOR, USER, SYSTEM }
}
