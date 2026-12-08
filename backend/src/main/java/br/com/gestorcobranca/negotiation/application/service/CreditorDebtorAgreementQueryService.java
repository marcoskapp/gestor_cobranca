package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries;
import br.com.gestorcobranca.negotiation.application.port.out.CreditorDebtorAgreementReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Acordos do devedor no credor do ator para a ficha "Devedor" ({@code negotiation :: creditor}, ADR 0020): só leitura,
 * lista branca montada aqui, no dono, só do credor do ator (no SQL).
 */
@Service
@Transactional(readOnly = true)
class CreditorDebtorAgreementQueryService implements CreditorDebtorAgreementQueries {

    private static final String RESOURCE = "agreement";

    private final CreditorDebtorAgreementReader reader;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorDebtorAgreementQueryService(CreditorDebtorAgreementReader reader, AccessScope accessScope,
                                        CurrentActor currentActor, CreditorPortalReadTimeout readTimeout) {
        this.reader = reader;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.readTimeout = readTimeout;
    }

    @Override
    public Optional<ActiveAgreement> activeOf(UUID debtorId, java.time.LocalDate until) {
        UUID creditorId = creditor();
        if (debtorId == null) {
            return Optional.empty();
        }
        readTimeout.apply();
        return reader.activeOf(creditorId, debtorId, until);
    }

    @Override
    public List<AgreementEvent> timeline(UUID debtorId, TimelineQuery query) {
        UUID creditorId = creditor();
        if (debtorId == null || query == null) {
            return List.of();
        }
        readTimeout.apply();
        return reader.timeline(creditorId, debtorId, query);
    }

    /** Credor do ator {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}; outro tipo de ator → 403 registrado. */
    private UUID creditor() {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        return actor.creditorScope().creditorIds().iterator().next();
    }
}
