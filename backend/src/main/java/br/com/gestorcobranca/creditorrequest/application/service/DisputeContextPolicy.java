package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.collection.application.port.in.requests.DisputeRequestContexts;
import br.com.gestorcobranca.collection.application.port.in.requests.DisputeRequestContexts.CreditorMessageDocument;
import br.com.gestorcobranca.collection.application.port.in.requests.DisputeRequestContexts.DisputeMessagingContext;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.Set;
import java.util.UUID;

/** Contexto contestação: as regras vêm do collection ({@code collection :: requests}), sem cópia aqui. */
@Component
class DisputeContextPolicy implements RequestContextPolicy {

    private final DisputeRequestContexts disputes;

    DisputeContextPolicy(DisputeRequestContexts disputes) {
        this.disputes = disputes;
    }

    @Override
    public ContextType type() {
        return ContextType.DISPUTE;
    }

    @Override
    public Context forCreditorRead(UUID contextId) {
        return context(disputes.forCreditorRead(contextId));
    }

    @Override
    public Context forCreditorPost(UUID contextId) {
        return context(disputes.forCreditorPost(contextId));
    }

    @Override
    public Context forAgencyRead(UUID contextId) {
        return context(disputes.forAgencyRead(contextId));
    }

    @Override
    public Context forAgencyWork(UUID contextId) {
        return context(disputes.forAgencyWork(contextId));
    }

    @Override
    public Set<UUID> assignedToCurrentUser() {
        return disputes.openDisputesAssignedToCurrentUser();
    }

    @Override
    public UUID attach(UUID contextId, UUID documentId, String contentType, long size, String sha256,
                       InputStream content) {
        return disputes.attachCreditorMessageDocument(contextId,
                new CreditorMessageDocument(documentId, contentType, size, sha256, content));
    }

    private static Context context(DisputeMessagingContext d) {
        return new Context(ContextType.DISPUTE, d.disputeId(), d.creditorId(), d.debtorId(), d.protocol(), d.open());
    }
}
