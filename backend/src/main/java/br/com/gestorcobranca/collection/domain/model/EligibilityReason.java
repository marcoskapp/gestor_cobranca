package br.com.gestorcobranca.collection.domain.model;

/** Motivo pelo qual o caso não é elegível para contato (RB02). */
public enum EligibilityReason {
    CASE_CLOSED,
    CASE_SUSPENDED,
    CASE_LEGAL,
    /** Contestação aberta que bloqueia a cobrança. */
    DISPUTE_OPEN,
    /** Carteira inativa ou fora da vigência. */
    PORTFOLIO_NOT_OPERABLE,
    /** Nenhum título em aberto (todos suspensos ou sem saldo). */
    NO_OPEN_TITLES,
    /** Todos os títulos em aberto estão bloqueados por contestação (registrada no título). */
    TITLES_DISPUTED,
    /** Todos os canais estão restritos para o devedor/credor (opt-out, bloqueio). */
    CONTACT_RESTRICTED,
    /** Dados pessoais do devedor eliminados (LGPD). */
    DEBTOR_ANONYMIZED,
    /**
     * Empresa devedora em recuperação judicial, recuperação extrajudicial ou falência (Lei 11.101/2005; cobrança B2B
     * §7): a cobrança fica suspensa e o caminho é o jurídico.
     */
    DEBTOR_INSOLVENCY,
    /**
     * Estorno de pagamento recebido pelo credor em conferência (H07 parte 3): sem contato de cobrança, régua nem oferta
     * até uma pessoa do financeiro liberar.
     */
    PAYMENT_REVERSAL_HOLD,
    /**
     * Cobrança suspensa a pedido da pessoa do credor no portal (Portal 3, marca própria do caso; decisão 1934): sem
     * contato de cobrança, régua nem oferta até a assessoria retomar.
     */
    CREDITOR_SUSPENDED
}
