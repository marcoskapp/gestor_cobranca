package br.com.gestorcobranca.creditorrequest.application.service;

/**
 * Situação do pedido como o credor e a central a veem (Portal 3), derivada de {@code status}, {@code stage} e
 * {@code closed_reason}: Recebido, Em análise, Concluído, Recusado ou Encerrado (contexto encerrado ou dados do
 * devedor eliminados).
 */
final class InstructionSituation {

    private InstructionSituation() {
    }

    /** @return RECEIVED, IN_ANALYSIS, DONE, DECLINED ou CLOSED */
    static String of(String status, String stage, String closedReason) {
        if ("OPEN".equals(status)) {
            return "IN_ANALYSIS".equals(stage) ? "IN_ANALYSIS" : "RECEIVED";
        }
        return switch (closedReason == null ? "" : closedReason) {
            case "COMPLETED", "ACKNOWLEDGED", "IMMEDIATE_APPLIED" -> "DONE";
            case "DECLINED" -> "DECLINED";
            default -> "CLOSED";
        };
    }
}
