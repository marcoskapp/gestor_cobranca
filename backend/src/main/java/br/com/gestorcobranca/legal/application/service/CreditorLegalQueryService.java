package br.com.gestorcobranca.legal.application.service;

import br.com.gestorcobranca.legal.application.port.in.creditor.CreditorLegalQueries;
import br.com.gestorcobranca.legal.application.port.out.CreditorLegalReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Fases do jurídico do devedor para a ficha "Devedor" ({@code legal :: creditor}, ADR 0020): só leitura, só do credor
 * do ator (no SQL), só a fase e o dia.
 */
@Service
@Transactional(readOnly = true)
class CreditorLegalQueryService implements CreditorLegalQueries {

    private static final String RESOURCE = "legal_matter";

    private final CreditorLegalReader reader;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorLegalQueryService(CreditorLegalReader reader, AccessScope accessScope, CurrentActor currentActor,
                              CreditorPortalReadTimeout readTimeout) {
        this.reader = reader;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.readTimeout = readTimeout;
    }

    @Override
    public List<LegalEvent> timeline(UUID debtorId, TimelineQuery query) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        UUID creditorId = actor.creditorScope().creditorIds().iterator().next();
        if (debtorId == null || query == null) {
            return List.of();
        }
        readTimeout.apply();
        return reader.timeline(creditorId, debtorId, query);
    }
}
