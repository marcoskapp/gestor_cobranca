package br.com.gestorcobranca.shared.storage;

/** Categoria do arquivo: define o prefixo no S3 e as regras de retenção. */
public enum FileCategory {
    IMPORT("imports"),
    EVIDENCE("evidences"),
    AGREEMENT_TERM("agreement-terms"),
    PAYMENT_RETURN("payment-returns"),
    REPORT_EXPORT("exports"),
    SETTLEMENT_STATEMENT("settlements"),
    CALL_RECORDING("call-recordings"),
    MESSAGE_ATTACHMENT("message-attachments"),
    DATA_SUBJECT_EXPORT("data-subject-exports"),
    /** Marca do credor exibida no portal de autonegociação (logotipo público controlado). */
    PORTAL_BRANDING("portal-branding"),
    /** Logotipo da marca própria do credor no portal do credor (público controlado, sem metadados). */
    CREDITOR_PORTAL_BRANDING("creditor-portal-branding"),
    /** Arquivo vindo de sistema externo aguardando a verificação de malware; nunca é servido daqui. */
    QUARANTINE("quarantine"),
    /** Original (.eml) do e-mail do credor recebido na contestação: cadeia de custódia, servido só para conferência. */
    INBOUND_MAIL("inbound-mail"),
    /**
     * Documento enviado pela pessoa do credor numa mensagem da contestação, já liberado da quarentena (fase C2): fica na
     * conversa e só vira evidência da contestação quando o analista aceita a juntada (cópia para EVIDENCE).
     */
    CREDITOR_REQUEST_DOCUMENT("creditor-requests"),
    /**
     * PDF do termo de acordo enviado ao devedor por link de leitura antes do aceite (documento mascarado): apagado
     * quando o link é revogado ou vence e na anonimização do devedor.
     */
    TERM_READING("term-reading");

    private final String prefix;

    FileCategory(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
