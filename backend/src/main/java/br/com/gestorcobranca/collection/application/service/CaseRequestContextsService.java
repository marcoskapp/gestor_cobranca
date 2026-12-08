package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.application.port.in.requests.CaseRequestContexts;
import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.repository.CollectionCaseRepository;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases.TitleView;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Contexto do caso para os pedidos do credor ({@code collection :: requests}, Portal 3, ADR 0018). */
@Service
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
class CaseRequestContextsService implements CaseRequestContexts {

    private static final String RESOURCE = "collection_case";

    private final DebtTitleUseCases titles;
    private final CollectionCaseRepository cases;
    private final CreditorDisputeAccess creditorAccess;
    private final CaseAccess access;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;

    CaseRequestContextsService(DebtTitleUseCases titles, CollectionCaseRepository cases,
                               CreditorDisputeAccess creditorAccess, CaseAccess access, AccessScope accessScope,
                               CurrentActor currentActor) {
        this.titles = titles;
        this.cases = cases;
        this.creditorAccess = creditorAccess;
        this.access = access;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
    }

    @Override
    public Optional<CaseContext> forCreditorByTitle(UUID titleId) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        List<TitleView> found = titleId == null ? List.of() : titles.getAll(List.of(titleId));
        TitleView title = found.stream().filter(t -> t.creditorId().equals(creditorId)).findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of("debt_title", titleId));
        // projeção: o comando do dono (suspensão na hora, mesma transação) carrega o caso só depois da trava
        return cases.findActiveRowByDebtorAndPortfolio(title.debtorId(), title.portfolioId())
                .filter(c -> c.creditorId().equals(creditorId))
                .map(c -> new CaseContext(c.id(), c.creditorId(), c.debtorId(), c.portfolioId(), c.status().isActive(),
                        c.creditorHoldSince() != null, c.creditorHoldRequestId(), c.creditorHoldReleasedAt(),
                        c.creditorHoldReleaseReason() == null ? null : c.creditorHoldReleaseReason().name(),
                        c.creditorHoldReleasedRequestId()));
    }

    @Override
    public CaseContext forAgencyRead(UUID caseId) {
        if (!currentActor.get().isUser()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        return context(access.visible(caseId));
    }

    @Override
    public CaseContext forSystem(UUID caseId) {
        if (!currentActor.get().isSystem()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        return context(cases.findById(caseId).orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, caseId)));
    }

    @Override
    public Set<UUID> activeAssignedToCurrentUser() {
        Actor actor = currentActor.get();
        if (!actor.isUser()) {
            return Set.of();
        }
        return cases.findActiveIdsByAssignee(actor.id(),
                accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of()));
    }

    private static CaseContext context(CollectionCase c) {
        return new CaseContext(c.getId(), c.getCreditorId(), c.getDebtorId(), c.getPortfolioId(), c.getStatus().isActive(),
                c.hasCreditorHold(), c.getCreditorHoldRequestId(), c.getCreditorHoldReleasedAt(),
                c.getCreditorHoldReleaseReason() == null ? null : c.getCreditorHoldReleaseReason().name(),
                c.getCreditorHoldReleasedRequestId());
    }
}
