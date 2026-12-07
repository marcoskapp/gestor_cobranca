package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.repository.DisputeCreditorRequestRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Regra única de acesso da pessoa do credor a uma contestação (ADR 0011, decisão 1423): só o ator {@code CREDITOR}, com
 * a permissão pedida, e só as contestações do próprio credor em que a assessoria já pediu a posição dele. Usada pelas
 * contestações do portal ({@link CreditorDisputeService}) e pelas mensagens da contestação (fase C2,
 * {@link DisputeRequestContextsService}), para que as duas portas nunca divirjam.
 */
@Component
class CreditorDisputeAccess {

    static final String RESOURCE = "dispute";

    private final DisputeRepository disputes;
    private final DisputeCreditorRequestRepository requests;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;

    CreditorDisputeAccess(DisputeRepository disputes, DisputeCreditorRequestRepository requests,
                          AccessScope accessScope, CurrentActor currentActor) {
        this.disputes = disputes;
        this.requests = requests;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
    }

    /** Credor do ator {@code CREDITOR} com a permissão; outro tipo de ator → 403 registrado. */
    UUID creditor(Permission permission) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(permission);
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /** Contestação do credor com ao menos um pedido a ele; outro credor → 404 com {@code SCOPE_DENIED} (RS-06). */
    Dispute load(UUID disputeId, UUID creditorId) {
        return visible(disputes.findById(disputeId)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, disputeId)), creditorId);
    }

    /**
     * Como {@link #load}, com a contestação lida de novo sob {@code FOR SHARE} (o encerramento concorrente espera o
     * envio terminar, e o envio vê a situação já confirmada).
     */
    Dispute loadForShare(UUID disputeId, UUID creditorId) {
        Dispute d = disputes.findById(disputeId).orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, disputeId));
        disputes.lockForShare(d);
        return visible(d, creditorId);
    }

    private Dispute visible(Dispute d, UUID creditorId) {
        accessScope.requireVisible(RESOURCE, d.getId(), d.getCreditorId());
        if (!d.getCreditorId().equals(creditorId) || requests.countByDisputeId(d.getId()) == 0) {
            throw ResourceNotFoundException.of(RESOURCE, d.getId());
        }
        return d;
    }
}
