package br.com.gestorcobranca.debt.application.port.in.terms;

import java.util.Optional;
import java.util.UUID;

/** Documento completo do devedor para o termo de acordo (ver {@code package-info}). */
public interface AgreementTermDocuments {

    /**
     * CPF/CNPJ formatado do devedor, para o termo da proposta indicada. Exige o devedor visível ao ator e registra
     * {@code SENSITIVE_DATA_VIEWED} com {@code purpose=AGREEMENT_TERM}.
     *
     * @param proposalId proposta do termo (nula na prévia de uma condição ainda não proposta)
     * @return vazio se o devedor foi anonimizado
     */
    Optional<String> fullDocument(UUID debtorId, UUID proposalId);
}
