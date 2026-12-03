package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.model.VerificationSource;
import br.com.gestorcobranca.shared.domain.Guard;

import java.math.BigDecimal;
import java.time.Period;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static br.com.gestorcobranca.debt.domain.model.VerificationResult.*;
import static br.com.gestorcobranca.debt.domain.model.VerificationSource.*;

/**
 * Combinações válidas de tipo × fonte × resultado da verificação pública da empresa (docs/negocio/
 * qualificacao-devedor-pj.md §4–§5) e validade da verificação (180 dias).
 */
public final class CompanyVerificationRules {

    /** Validade da verificação: depois disso o resumo a mostra como vencida. */
    public static final Period VALIDITY = Period.ofDays(180);

    private static final Set<VerificationSource> CONTACT_SOURCES = EnumSet.of(RECEITA_FEDERAL,
            GOOGLE_BUSINESS_PROFILE, COMPANY_WEBSITE, COMPANY_SOCIAL_PAGE);

    private static final Map<VerificationKind, Set<VerificationSource>> SOURCES = Map.of(
            VerificationKind.REGISTRATION_STATUS, EnumSet.of(RECEITA_FEDERAL, COMMERCIAL_REGISTRY),
            VerificationKind.ADDRESS, CONTACT_SOURCES,
            VerificationKind.PHONE, CONTACT_SOURCES,
            VerificationKind.COMMERCIAL_PRESENCE, EnumSet.of(GOOGLE_BUSINESS_PROFILE, COMPANY_WEBSITE,
                    COMPANY_SOCIAL_PAGE),
            VerificationKind.REPUTATION, EnumSet.of(RECLAME_AQUI));

    private static final Map<VerificationKind, Set<VerificationResult>> RESULTS = Map.of(
            VerificationKind.REGISTRATION_STATUS, EnumSet.of(ACTIVE, CLOSED, UNFIT, SUSPENDED, NULL_REGISTRATION),
            VerificationKind.ADDRESS, EnumSet.of(MATCHES, DIVERGES, NOT_FOUND),
            VerificationKind.PHONE, EnumSet.of(MATCHES, DIVERGES, NOT_FOUND),
            VerificationKind.COMMERCIAL_PRESENCE, EnumSet.of(FOUND, PERMANENTLY_CLOSED, NOT_FOUND),
            VerificationKind.REPUTATION, EnumSet.of(RECORDED, NOT_FOUND));

    private static final BigDecimal MAX_SCORE = BigDecimal.TEN;

    private CompanyVerificationRules() {
    }

    public static void requireValid(VerificationKind kind, VerificationSource source, VerificationResult result,
                                    BigDecimal reputationScore, Integer complaintCount) {
        Guard.require(kind != null && source != null && result != null, "company_qualification.fields_required",
                "Informe o tipo, a fonte e o resultado da verificação");
        Guard.require(SOURCES.get(kind).contains(source) && RESULTS.get(kind).contains(result),
                "company_qualification.invalid_combination", "Fonte ou resultado não se aplica a este tipo de verificação");
        boolean reputation = kind == VerificationKind.REPUTATION && result == RECORDED;
        if (reputation) {
            Guard.require(reputationScore != null && complaintCount != null,
                    "company_qualification.reputation_required", "Informe a nota e o número de reclamações");
            Guard.require(reputationScore.signum() >= 0 && reputationScore.compareTo(MAX_SCORE) <= 0
                            && reputationScore.stripTrailingZeros().scale() <= 1,
                    "company_qualification.reputation_score_invalid", "Nota de 0 a 10, com até uma casa decimal");
            Guard.require(complaintCount >= 0, "company_qualification.complaint_count_invalid",
                    "Número de reclamações não pode ser negativo");
        } else {
            Guard.require(reputationScore == null && complaintCount == null,
                    "company_qualification.reputation_not_applicable",
                    "Nota e reclamações só valem para a reputação registrada");
        }
    }

    public static Set<VerificationSource> sources(VerificationKind kind) {
        return SOURCES.get(kind);
    }

    public static Set<VerificationResult> results(VerificationKind kind) {
        return RESULTS.get(kind);
    }
}
