package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences;
import br.com.gestorcobranca.debt.domain.repository.ContractDisplayRow;
import br.com.gestorcobranca.debt.domain.repository.DebtTitleRepository;
import br.com.gestorcobranca.debt.domain.repository.OriginContractRepository;
import br.com.gestorcobranca.debt.domain.repository.TitleDisplayRow;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.security.AccessScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Referência de exibição dos títulos para o settlement ({@code debt :: references}, ADR 0013). Só a forma de exibição
 * (a mesma regra de {@code displayExternalId}, resolvida por projeção só de leitura, sem carregar entidades — AQ-02),
 * filtrada pelo credor na consulta; credor fora do escopo do ator devolve vazio. O contrato de origem sai também pela
 * forma de exibição (mascarada com o titular eliminado).
 */
@Service
@Transactional(readOnly = true)
class TitleDisplayReferenceService implements TitleDisplayReferences {

    private final DebtTitleRepository titles;
    private final OriginContractRepository contracts;
    private final AccessScope accessScope;

    TitleDisplayReferenceService(DebtTitleRepository titles, OriginContractRepository contracts,
                                 AccessScope accessScope) {
        this.titles = titles;
        this.contracts = contracts;
        this.accessScope = accessScope;
    }

    @Override
    public Map<UUID, TitleDisplay> displayReferences(UUID creditorId, Set<UUID> titleIds) {
        Guard.require(creditorId != null, "title.creditor_required", "Credor obrigatório");
        if (titleIds == null || titleIds.isEmpty() || !accessScope.canAccessCreditor(creditorId)) {
            return Map.of();
        }
        Guard.require(titleIds.size() <= MAX_BATCH, "title.references_batch_too_large",
                "Informe no máximo %d títulos por consulta".formatted(MAX_BATCH));
        List<TitleDisplayRow> found = titles.findDisplayRows(creditorId, titleIds);
        Set<UUID> contractIds = found.stream().map(TitleDisplayRow::originContractId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> contractReferences = contractIds.isEmpty() ? Map.of()
                : contracts.findDisplayRows(creditorId, contractIds).stream()
                .collect(Collectors.toMap(ContractDisplayRow::id, ContractDisplayRow::displayExternalId, (a, b) -> a));
        Map<UUID, TitleDisplay> result = new HashMap<>();
        for (TitleDisplayRow t : found) {
            String reference = t.installmentNumber() == null ? t.displayExternalId()
                    : t.displayExternalId() + "/" + t.installmentNumber();
            result.put(t.id(), new TitleDisplay(reference, t.displayExternalId(), t.installmentNumber(), t.masked(),
                    t.originContractId() == null ? null : contractReferences.get(t.originContractId()),
                    t.status().name()));
        }
        return result;
    }
}
