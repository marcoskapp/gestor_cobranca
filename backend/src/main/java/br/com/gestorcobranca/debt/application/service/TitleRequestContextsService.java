package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts;
import br.com.gestorcobranca.debt.domain.model.DebtTitle;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.SuspensionOrigin;
import br.com.gestorcobranca.debt.domain.model.TitleStatus;
import br.com.gestorcobranca.debt.domain.repository.DebtTitleRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Contexto do título para os pedidos do credor ({@code debt :: requests}, Portal 3, ADR 0018): a regra de acesso é a
 * do debt (credor do ator para a pessoa do credor; escopo de credores para a assessoria).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
class TitleRequestContextsService implements TitleRequestContexts {

    private static final String RESOURCE = "debt_title";

    private final DebtTitleRepository titles;
    private final DebtorRepository debtors;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;

    TitleRequestContextsService(DebtTitleRepository titles, DebtorRepository debtors, AccessScope accessScope,
                                CurrentActor currentActor) {
        this.titles = titles;
        this.debtors = debtors;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
    }

    @Override
    public TitleContext forCreditor(UUID titleId) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_PORTAL_OVERVIEW);
        UUID creditorId = actor.creditorScope().creditorIds().iterator().next();
        DebtTitle title = load(titleId);
        if (!title.getCreditorId().equals(creditorId)) {
            throw ResourceNotFoundException.of(RESOURCE, titleId);
        }
        return context(title);
    }

    @Override
    public TitleContext forAgencyRead(UUID titleId) {
        if (!currentActor.get().isUser()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        return context(load(titleId));
    }

    @Override
    public TitleContext forSystem(UUID titleId) {
        if (!currentActor.get().isSystem()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        return context(titles.findById(titleId).orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, titleId)));
    }

    @Override
    public Map<UUID, TitleReference> referencesOf(Set<UUID> titleIds) {
        if (titleIds == null || titleIds.isEmpty()) {
            return Map.of();
        }
        Guard.require(titleIds.size() <= MAX_REFERENCES, "title.batch_too_large",
                "No máximo %d títulos por consulta".formatted(MAX_REFERENCES));
        Actor actor = currentActor.get();
        UUID ownCreditor = actor.isCreditor() ? actor.creditorScope().creditorIds().iterator().next() : null;
        Map<UUID, DebtTitle> visible = titles.findAllByIdIn(titleIds).stream()
                .filter(t -> ownCreditor != null ? t.getCreditorId().equals(ownCreditor)
                        : accessScope.canAccessCreditor(t.getCreditorId()))
                .collect(Collectors.toMap(DebtTitle::getId, Function.identity()));
        Map<UUID, Boolean> anonymized = debtors.findAllByIdIn(visible.values().stream().map(DebtTitle::getDebtorId)
                        .collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Debtor::getId, Debtor::isAnonymized, (a, b) -> a));
        Map<UUID, TitleReference> result = new HashMap<>();
        visible.values().forEach(t -> {
            boolean unavailable = anonymized.getOrDefault(t.getDebtorId(), false) || t.externalIdMasked();
            String display = t.getInstallmentNumber() == null ? t.displayExternalId()
                    : t.displayExternalId() + "/" + t.getInstallmentNumber();
            result.put(t.getId(), new TitleReference(t.getId(), unavailable ? null : display, unavailable));
        });
        return Map.copyOf(result);
    }

    /** Título visível ao ator; outro credor → 404 com {@code SCOPE_DENIED} (RS-06). */
    private DebtTitle load(UUID titleId) {
        DebtTitle title = titles.findById(titleId).orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, titleId));
        accessScope.requireVisible(RESOURCE, titleId, title.getCreditorId());
        return title;
    }

    private TitleContext context(DebtTitle t) {
        boolean anonymized = debtors.findById(t.getDebtorId()).map(Debtor::isAnonymized).orElse(true);
        return new TitleContext(t.getId(), t.getCreditorId(), t.getDebtorId(), t.getPortfolioId(),
                t.getStatus() == TitleStatus.OPEN || t.getStatus() == TitleStatus.SUSPENDED, t.getStatus().name(),
                anonymized, t.getSuspensionOrigin() == SuspensionOrigin.CREDITOR_PORTAL,
                t.getCreditorSuspensionRequestId(), t.getCreditorReleasedAt(),
                t.getCreditorReleaseReason() == null ? null : t.getCreditorReleaseReason().name(),
                t.getCreditorReleasedRequestId());
    }
}
