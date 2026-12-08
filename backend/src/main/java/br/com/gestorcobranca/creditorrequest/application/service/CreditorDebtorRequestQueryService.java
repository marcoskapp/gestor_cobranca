package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorDebtorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorDebtorRequestReader;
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
 * Instruções do credor sobre o devedor para a ficha "Devedor" ({@code creditorrequest :: creditor}, ADR 0020): só
 * leitura, só do credor do ator, com a regra da "Situação do devedor" (só quem enviou) aplicada no SQL e conferida de
 * novo aqui. A situação para o credor é a mesma de "Meus pedidos" ({@link InstructionSituation}).
 */
@Service
@Transactional(readOnly = true)
class CreditorDebtorRequestQueryService implements CreditorDebtorRequestQueries {

    private static final String RESOURCE = "creditor_request";

    private final CreditorDebtorRequestReader reader;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorDebtorRequestQueryService(CreditorDebtorRequestReader reader, AccessScope accessScope,
                                      CurrentActor currentActor, CreditorPortalReadTimeout readTimeout) {
        this.reader = reader;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.readTimeout = readTimeout;
    }

    @Override
    public List<RequestEvent> timeline(UUID debtorId, TimelineQuery query) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        UUID creditorId = actor.creditorScope().creditorIds().iterator().next();
        if (debtorId == null || query == null || (query.titleIds() != null && query.titleIds().isEmpty())) {
            return List.of();
        }
        readTimeout.apply();
        UUID person = actor.id();
        return reader.timeline(creditorId, debtorId, person, query).stream()
                // defesa em profundidade: a situação do devedor só para quem enviou (decisão 1938)
                .filter(r -> !"DEBTOR_SITUATION".equals(r.theme()) || person.equals(r.openedBy()))
                .map(r -> new RequestEvent(r.occurredOn(), r.kindRank(), r.itemId(), r.kind(), r.itemId(), r.protocol(),
                        r.theme(), r.contextType(), r.effect(),
                        InstructionSituation.of(r.status(), r.stage(), r.closedReason()), r.titleId(),
                        person.equals(r.openedBy())))
                .toList();
    }
}
