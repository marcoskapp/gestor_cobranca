package br.com.gestorcobranca.shared.security;

/**
 * Ação protegida pela nova verificação do MFA (vai para o log de acesso como {@link #code()}). Cada finalidade tem uma
 * audiência: a da pessoa do credor só passa pelo {@code CreditorStepUp}/{@link StepUpProofs}; a do usuário interno, só
 * pelo {@link StaffStepUp} (ADR 0019).
 */
public enum StepUpPurpose {
    STATEMENT_ACKNOWLEDGE("statement_acknowledge", Audience.CREDITOR),
    PAYMENT_REPORT("payment_report", Audience.CREDITOR),
    /** Suspensão imediata da cobrança de um título pelo credor (Portal 3; alvo {@code title:<id>}). */
    TITLE_SUSPEND("title_suspend", Audience.CREDITOR),
    /** Suspensão imediata do caso do título pelo credor (Portal 3; alvo {@code case-of-title:<id>}). */
    CASE_SUSPEND("case_suspend", Audience.CREDITOR),
    /** Plataforma: liberar um mês recusado da base do CNPJ (F2.3a). */
    COMPANY_REGISTRY_RELEASE("company_registry_release", Audience.STAFF),
    /** Plataforma: voltar a base do CNPJ ao mês anterior (F2.3a). */
    COMPANY_REGISTRY_ROLLBACK("company_registry_rollback", Audience.STAFF),
    /** Plataforma: tentar de novo um mês da base do CNPJ que falhou ou foi recusado (F2.3a). */
    COMPANY_REGISTRY_RETRY("company_registry_retry", Audience.STAFF);

    /** Quem pode verificar o código para a finalidade. */
    public enum Audience {
        CREDITOR, STAFF
    }

    private final String code;
    private final Audience audience;

    StepUpPurpose(String code, Audience audience) {
        this.code = code;
        this.audience = audience;
    }

    public String code() {
        return code;
    }

    public Audience audience() {
        return audience;
    }
}
