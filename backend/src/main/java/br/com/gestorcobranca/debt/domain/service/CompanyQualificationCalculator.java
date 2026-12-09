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
 * Vale a verificação mais recente de cada tipo pela data do fato (na automática, o primeiro dia do mês da base); no
 * empate, a manual, e depois o registro mais recente (decisão 1772). Divergência e "não encontrado" não são alerta.
 * {@code stale} indica que alguma verificação usada tem mais de 180 dias.
 * <p>
 * <b>Pessoa natural</b> (MEI e empresário individual, reconhecidos pela natureza jurídica vinda da Receita): só a
 * situação cadastral conta, e o resumo nunca passa de PARTIAL (§4).
 */
public final class CompanyQualificationCalculator {

    public enum Status { ALERT, VERIFIED, PARTIAL, NOT_VERIFIED }

    public enum Reason {
        REGISTRATION_CLOSED, REGISTRATION_UNFIT, REGISTRATION_SUSPENDED, REGISTRATION_NULL, INSOLVENCY_ACTIVE,
        PERMANENTLY_CLOSED, REGISTRATION_ACTIVE, ADDRESS_MATCHES, PHONE_MATCHES,
        /** A manual mais recente diz uma situação e a Receita do mês ativo diz outra. */
        REGISTRATION_DIVERGENT
    }

    /**
     * @param divergent     a situação manual que vale difere da automática do mês ativo (a da Receita também conta no
     *                      alerta; decisão do responsável de 05/12/2026, SEG-20261204-59)
     * @param naturalPerson a Receita indica pessoa natural: só a situação cadastral conta
     */
    public record Summary(Status status, List<Reason> reasons, boolean stale, boolean divergent,
                          boolean naturalPerson) {

        public Summary(Status status, List<Reason> reasons, boolean stale) {
            this(status, reasons, stale, false, false);
        }
    }

    /**
     * O que a base do CNPJ disse por último sobre o devedor.
     *
     * @param latestAutomatic a automática mais recente até o mês ativo (nula se nunca houve)
     * @param activeSnapshot  primeiro dia do mês ativo da base (nulo sem base)
     */
    public record RegistryContext(CompanyVerification latestAutomatic, LocalDate activeSnapshot) {

        public static final RegistryContext NONE = new RegistryContext(null, null);

        boolean naturalPerson() {
            return latestAutomatic != null && latestAutomatic.isNaturalPerson();
        }

        /** A automática do mês ativo, se houver. */
        Optional<CompanyVerification> ofActiveMonth() {
            return Optional.ofNullable(latestAutomatic)
                    .filter(v -> activeSnapshot != null && activeSnapshot.equals(v.getSourceSnapshot()));
        }
    }

