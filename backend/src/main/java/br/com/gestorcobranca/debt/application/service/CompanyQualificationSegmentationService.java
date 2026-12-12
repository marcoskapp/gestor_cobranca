package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationSegmentationQueries;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationSettings;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.PersonType;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationSettingsRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Resumo guardado da qualificação para o critério de fila do collection (F2.3c-2; ADR 0021): só depois da base legal
 * registrada e da conferência seguinte (decisões 2052 e 2059); devedor PJ sem estado guardado vale "não verificada".
 */
@Service
@Transactional(readOnly = true)
class CompanyQualificationSegmentationService implements CompanyQualificationSegmentationQueries {

    private final CompanyQualificationSettingsRepository settings;
    private final DebtorRepository debtors;
    private final CompanyQualificationStates states;
    private final DebtorVisibility visibility;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;

    CompanyQualificationSegmentationService(CompanyQualificationSettingsRepository settings, DebtorRepository debtors,
                                            CompanyQualificationStates states, DebtorVisibility visibility,
                                            AccessScope accessScope, CurrentActor currentActor) {
        this.settings = settings;
        this.debtors = debtors;
        this.states = states;
        this.visibility = visibility;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
    }

    @Override
    public Map<UUID, String> statusOf(Collection<UUID> debtorIds) {
        Guard.require(debtorIds != null && debtorIds.size() <= MAX_DEBTORS, "debtor.segmentation_too_many",
                "Até " + MAX_DEBTORS + " devedores por consulta");
        // sem checagem de permissão do ator: o roteamento também roda no comando de quem não vê a qualificação
        // (sincronizar o caso) e o resumo nunca sai dele; os chamadores ficam presos no ArchitectureTest
        if (debtorIds.isEmpty() || current() != Availability.AVAILABLE) {
            return Map.of();
        }
        List<Debtor> companies = visibility.filterVisible(debtors.findAllByIdIn(debtorIds)).stream()
                .filter(d -> d.getPersonType() == PersonType.COMPANY && !d.isAnonymized()).toList();
        if (companies.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CompanyQualificationCalculator.Status> stored = states.statusesOf(
                companies.stream().map(Debtor::getId).toList());
        Map<UUID, String> result = new LinkedHashMap<>();
        for (Debtor d : companies) {
            result.put(d.getId(), stored.getOrDefault(d.getId(), CompanyQualificationCalculator.Status.NOT_VERIFIED)
                    .name());
        }
        return result;
    }

    @Override
    public Availability availability() {
        requireQualificationView();
        return current();
    }

    private Availability current() {
        Optional<CompanyQualificationSettings> current = settings.findCurrent();
        if (current.isEmpty() || !current.get().legalBasisRegistered()) {
            return Availability.NO_LEGAL_BASIS;
        }
        return current.get().statesAvailable() ? Availability.AVAILABLE : Availability.PENDING_RECONCILIATION;
    }

    /** Processo do sistema passa; pessoa, integração ou assistente só com a permissão (SEG-20261209-10). */
    private void requireQualificationView() {
        if (currentActor.find().map(a -> !a.isSystem()).orElse(false)) {
            accessScope.requirePermission(Permission.DEBTOR_QUALIFY_VIEW);
        }
    }
}
