package br.com.gestorcobranca.negotiation.domain.model.term;

/** Como o CPF/CNPJ do devedor aparece no termo: mascarado (padrão) ou completo (opção do modelo do credor). */
public enum DebtorDocumentDisplay {
    MASKED,
    FULL
}
