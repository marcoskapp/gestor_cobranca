package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries;
import br.com.gestorcobranca.negotiation.domain.model.agreement.Agreement;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementInstallment;
import br.com.gestorcobranca.negotiation.domain.model.agreement.InstallmentStatus;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementRepository;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Acordos no portal do credor ({@code negotiation :: creditor}, Portal 2, ADR 0017): só leitura, lista branca montada
 * aqui, no dono. O credor nunca grava no negotiation (as restrições {@code check} de {@code actor_type} continuam sem o
 * credor).
 */
@Service
@Transactional(readOnly = true)
class CreditorAgreementQueryService implements CreditorAgreementQueries {

    private static final String RESOURCE = "agreement";

    private final AgreementRepository agreements;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorAgreementQueryService(AgreementRepository agreements, AccessScope accessScope, CurrentActor currentActor,
                                  CreditorPortalReadTimeout readTimeout) {
        this.agreements = agreements;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.readTimeout = readTimeout;
    }

    @Override
    public Map<UUID, AgreementProgress> progressOf(Set<UUID> titleIds) {
        UUID creditorId = creditor();
        if (titleIds == null || titleIds.isEmpty()) {
            return Map.of();
        }
        Guard.require(titleIds.size() <= MAX_TITLES, "agreement.creditor_titles_too_many",
                "No máximo %d títulos por consulta".formatted(MAX_TITLES));
        readTimeout.apply();
        Map<UUID, AgreementProgress> result = new HashMap<>();
        for (Agreement a : agreements.findActiveCovering(titleIds)) {
            if (!a.getCreditorId().equals(creditorId)) {
                continue;
            }
            AgreementProgress progress = new AgreementProgress(a.getStatus().name(), a.getInstallmentCount(),
                    count(a, InstallmentStatus.PAID), count(a, InstallmentStatus.OVERDUE));
            a.titleIds().stream().filter(titleIds::contains).forEach(t -> result.put(t, progress));
        }
        return Map.copyOf(result);
    }

    @Override
    public List<CreditorAgreement> agreementsOf(UUID titleId) {
        UUID creditorId = creditor();
        if (titleId == null) {
            return List.of();
        }
        readTimeout.apply();
        return agreements.findAllCovering(titleId).stream()
                .filter(a -> a.getCreditorId().equals(creditorId))
                .map(CreditorAgreementQueryService::view).toList();
    }

    private static CreditorAgreement view(Agreement a) {
        NextInstallment next = a.getStatus().isActive() ? a.getInstallments().stream()
                .filter(i -> i.getStatus() != InstallmentStatus.PAID && i.getStatus() != InstallmentStatus.CANCELLED)
                .min(Comparator.comparingInt(AgreementInstallment::getNumber))
                .map(i -> new NextInstallment(i.getNumber(), i.getDueDate(), i.getAmount().minus(i.getPaidAmount()).amount()))
                .orElse(null) : null;
        return new CreditorAgreement(a.getStatus().name(), a.getTotalAmount().amount(), a.getDiscountAmount().amount(),
                a.getInstallmentCount(), count(a, InstallmentStatus.PAID), count(a, InstallmentStatus.OVERDUE), next,
                LocalDate.ofInstant(a.getFormalizedAt(), TimeConfig.BUSINESS_ZONE));
    }

    private static int count(Agreement a, InstallmentStatus status) {
        return (int) a.getInstallments().stream().filter(i -> i.getStatus() == status).count();
    }

    /** Credor do ator {@code CREDITOR} com {@code CREDITOR_PORTAL_OVERVIEW}; outro tipo de ator → 403 registrado. */
    private UUID creditor() {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_PORTAL_OVERVIEW);
        return actor.creditorScope().creditorIds().iterator().next();
    }
}
