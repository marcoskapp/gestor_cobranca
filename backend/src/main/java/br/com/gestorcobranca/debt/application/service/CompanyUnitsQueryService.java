package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.CompanyUnitsQueries;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
class CompanyUnitsQueryService implements CompanyUnitsQueries {

    private final DebtorRepository debtors;

    CompanyUnitsQueryService(DebtorRepository debtors) {
        this.debtors = debtors;
    }

    @Override
    public Set<UUID> companyUnits(UUID debtorId) {
        if (debtorId == null) {
            return Set.of();
        }
        return debtors.findById(debtorId).map(debtor -> {
            Set<UUID> ids = new LinkedHashSet<>();
            ids.add(debtor.getId());
            if (debtor.getDocumentRootHash() != null) {
                ids.addAll(debtors.findIdsByDocumentRootHash(debtor.getDocumentRootHash()));
            }
            return Set.copyOf(ids);
        }).orElse(Set.of());
    }
}
