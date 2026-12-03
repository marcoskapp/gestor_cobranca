package br.com.gestorcobranca.debt.application.port.in;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Qualificação do devedor pessoa jurídica, fase F1 (docs/negocio/qualificacao-devedor-pj.md, decisões 1760–1767): o
 * operador registra a verificação pública da empresa (fonte de lista fechada, resultado, data e observação curta) e a
 * ficha mostra um resumo por regra fixa. Nenhuma consulta externa nesta fase. Só PJ; nunca entra no score nem na
 * oferta (decisão 1761). Registrar exige {@code DEBTOR_QUALIFY}, a base legal registrada pela assessoria e o devedor
 * visível; consultar exige {@code DEBTOR_QUALIFY_VIEW} e o devedor visível (acesso registrado); a base legal exige
 * {@code DEBTOR_QUALIFY_MANAGE}.
 */
public interface CompanyQualificationUseCases {

    QualificationView ofDebtor(UUID debtorId);

    /**
     * Registra uma verificação. Erros: {@code company_qualification.not_company} e {@code .invalid_combination},
     * {@code .reputation_required}, {@code .verified_on_invalid} (422); {@code .disabled} sem base legal e
     * {@code .debtor_anonymized} (409).
     */
    VerificationView record(RecordVerificationCommand command);

    SettingsView settings();

    /** @param legalBasis CREDIT_PROTECTION ou LEGITIMATE_INTEREST (este exige a referência da avaliação) */
    SettingsView registerLegalBasis(String legalBasis, String reference);

    /** Desliga o registro de novas verificações; as existentes continuam visíveis. */
    SettingsView clearLegalBasis();

    /**
     * @param kind   REGISTRATION_STATUS, ADDRESS, PHONE, COMMERCIAL_PRESENCE ou REPUTATION
     * @param source RECEITA_FEDERAL, COMMERCIAL_REGISTRY, GOOGLE_BUSINESS_PROFILE, COMPANY_WEBSITE,
     *               COMPANY_SOCIAL_PAGE ou RECLAME_AQUI
     * @param note   observação curta (até 280), sem dado de pessoa física
     */
    record RecordVerificationCommand(UUID debtorId, String kind, String source, String result, LocalDate verifiedOn,
                                     BigDecimal reputationScore, Integer complaintCount, String note) {
    }

    /** @param note nula para quem não tem {@code DEBTOR_VIEW} */
    record VerificationView(UUID id, String kind, String source, String result, LocalDate verifiedOn, boolean stale,
                            String note, BigDecimal reputationScore, Integer complaintCount, Instant recordedAt) {
    }

    record CheckView(String kind, VerificationView latest) {
    }

    /** @param status ALERT, VERIFIED, PARTIAL ou NOT_VERIFIED; {@code reasons} explicam o status */
    record SummaryView(String status, List<String> reasons, boolean stale) {
    }

    /**
     * @param company               o devedor é pessoa jurídica (só PJ é qualificada; PF recebe só {@code false})
     * @param enabled               base legal registrada pela assessoria
     * @param canRecord             o ator pode registrar verificação agora
     * @param canRegisterInsolvency o ator pode registrar o marcador de insolvência (recuperação judicial ou falência
     *                              encontrada na consulta processual leva a ele)
     * @param insolvencyActive      processo de insolvência em curso na empresa (lido do marcador)
     * @param checks                os cinco tipos, na ordem da ficha
     * @param history               até 50 verificações, a mais recente primeiro
     */
    record QualificationView(UUID debtorId, boolean company, boolean enabled, boolean canRecord,
                             boolean canRegisterInsolvency, boolean insolvencyActive, SummaryView summary,
                             List<CheckView> checks, List<VerificationView> history) {
    }

    record SettingsView(boolean enabled, String legalBasis, String legalBasisReference, Instant registeredAt) {
    }
}
