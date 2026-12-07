package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkItem;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRequest;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkSource;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pendência "Mensagens do credor sem resposta" (decisão 1895): quem gerencia as contestações vê todas as do escopo;
 * quem só trabalha as atribuídas vê as das contestações abertas atribuídas a si. Um único item abre a contestação; mais
 * de um abre a fila "Mensagens dos credores" filtrada (decisão 1900).
 */
@Component
class CreditorRequestPendingWork implements PendingWorkSource {

    static final String DISPUTE_MESSAGES = "creditorrequest.dispute_messages";
    static final String QUEUE_ROUTE = "/cobranca/mensagens-dos-credores";
    /** Âncora do bloco das mensagens na ficha da contestação (UX-03). */
    static final String FRAGMENT = "mensagens-do-credor";

    private final CreditorRequestQueries queries;
    private final RequestContextPolicy disputes;
    private final AccessScope accessScope;

    CreditorRequestPendingWork(CreditorRequestQueries queries, DisputeContextPolicy disputes,
                               AccessScope accessScope) {
        this.queries = queries;
        this.disputes = disputes;
        this.accessScope = accessScope;
    }

    @Override
    public String id() {
        return "creditorrequest";
    }

    @Override
    public String label() {
        return "Mensagens dos credores";
    }

    @Override
    public boolean appliesTo(Actor actor) {
        return actor.isUser() && (actor.has(Permission.DISPUTE_MANAGE) || actor.has(Permission.DISPUTE_WORK));
    }

    @Override
    public List<PendingWorkItem> pendingFor(PendingWorkRequest request) {
        Actor actor = request.actor();
        boolean manage = actor.has(Permission.DISPUTE_MANAGE);
        Set<UUID> scope = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        Set<UUID> disputeIds = manage ? null : disputes.assignedToCurrentUser();
        PendingWorkCount count = queries.awaitingDisputeMessages(scope, disputeIds, request.today());
        PendingWorkItem.Builder item = PendingWorkItem.of(DISPUTE_MESSAGES, "Mensagens do credor sem resposta", count)
                .hint("Leia a mensagem na contestação e responda ao credor (ou faça o pedido formal).")
                .route(QUEUE_ROUTE).param("situacao", "AWAITING")
                .singleRoute(id -> "/cobranca/contestacoes/" + id).singleFragment(FRAGMENT);
        if (!manage) {
            item.param("minhas", "1");
        }
        return List.of(item.build());
    }
}
