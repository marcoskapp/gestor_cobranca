package br.com.gestorcobranca.collection.domain.model;

/**
 * Desfecho comercial informado pelo credor na resposta a uma contestação de produto ou serviço (decisão 1853). Só o
 * credor decide o mérito comercial; a resposta nunca resolve a contestação nem mexe no título (a assessoria decide e o
 * ajuste segue os fluxos do título, com as permissões e alçadas de sempre).
 */
public enum CommercialOutcome {
    /** Recusa a alegação: a dívida continua. Combina com a posição "confirma a dívida". */
    REFUSED(CreditorPosition.CONFIRMS_DEBT),
    /** Aceita a devolução do produto (com prazo e instruções). Combina com "aceita a alegação". */
    RETURN_ACCEPTED(CreditorPosition.ACCEPTS_CLAIM),
    /** Troca o produto ou refaz o serviço: a dívida continua depois da troca ou do reparo. */
    EXCHANGE_OR_REPAIR(CreditorPosition.ACCEPTS_CLAIM, CreditorPosition.PARTIAL),
    /** Abatimento de parte do valor. Combina com "aceita em parte". */
    DISCOUNT(CreditorPosition.PARTIAL),
    /** Cancela a cobrança ou emite nota de crédito do valor todo. Combina com "aceita a alegação". */
    CANCELLATION(CreditorPosition.ACCEPTS_CLAIM);

    private final java.util.Set<CreditorPosition> positions;

    CommercialOutcome(CreditorPosition... positions) {
        this.positions = java.util.Set.of(positions);
    }

    /** Posições do credor coerentes com este desfecho. */
    public boolean fits(CreditorPosition position) {
        return positions.contains(position);
    }
}
