package br.com.gestorcobranca.debt.application.port.in;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Qualificação do devedor pessoa jurídica (docs/negocio/qualificacao-devedor-pj.md, decisões 1760–1773): o operador
 * registra a verificação pública da empresa (F1: fonte de lista fechada, resultado, data e observação curta), a
 * situação cadastral é consultada na base aberta do CNPJ (F2.2: sob demanda e por job, sem chamada externa) e a ficha
 * mostra um resumo por regra fixa. Só PJ; nunca entra no score nem na oferta (decisão 1761). Registrar exige {@code DEBTOR_QUALIFY}, a base legal registrada pela assessoria e o devedor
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

    /**
     * Consulta a situação cadastral do devedor na base aberta do CNPJ (F2.2; exige {@code DEBTOR_QUALIFY}). O
     * documento é o do devedor carregado sob escopo, nunca vindo do cliente (SEG-20261204-49); no mesmo mês da base,
     * devolve a verificação existente sem consultar de novo. Erros: {@code company_qualification.not_company} (422);
     * {@code .disabled}, {@code .debtor_anonymized}, {@code .registry_unavailable} (sem base ativa) e
     * {@code .registry_check_limit} (limite de consultas por pessoa ou assessoria) (409).
     */
    RegistryCheckView checkRegistry(UUID debtorId);

    /**
     * Todas as verificações do devedor, com a observação, para o arquivo do pedido de acesso do titular (decisão
     * 1767g). Quem chama já exige {@code DATA_SUBJECT_REQUEST_MANAGE} e escopo; aqui, o devedor visível.
     */
    List<VerificationView> forDataSubject(UUID debtorId);

    /**
     * Resumo guardado e o histórico das mudanças, para o mesmo arquivo do titular (F2.3c-1; de MEI e empresário
     * individual, dado pessoal). Mesmas exigências do {@link #forDataSubject(UUID)}. Vazio sem estado guardado.
     */
    Optional<StoredStateView> storedStateForDataSubject(UUID debtorId);

    /** @param stale alguma verificação usada passou de 180 dias (aviso; não muda o resumo) */
    record StoredStateView(String status, String registrationResult, boolean insolvencyActive, boolean stale,
                           Instant computedAt, List<StateChangeView> changes) {
    }

    record StateChangeView(String fromStatus, String toStatus, String registrationResult, boolean insolvencyActive,
                           String trigger, Instant changedAt) {
    }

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

    /**
     * @param note           nula para quem não tem {@code DEBTOR_VIEW}
     * @param origin         MANUAL ou AUTOMATIC (base aberta do CNPJ)
     * @param registry       só na automática: o que a Receita disse
     */
    record VerificationView(UUID id, String kind, String source, String result, LocalDate verifiedOn, boolean stale,
                            String note, BigDecimal reputationScore, Integer complaintCount, Instant recordedAt,
                            String origin, RegistryDetails registry) {
    }

    /**
     * Campos da Receita numa verificação automática. Pessoa natural traz só situação, data e natureza (decisão 1769).
     *
     * @param referenceMonth mês da base ({@code AAAA-MM})
     * @param specialStatus  JUDICIAL_RECOVERY, BANKRUPTCY, LIQUIDATION, INTERVENTION ou OTHER
     * @param legalNature    código de 4 dígitos (nulo se desconhecida)
     * @param discarded      o mês é posterior ao ativo (a base voltou ao mês anterior): não conta no resumo
     */
    record RegistryDetails(String referenceMonth, LocalDate statusDate, String specialStatus,
                           LocalDate specialStatusDate, Integer legalNature, boolean naturalPerson, LocalDate openedOn,
                           Integer mainCnae, boolean discarded) {
    }

    /**
     * @param outcome        FOUND (verificação nova), ALREADY_VERIFIED (já havia a do mês) ou NOT_FOUND (CNPJ fora da
     *                       base do mês: nada é gravado)
     * @param referenceMonth mês da base consultada ({@code AAAA-MM})
     * @param verification   a verificação do mês (nula em NOT_FOUND)
     */
    record RegistryCheckView(String outcome, String referenceMonth, VerificationView verification) {
    }

    /**
     * Alerta da Receita aberto.
     *
     * @param debtorName     razão social (só na lista; nula na ficha)
     * @param kind           REGISTRATION (situação cadastral) ou INSOLVENCY (recuperação judicial ou falência)
     * @param situation      CLOSED, UNFIT, SUSPENDED, NULL_REGISTRATION, JUDICIAL_RECOVERY ou BANKRUPTCY
     * @param branchOnly     filial com a matriz ativa: só conferência, sem sugerir devolução (decisão 1838)
     * @param referenceMonth mês da base ({@code AAAA-MM})
     */
    record AlertView(UUID id, UUID debtorId, String debtorName, String kind, String situation, LocalDate situationDate,
                     boolean branchOnly, String referenceMonth, Instant openedAt) {
    }


    record CheckView(String kind, VerificationView latest) {
    }

    /**
     * @param status        ALERT, VERIFIED, PARTIAL ou NOT_VERIFIED; {@code reasons} explicam o status
     * @param divergent     a situação manual que vale difere da Receita do mês ativo (as duas contam)
     * @param naturalPerson a Receita indica pessoa natural (MEI, empresário individual ou natureza desconhecida): só a
     *                      situação cadastral conta, e a ficha não mostra nem aceita os demais tipos
     */
    record SummaryView(String status, List<String> reasons, boolean stale, boolean divergent, boolean naturalPerson) {
    }

    /**
     * @param company               o devedor é pessoa jurídica (só PJ é qualificada; PF recebe só {@code false})
     * @param enabled               base legal registrada pela assessoria
     * @param canRecord             o ator pode registrar verificação agora
     * @param canRegisterInsolvency o ator pode registrar o marcador de insolvência (recuperação judicial ou falência
     *                              encontrada na consulta processual leva a ele)
     * @param insolvencyActive      processo de insolvência em curso na empresa (lido do marcador)
     * @param canCheckRegistry      o ator pode consultar a base do CNPJ agora (base legal, permissão, base ativa e mês
     *                              ainda não consultado)
     * @param registryMonth         mês ativo da base do CNPJ ({@code AAAA-MM}), nulo sem base
     * @param registryCheck         a verificação automática do mês ativo (nula se ainda não houve ou não foi achada)
     * @param alerts                alertas da Receita abertos (pendência prioritária, F2.2b)
     * @param canDismissAlerts      o ator pode dispensar (DEBTOR_MANAGE com escopo sobre todos os credores do devedor)
     * @param checks                os cinco tipos, na ordem da ficha (pessoa natural: só a situação cadastral)
     * @param history               até 50 verificações, a mais recente primeiro (pessoa natural: só a situação)
     */
    record QualificationView(UUID debtorId, boolean company, boolean enabled, boolean canRecord,
                             boolean canRegisterInsolvency, boolean insolvencyActive, SummaryView summary,
                             boolean canCheckRegistry, String registryMonth, VerificationView registryCheck,
                             List<AlertView> alerts, boolean canDismissAlerts,
                             List<CheckView> checks, List<VerificationView> history) {
    }

    record SettingsView(boolean enabled, String legalBasis, String legalBasisReference, Instant registeredAt) {
    }
}
