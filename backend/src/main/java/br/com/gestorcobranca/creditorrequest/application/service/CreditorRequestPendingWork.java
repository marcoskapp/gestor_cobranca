package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.InstructionQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.InstructionQueries.Visible;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Theme;
import br.com.gestorcobranca.creditorrequest.domain.service.RequestRouting;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkItem;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRequest;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkSource;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Pendências "Pedidos dos credores": as mensagens da contestação sem resposta (C2, decisão 1895) e, no Portal 3, um item
 * por tema das instruções, com quem age vindo do {@link RequestRouting} (permissão do tema ou o responsável do caso;
 * a triagem só conta os pedidos "Outro"). Um único item abre o pedido; mais de um abre a central filtrada.
 */
@Component
class CreditorRequestPendingWork implements PendingWorkSource {

    static final String DISPUTE_MESSAGES = "creditorrequest.dispute_messages";
    static final String SUSPENSIONS_TO_ACKNOWLEDGE = "creditorrequest.suspensions_to_acknowledge";
    static final String RESUME_REQUESTS = "creditorrequest.resume_requests";
    static final String INFORMATION = "creditorrequest.information";
    static final String DEBTOR_SITUATION = "creditorrequest.debtor_situation";
    static final String PORTFOLIO_SUSPENSION_REQUESTS = "creditorrequest.portfolio_suspension_requests";
    static final String TRIAGE = "creditorrequest.triage";
    static final String CENTRAL_ROUTE = "/pedidos-dos-credores";
    /** Âncora do bloco das mensagens na ficha da contestação (UX-03). */
    static final String FRAGMENT = "mensagens-do-credor";
    private static final Set<Permission> INSTRUCTION_PERMISSIONS = EnumSet.of(Permission.CASE_WORK,
            Permission.CASE_MANAGE, Permission.DEBT_TITLE_MANAGE, Permission.PORTFOLIO_MANAGE,
            Permission.VULNERABILITY_SENSITIVE_VIEW, Permission.CREDITOR_REQUEST_MANAGE);

    private final CreditorRequestQueries queries;
    private final InstructionQueries instructionQueries;
    private final InstructionLocations locations;
    private final RequestContextPolicy disputes;
    private final AccessScope accessScope;

    CreditorRequestPendingWork(CreditorRequestQueries queries, InstructionQueries instructionQueries,
                               InstructionLocations locations, DisputeContextPolicy disputes,
                               AccessScope accessScope) {
        this.queries = queries;
        this.instructionQueries = instructionQueries;
        this.locations = locations;
        this.disputes = disputes;
        this.accessScope = accessScope;
    }

    @Override
    public String id() {
        return "creditorrequest";
    }

    @Override
    public String label() {
        return "Pedidos dos credores";
    }

    @Override
    public boolean appliesTo(Actor actor) {
        return actor.isUser() && (disputeMessages(actor)
                || actor.permissions().stream().anyMatch(INSTRUCTION_PERMISSIONS::contains));
    }

    @Override
    public List<PendingWorkItem> pendingFor(PendingWorkRequest request) {
        Actor actor = request.actor();
        Set<UUID> scope = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        List<PendingWorkItem> items = new ArrayList<>();
        if (disputeMessages(actor)) {
            boolean manage = actor.has(Permission.DISPUTE_MANAGE);
            Set<UUID> disputeIds = manage ? null : disputes.assignedToCurrentUser();
            PendingWorkCount count = queries.awaitingDisputeMessages(scope, disputeIds, request.today());
            PendingWorkItem.Builder item = PendingWorkItem.of(DISPUTE_MESSAGES, "Mensagens do credor sem resposta",
                            count)
                    .hint("Leia a mensagem na contestação e responda ao credor (ou faça o pedido formal).")
                    .route(CENTRAL_ROUTE).param("tema", "DISPUTE_MESSAGE").param("situacao", "AWAITING")
                    .singleRoute(id -> "/cobranca/contestacoes/" + id).singleFragment(FRAGMENT);
            if (!manage) {
                item.param("minhas", "1");
            }
            items.add(item.build());
        }
        instruction(items, actor, scope, request, SUSPENSIONS_TO_ACKNOWLEDGE, "Suspensões pedidas pelo credor",
                "O credor suspendeu a cobrança na hora: confira e marque \"Ciente\".", Theme.SUSPEND,
                EnumSet.of(ContextType.TITLE, ContextType.CASE), true, "TO_ACKNOWLEDGE");
        instruction(items, actor, scope, request, RESUME_REQUESTS, "Pedidos de retomada da cobrança",
                "Retome a cobrança no título, no caso ou na carteira e conclua o pedido.", Theme.RESUME,
                EnumSet.allOf(ContextType.class), false, null);
        instruction(items, actor, scope, request, INFORMATION, "Informações do credor",
                "Leia a informação do credor e marque \"Ciente\".", Theme.INFORMATION,
                EnumSet.allOf(ContextType.class), false, null);
        instruction(items, actor, scope, request, DEBTOR_SITUATION, "Situação do devedor informada pelo credor",
                "Avalie a situação informada (vulnerabilidade, falecimento, recuperação judicial, superendividamento) e marque \"Ciente\".",
                Theme.DEBTOR_SITUATION, EnumSet.allOf(ContextType.class), false, null);
        instruction(items, actor, scope, request, PORTFOLIO_SUSPENSION_REQUESTS,
                "Pedidos de suspensão de carteira ou credor",
                "Avalie a mudança de regra pedida pelo credor e conclua ou recuse.", Theme.SUSPEND,
                EnumSet.of(ContextType.PORTFOLIO, ContextType.CREDITOR), false, null);
        instruction(items, actor, scope, request, TRIAGE, "Pedidos do credor para triagem",
                "Leia o pedido e responda, conclua ou reclassifique para o tema certo.", Theme.OTHER,
                EnumSet.allOf(ContextType.class), false, null);
        return items;
    }

    /**
     * Item de um tema: conta só onde o ator age (permissão do tema ou responsável do caso), nunca o que só lê.
     *
     * @param situation filtro da central quando há mais de um (nulo = abertos)
     */
    private void instruction(List<PendingWorkItem> items, Actor actor, Set<UUID> scope, PendingWorkRequest request,
                             String type, String label, String hint, Theme theme, Set<ContextType> locationsOf,
                             boolean toAcknowledge, String situation) {
        RequestRouting.Visibility v = RequestRouting.visibility(actor.permissions(), List.of(theme));
        Set<String> wanted = locationsOf.stream().map(l -> RequestRouting.key(theme, l)).collect(Collectors.toSet());
        Set<String> managed = v.managed().stream().filter(wanted::contains).collect(Collectors.toSet());
        Set<String> asAssignee = v.asAssignee().stream().filter(wanted::contains).collect(Collectors.toSet());
        if (managed.isEmpty() && asAssignee.isEmpty()) {
            return;
        }
        Set<UUID> cases = asAssignee.isEmpty() ? Set.of() : locations.activeCasesOfCurrentUser();
        PendingWorkCount count = instructionQueries.pending(new Visible(managed, asAssignee, cases), scope,
                toAcknowledge, request.today());
        PendingWorkItem.Builder item = PendingWorkItem.of(type, label, count).hint(hint)
                .route(CENTRAL_ROUTE).param("tema", theme.name())
                .singleRoute(id -> CENTRAL_ROUTE + "/" + id);
        item.param("situacao", situation == null ? "OPEN" : situation);
        items.add(item.build());
    }

    private static boolean disputeMessages(Actor actor) {
        return actor.has(Permission.DISPUTE_MANAGE) || actor.has(Permission.DISPUTE_WORK);
    }
}
