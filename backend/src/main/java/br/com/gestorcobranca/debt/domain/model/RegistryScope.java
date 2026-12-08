package br.com.gestorcobranca.debt.domain.model;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Que verificações automáticas da base do CNPJ contam agora: as de mês até o ativo (decisão do responsável de
 * 05/12/2026) e nunca as de carga descartada pela plataforma, mesmo que o mês tenha sido republicado e voltado a valer
 * (decisão 1967). A manual conta sempre.
 *
 * @param activeSnapshot primeiro dia do mês ativo da base, ou nulo sem base
 * @param discardedLoads cargas descartadas (lista viva do companyregistry; poucas)
 */
public record RegistryScope(LocalDate activeSnapshot, Set<UUID> discardedLoads) {

    /** Data máxima: sem base ativa, toda automática de carga não descartada conta. */
    public static final LocalDate NO_ACTIVE_SNAPSHOT = LocalDate.of(9999, 12, 1);

    public RegistryScope {
        discardedLoads = Set.copyOf(Objects.requireNonNull(discardedLoads));
    }

    /** Limite superior do mês da automática que conta. */
    public LocalDate bound() {
        return activeSnapshot == null ? NO_ACTIVE_SNAPSHOT : activeSnapshot;
    }

    public boolean counts(CompanyVerification v) {
        return !v.isAutomatic() || (!v.getSourceSnapshot().isAfter(bound()) && !discarded(v));
    }

    public boolean discarded(CompanyVerification v) {
        return v.isAutomatic() && discardedLoads.contains(v.getSourceLoadId());
    }
}