    private static final Comparator<CompanyVerification> MOST_RECENT = Comparator
            .comparing(CompanyVerification::getVerifiedOn)
            // no empate de data, a manual vale mais que a automática
            .thenComparing(v -> !v.isAutomatic())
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
        return summarize(verifications, insolvencyActive, RegistryContext.NONE, today);
    }

    /**
     * @param verifications a que vale de cada tipo (ou todas: vale a mais recente de cada tipo)
     * @param registry      o que a base do CNPJ disse por último (pessoa natural e divergência)
     */
    public static Summary summarize(List<CompanyVerification> verifications, boolean insolvencyActive,
                                    RegistryContext registry, LocalDate today) {
        boolean naturalPerson = registry.naturalPerson();
        Map<VerificationKind, CompanyVerification> latest = latestByKind(verifications);
        if (naturalPerson) {
            latest.keySet().retainAll(List.of(VerificationKind.REGISTRATION_STATUS));
        }
        boolean stale = latest.values().stream().anyMatch(v -> isStale(v, today));
        CompanyVerification registration = latest.get(VerificationKind.REGISTRATION_STATUS);
        // a manual que vale diz uma coisa e a Receita do mês ativo diz outra: as duas aparecem, e a da Receita conta
        Optional<CompanyVerification> receita = registry.ofActiveMonth()
                .filter(a -> registration != null && !registration.isAutomatic()
                        && registration.getResult() != a.getResult());
        boolean divergent = receita.isPresent();

        List<Reason> alerts = new ArrayList<>();
        if (registration != null) {
            Optional.ofNullable(registrationAlert(registration.getResult())).ifPresent(alerts::add);
        }
        receita.map(a -> registrationAlert(a.getResult())).filter(r -> !alerts.contains(r)).ifPresent(alerts::add);
        if (insolvencyActive) {
            alerts.add(Reason.INSOLVENCY_ACTIVE);
        }
        if (result(latest, VerificationKind.COMMERCIAL_PRESENCE).orElse(null) == VerificationResult.PERMANENTLY_CLOSED) {
            alerts.add(Reason.PERMANENTLY_CLOSED);
        }
        if (divergent) {
            alerts.add(Reason.REGISTRATION_DIVERGENT);
        }
        boolean hasAlert = alerts.stream().anyMatch(r -> r != Reason.REGISTRATION_DIVERGENT);
        if (hasAlert) {
            return new Summary(Status.ALERT, List.copyOf(alerts), stale, divergent, naturalPerson);
        }
        if (latest.isEmpty()) {
            return new Summary(Status.NOT_VERIFIED, List.of(), false, false, naturalPerson);
        }
        List<Reason> confirmed = new ArrayList<>();
        if (registration != null && registration.getResult() == VerificationResult.ACTIVE) {
            confirmed.add(Reason.REGISTRATION_ACTIVE);
        }
        if (result(latest, VerificationKind.ADDRESS).orElse(null) == VerificationResult.MATCHES) {
            confirmed.add(Reason.ADDRESS_MATCHES);
        }
        if (result(latest, VerificationKind.PHONE).orElse(null) == VerificationResult.MATCHES) {
            confirmed.add(Reason.PHONE_MATCHES);
        }
        if (divergent) {
            confirmed.add(Reason.REGISTRATION_DIVERGENT);
        }
        boolean verified = !divergent && !naturalPerson && confirmed.contains(Reason.REGISTRATION_ACTIVE)
                && (confirmed.contains(Reason.ADDRESS_MATCHES) || confirmed.contains(Reason.PHONE_MATCHES));
        return new Summary(verified ? Status.VERIFIED : Status.PARTIAL, List.copyOf(confirmed), stale, divergent,
                naturalPerson);
    }

    /**
     * O que fica guardado no estado da qualificação (F2.3c-1, ADR 0021): o resumo e as entradas que mudam fora de uma
     * verificação nova.
     *
     * @param staleFrom           dia em que alguma verificação usada passa da validade (nulo sem verificação): o aviso
     *                            {@code stale} é {@code !today.isBefore(staleFrom)}
     * @param registrationResult  situação cadastral que vale (a da Receita do mês ativo, na divergência; nula sem ela)
     * @param registrySnapshot    mês ativo da base usado no cálculo; {@code registryLoadId}, a carga da automática usada
     */
    public record Stored(Summary summary, boolean insolvencyActive, LocalDate staleFrom,
                         VerificationResult registrationResult, LocalDate registrySnapshot, java.util.UUID registryLoadId) {
    }

    /** Versão da regra gravada com o estado: muda quando a regra do resumo mudar (a conferência recalcula). */
    public static final short VERSION = 1;

    /** Resumo e entradas para guardar; mesma regra do {@link #summarize(List, boolean, RegistryContext, LocalDate)}. */
    public static Stored stored(List<CompanyVerification> verifications, boolean insolvencyActive,
                                RegistryContext registry, LocalDate today) {
        Summary summary = summarize(verifications, insolvencyActive, registry, today);
        Map<VerificationKind, CompanyVerification> latest = latestByKind(verifications);
        if (registry.naturalPerson()) {
            latest.keySet().retainAll(List.of(VerificationKind.REGISTRATION_STATUS));
        }
        LocalDate staleFrom = latest.values().stream().map(CompanyVerification::getVerifiedOn)
                .min(Comparator.naturalOrder())
                .map(d -> d.plus(CompanyVerificationRules.VALIDITY).plusDays(1)).orElse(null);
        CompanyVerification registration = latest.get(VerificationKind.REGISTRATION_STATUS);
        VerificationResult registrationResult = summary.divergent()
                ? registry.ofActiveMonth().map(CompanyVerification::getResult).orElse(null)
                : registration == null ? null : registration.getResult();
        CompanyVerification automatic = registry.latestAutomatic();
        return new Stored(summary, insolvencyActive, staleFrom, registrationResult, registry.activeSnapshot(),
                automatic == null ? null : automatic.getSourceLoadId());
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
