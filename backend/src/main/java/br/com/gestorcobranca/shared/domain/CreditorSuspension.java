package br.com.gestorcobranca.shared.domain;

import java.util.Locale;

/**
 * Vocabulário fechado da suspensão da cobrança pedida pela pessoa do credor no portal (Portal 3, ADR 0018;
 * SEG-20261205-68): o motivo da suspensão e o motivo da retomada pela assessoria. Os mesmos valores dos {@code check}
 * da {@code V0330} (debt), {@code V0618} (collection) e {@code V2801} (creditorrequest). Nunca texto livre: o que o
 * credor escreve fica só na conversa do pedido (cifrado), nunca no {@code status_reason}, em evento ou em métrica.
 */
public final class CreditorSuspension {

    private CreditorSuspension() {
    }

    /** Motivo da suspensão escolhido pelo credor. */
    public enum Reason {
        DIRECT_NEGOTIATION("Negociação direta do credor com o devedor"),
        PAYMENT_UNDER_REVIEW("Pagamento em conferência pelo credor"),
        DEBT_UNDER_REVIEW("Dívida em revisão pelo credor"),
        DEBTOR_SITUATION("Situação do devedor informada pelo credor"),
        COMMERCIAL_DECISION("Decisão comercial do credor"),
        OTHER("Outro motivo do credor");

        private final String label;

        Reason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /**
         * Texto gravado no motivo do status do título ou do caso (montado do código, nunca do texto do credor). A
         * situação do devedor fica neutra: o motivo do status é lido por toda a operação e não pode sinalizar uma
         * condição sensível (LGPD art. 11; SEG-20261207-66) — quem trata a situação lê o pedido.
         */
        public String statusReason() {
            return isSensitive() ? STATUS_PREFIX : STATUS_PREFIX + ": " + label.toLowerCase(Locale.ROOT);
        }

        /**
         * Motivo que aponta uma condição do devedor que pode ser sensível (falecimento, vulnerabilidade,
         * superendividamento): sem observação livre na suspensão na hora — o relato vai pela instrução "Situação do
         * devedor", que só o Compliance lê (SEG-20261207-66).
         */
        public boolean isSensitive() {
            return this == DEBTOR_SITUATION;
        }
    }

    private static final String STATUS_PREFIX = "Suspenso a pedido do credor (portal)";

    /**
     * Código do motivo nas visões do título e do caso, lidas por toda a operação (fora do pedido): o motivo sensível
     * sai nulo — a tela mostra "Informado no pedido do credor" e o detalhe fica só no pedido, para quem o abre
     * (SEG-20261207-68; decisão 1955). A auditoria guarda o código real (acesso restrito).
     */
    public static String reasonOutsideRequest(Reason reason) {
        return reason == null || reason.isSensitive() ? null : reason.name();
    }

    /** Motivo da retomada da cobrança suspensa pelo credor (pela assessoria; a integração usa {@code CREDITOR_SYSTEM}). */
    public enum ReleaseReason {
        CREDITOR_ASKED("O credor pediu a retomada"),
        SITUATION_RESOLVED("A situação que motivou a suspensão foi resolvida"),
        SUSPENDED_BY_MISTAKE("A suspensão foi feita por engano"),
        /** Retomada pelo sistema do credor (API pública). */
        CREDITOR_SYSTEM("Retomada pelo sistema do credor");

        private final String label;

        ReleaseReason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** @throws BusinessRuleException código fora da lista */
    public static Reason reason(String code) {
        return parse(Reason.class, code, "creditor_suspension.reason_invalid", "Escolha o motivo da suspensão");
    }

    /**
     * A suspensão na hora não leva observação livre com motivo sensível (SEG-20261207-66): o texto ficaria na conversa
     * do pedido de suspensão, lida por quem trata a cobrança, e não pelo Compliance.
     *
     * @throws BusinessRuleException motivo sensível com observação
     */
    public static void requireNoteAllowed(Reason reason, boolean hasNote) {
        if (reason != null && reason.isSensitive() && hasNote) {
            throw new BusinessRuleException("creditor_request.sensitive_note",
                    "Com o motivo \"situação do devedor\", não escreva a observação aqui: depois de suspender, conte a "
                            + "situação pela instrução \"Situação do devedor\", que só a área de conformidade lê.");
        }
    }

    /**
     * Motivo da retomada escolhido pela assessoria: a lista fechada, menos {@code CREDITOR_SYSTEM}, que é só da
     * integração do credor (SEG-20261207-67).
     *
     * @throws BusinessRuleException código fora da lista ou reservado à integração
     */
    public static ReleaseReason agencyReleaseReason(String code) {
        ReleaseReason reason = releaseReason(code);
        if (reason == ReleaseReason.CREDITOR_SYSTEM) {
            throw new BusinessRuleException("creditor_suspension.release_reason_invalid",
                    "Escolha o motivo da retomada da cobrança suspensa a pedido do credor");
        }
        return reason;
    }

    /** @throws BusinessRuleException código fora da lista */
    public static ReleaseReason releaseReason(String code) {
        return parse(ReleaseReason.class, code, "creditor_suspension.release_reason_invalid",
                "Escolha o motivo da retomada da cobrança suspensa a pedido do credor");
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String code, String error, String message) {
        if (code == null || code.isBlank()) {
            throw new BusinessRuleException(error, message);
        }
        try {
            return Enum.valueOf(type, code.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException(error, message);
        }
    }
}
