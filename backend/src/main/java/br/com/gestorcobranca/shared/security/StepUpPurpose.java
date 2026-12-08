package br.com.gestorcobranca.shared.security;

/** Ação protegida pela nova verificação do MFA da pessoa do credor (vai para o log de acesso como {@link #code()}). */
public enum StepUpPurpose {
    STATEMENT_ACKNOWLEDGE("statement_acknowledge"),
    PAYMENT_REPORT("payment_report"),
    /** Suspensão imediata da cobrança de um título pelo credor (Portal 3; alvo {@code title:<id>}). */
    TITLE_SUSPEND("title_suspend"),
    /** Suspensão imediata do caso do título pelo credor (Portal 3; alvo {@code case-of-title:<id>}). */
    CASE_SUSPEND("case_suspend");

    private final String code;

    StepUpPurpose(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
