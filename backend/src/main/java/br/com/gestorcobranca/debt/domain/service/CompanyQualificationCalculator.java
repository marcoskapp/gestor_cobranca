package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Resumo da situação da empresa por regra fixa e explicável (docs/negocio/qualificacao-devedor-pj.md §4, decisão
 * 1765). Não é nota nem entra no score (decisão 1761):
 * <ul>
 *   <li><b>ALERT</b> — situação cadastral diferente de ativa, processo de insolvência em curso (lido do marcador) ou
 *   presença "fechada permanentemente";</li>
 *   <li><b>VERIFIED</b> — situação ativa e endereço ou telefone que confere, sem alerta;</li>
 *   <li><b>PARTIAL</b> — há verificação, mas nenhuma das condições acima;</li>
 *   <li><b>NOT_VERIFIED</b> — nenhuma verificação.</li>
 * </ul>
 * Vale a verificação mais recente de cada tipo (data da consulta; empate pelo registro mais recente). Divergência e "não
 * encontrado" não são alerta. {@code stale} indica que alguma verificação usada tem mais de 180 dias.
 */
public final class CompanyQualificationCalculator {

    public enum Status { ALERT, VERIFIED, PARTIAL, NOT_VERIFIED }

    public enum Reason {
        REGISTRATION_CLOSED, REGISTRATION_UNFIT, REGISTRATION_SUSPENDED, REGISTRATION_NULL, INSOLVENCY_ACTIVE,
        PERMANENTLY_CLOSED, REGISTRATION_ACTIVE, ADDRESS_MATCHES, PHONE_MATCHES
    }

    public record Summary(Status status, List<Reason> reasons, boolean stale) {
    }

    private static final Comparator<CompanyVerification> MOST_RECENT = Comparator
            .comparing(CompanyVerification::getVerifiedOn)
            .thenComparing(CompanyVerification::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder()));

    private CompanyQualificationCalculator() {
    }

    /** A verificação mais recente de cada tipo. */
    public static Map<VerificationKind, CompanyVerification> latestByKind(List<CompanyVerification> verifications) {
        Map<VerificationKind, CompanyVerification> latest = new EnumMap<>(VerificationKind.class);
        for (CompanyVerification v : verifications) {
            latest.merge(v.getKind(), v, (a, b) -> MOST_RECENT.compare(a, b) >= 0 ? a : b);
        }
        return latest;
    }

    public static boolean isStale(CompanyVerification v, LocalDate today) {
        return v.getVerifiedOn().isBefore(today.minus(CompanyVerificationRules.VALIDITY));
    }

    public static Summary summarize(List<CompanyVerification> verifications, boolean insolvencyActive,
                                    LocalDate today) {
        Map<VerificationKind, CompanyVerification> latest = latestByKind(verifications);
        boolean stale = latest.values().stream().anyMatch(v -> isStale(v, today));
        Optional<VerificationResult> registration = result(latest, VerificationKind.REGISTRATION_STATUS);

        List<Reason> alerts = new ArrayList<>();
        registration.map(CompanyQualificationCalculator::registrationAlert).ifPresent(alerts::add);
        if (insolvencyActive) {
            alerts.add(Reason.INSOLVENCY_ACTIVE);
        }
        if (result(latest, VerificationKind.COMMERCIAL_PRESENCE).orElse(null) == VerificationResult.PERMANENTLY_CLOSED) {
            alerts.add(Reason.PERMANENTLY_CLOSED);
        }
        if (!alerts.isEmpty()) {
            return new Summary(Status.ALERT, List.copyOf(alerts), stale);
        }
        if (latest.isEmpty()) {
            return new Summary(Status.NOT_VERIFIED, List.of(), false);
        }
        List<Reason> confirmed = new ArrayList<>();
        if (registration.orElse(null) == VerificationResult.ACTIVE) {
            confirmed.add(Reason.REGISTRATION_ACTIVE);
        }
        if (result(latest, VerificationKind.ADDRESS).orElse(null) == VerificationResult.MATCHES) {
            confirmed.add(Reason.ADDRESS_MATCHES);
        }
        if (result(latest, VerificationKind.PHONE).orElse(null) == VerificationResult.MATCHES) {
            confirmed.add(Reason.PHONE_MATCHES);
        }
        boolean verified = confirmed.contains(Reason.REGISTRATION_ACTIVE)
                && (confirmed.contains(Reason.ADDRESS_MATCHES) || confirmed.contains(Reason.PHONE_MATCHES));
        return new Summary(verified ? Status.VERIFIED : Status.PARTIAL, List.copyOf(confirmed), stale);
    }

    private static Optional<VerificationResult> result(Map<VerificationKind, CompanyVerification> latest,
                                                       VerificationKind kind) {
        return Optional.ofNullable(latest.get(kind)).map(CompanyVerification::getResult);
    }

    private static Reason registrationAlert(VerificationResult result) {
        return switch (result) {
            case CLOSED -> Reason.REGISTRATION_CLOSED;
            case UNFIT -> Reason.REGISTRATION_UNFIT;
            case SUSPENDED -> Reason.REGISTRATION_SUSPENDED;
            case NULL_REGISTRATION -> Reason.REGISTRATION_NULL;
            default -> null;
        };
    }
}
