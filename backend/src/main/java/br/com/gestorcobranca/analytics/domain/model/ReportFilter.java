package br.com.gestorcobranca.analytics.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

/**
 * Filtros comuns a todos os painéis. Período em datas de negócio (fuso de operação), inclusive nas
 * duas pontas; conjuntos vazios = sem filtro. O escopo do usuário (credores e pessoas) é aplicado
 * depois, pelo serviço, e nunca amplia o que foi pedido.
 *
 * @param personTypes tipo de pessoa do devedor ({@link #PERSON_TYPES}; corte PF/PJ dos painéis de carteira, recuperação
 *                    e conversão — F2.3b-2). Devedor sem tipo informado só entra sem este filtro.
 */
public record ReportFilter(LocalDate from, LocalDate to, Set<UUID> creditorIds, Set<UUID> portfolioIds,
                           Set<UUID> operatorIds, Set<UUID> teamIds, Set<String> channels, Set<String> personTypes) {

    /** Tipos de pessoa do devedor (MEI conta como pessoa jurídica pelo cadastro, decisão 1987). */
    public static final Set<String> PERSON_TYPES = Set.of("INDIVIDUAL", "COMPANY");

    /** Maior período aceito numa consulta (relatórios anuais com folga). */
    public static final int MAX_DAYS = 400;
    /** Maior quantidade de valores num filtro de lista. */
    public static final int MAX_VALUES = 200;

    public ReportFilter {
        Guard.require(from != null && to != null, "analytics.period_required", "Informe o período (de e até)");
        Guard.require(!to.isBefore(from), "analytics.period_invalid", "A data final é anterior à inicial");
        Guard.require(ChronoUnit.DAYS.between(from, to) < MAX_DAYS, "analytics.period_too_long",
                "Período máximo de " + MAX_DAYS + " dias");
        creditorIds = creditorIds == null ? Set.of() : Set.copyOf(creditorIds);
        portfolioIds = portfolioIds == null ? Set.of() : Set.copyOf(portfolioIds);
        operatorIds = operatorIds == null ? Set.of() : Set.copyOf(operatorIds);
        teamIds = teamIds == null ? Set.of() : Set.copyOf(teamIds);
        channels = channels == null ? Set.of() : Set.copyOf(channels);
        personTypes = personTypes == null ? Set.of() : Set.copyOf(personTypes);
        Guard.require(creditorIds.size() <= MAX_VALUES && portfolioIds.size() <= MAX_VALUES
                && operatorIds.size() <= MAX_VALUES && teamIds.size() <= MAX_VALUES && channels.size() <= MAX_VALUES,
                "analytics.filter_too_large", "Filtro com mais de " + MAX_VALUES + " valores");
        Guard.require(channels.stream().allMatch(c -> c.matches("[A-Z_]{1,20}")), "analytics.channel_invalid",
                "Canal inválido");
        Guard.require(PERSON_TYPES.containsAll(personTypes), "analytics.person_type_invalid", "Tipo de pessoa inválido");
    }

    /** Conveniência: filtro sem corte por tipo de pessoa. */
    public ReportFilter(LocalDate from, LocalDate to, Set<UUID> creditorIds, Set<UUID> portfolioIds,
                        Set<UUID> operatorIds, Set<UUID> teamIds, Set<String> channels) {
        this(from, to, creditorIds, portfolioIds, operatorIds, teamIds, channels, Set.of());
    }

    public ReportFilter withCreditors(Set<UUID> ids) {
        return new ReportFilter(from, to, ids, portfolioIds, operatorIds, teamIds, channels, personTypes);
    }

    public ReportFilter withOperators(Set<UUID> ids) {
        return new ReportFilter(from, to, creditorIds, portfolioIds, ids, Set.of(), channels, personTypes);
    }

    /**
     * Recorte além de pessoa/equipe que o tempo logado não acompanha (credor, carteira, canal). O tipo de pessoa fica
     * de fora: só carteira, recuperação e conversão têm o corte, e nos demais ele é ignorado (decisão 1993).
     */
    public boolean segmentsBeyondPeople() {
        return !creditorIds.isEmpty() || !portfolioIds.isEmpty() || !channels.isEmpty();
    }
}
