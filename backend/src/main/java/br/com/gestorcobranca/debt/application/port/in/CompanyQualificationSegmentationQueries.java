package br.com.gestorcobranca.debt.application.port.in;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * <strong>Uso interno do collection (critério de fila "situação da empresa"); não exposto via web.</strong> Resumo
 * guardado da qualificação do devedor PJ (F2.3c-2; ADR 0021, decisões 2051–2052 e 2059–2064), relido depois do
 * evento {@code DebtorQualificationChanged}, que só traz o id (SEG-20261207-31). Porta própria do consumidor
 * (SEG-20261209-03/-10): chamadores restritos no {@code ArchitectureTest} (o resumo só decide a fila e nunca volta a
 * quem pediu); {@link #availability()} recusa pessoa, integração ou assistente sem {@code DEBTOR_QUALIFY_VIEW}.
 */
public interface CompanyQualificationSegmentationQueries {

    /** Limite de devedores por consulta. */
    int MAX_DEBTORS = 1000;

    /**
     * Resumo de cada devedor pessoa jurídica informado (até {@value #MAX_DEBTORS}): {@code ALERT}, {@code VERIFIED},
     * {@code PARTIAL} ou {@code NOT_VERIFIED} (sem estado guardado). Ausentes: pessoa física, anonimizado, fora do
     * escopo; e todos quando o resumo não vale como critério ({@link #availability()} diferente de
     * {@code AVAILABLE}).
     */
    Map<UUID, String> statusOf(Collection<UUID> debtorIds);

    /** Se o resumo guardado vale como critério agora na assessoria. */
    Availability availability();

    enum Availability {
        /** Base legal registrada e estado conferido depois do registro. */
        AVAILABLE,
        /** Base legal da qualificação não registrada (decisão 2052). */
        NO_LEGAL_BASIS,
        /** Base registrada; a conferência diária seguinte ainda não terminou (decisão 2059). */
        PENDING_RECONCILIATION
    }
}
