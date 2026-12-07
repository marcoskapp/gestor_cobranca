package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.DebtProperties;
import br.com.gestorcobranca.debt.application.port.out.CompanyRegistryAlertQueries;
import br.com.gestorcobranca.debt.application.port.out.DebtPendingWorkQueries;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkItem;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRequest;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkSource;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pendências do debt: correções de valor de título aguardando aprovação (quem pediu não vê o próprio pedido), aumento
 * do limite de correção aguardando a confirmação de outra pessoa (só enquanto a proposta não vence) e divergências entre a
 * correção e a carga do credor (mesmos critérios de {@code TitleAmountAdjustmentService}), estornos em conferência e
 * alertas da Receita da qualificação de empresas (F2.2b).
 */
@Component
class DebtPendingWork implements PendingWorkSource {

    static final String AMOUNT_APPROVALS = "debt.amount_adjustment_approvals";
    static final String AMOUNT_DIVERGENCES = "debt.amount_divergences";
    static final String THRESHOLD_PROPOSAL = "debt.amount_threshold_proposal";
    static final String REVERSAL_HOLDS = "debt.reversal_holds";
    static final String REGISTRY_ALERTS = "debt.company_registry_alerts";

    private final DebtPendingWorkQueries queries;
    private final AccessScope accessScope;
    private final DebtProperties properties;
    private final Clock clock;
    private final CompanyRegistryAlertQueries alertQueries;

    DebtPendingWork(DebtPendingWorkQueries queries, AccessScope accessScope, DebtProperties properties, Clock clock,
                    CompanyRegistryAlertQueries alertQueries) {
        this.alertQueries = alertQueries;
        this.queries = queries;
        this.accessScope = accessScope;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public String id() {
        return "debt";
    }

    @Override
    public String label() {
        return "Títulos";
    }

    @Override
    public boolean appliesTo(Actor actor) {
        return actor.has(Permission.TITLE_AMOUNT_APPROVE) || actor.has(Permission.TITLE_AMOUNT_ADJUST)
                || (actor.has(Permission.PAYMENT_REVIEW) && actor.type() == Actor.ActorType.USER)
                || reviewsRegistryAlerts(actor);
    }

    /** Quem revisa os alertas da Receita: registra o marcador ou devolve títulos, e vê a situação da empresa. */
    private static boolean reviewsRegistryAlerts(Actor actor) {
        return (actor.has(Permission.DEBTOR_MANAGE) || actor.has(Permission.DEBT_TITLE_MANAGE))
                && actor.has(Permission.DEBTOR_QUALIFY_VIEW) && actor.has(Permission.DEBTOR_VIEW);
    }

    @Override
    public List<PendingWorkItem> pendingFor(PendingWorkRequest request) {
        Actor actor = request.actor();
        Set<UUID> scope = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        List<PendingWorkItem> items = new ArrayList<>();
        if (actor.has(Permission.TITLE_AMOUNT_APPROVE)) {
            items.add(PendingWorkItem.of(AMOUNT_APPROVALS, "Correções de valor de título para aprovar",
                            queries.amountApprovals(scope, actor.id()))
                    .hint("Confira o motivo, a evidência e os componentes; aprove ou recuse com o motivo.")
                    .route("/titulos/correcoes-de-valor").param("aba", "aprovacoes")
                    .singleRoute(id -> "/titulos/" + id)
                    .build());
        }
        // o limite vale para toda a assessoria: confirma quem aprova, vê todos os credores e não propôs
        if (actor.has(Permission.TITLE_AMOUNT_APPROVE) && accessScope.hasAllCreditors()) {
            items.add(PendingWorkItem.of(THRESHOLD_PROPOSAL, "Aumento do limite de correção de valor para confirmar",
                            queries.thresholdProposal(actor.id(),
                                    Instant.now(clock).minus(properties.amountAdjustment().proposalValidity())))
                    .hint("Outra pessoa propôs aumentar o limite para aplicar reduções sem segunda pessoa; confirme se concordar.")
                    .route("/titulos/correcoes-de-valor").param("aba", "limite")
                    .build());
        }
        if (actor.has(Permission.TITLE_AMOUNT_ADJUST)) {
            items.add(PendingWorkItem.of(AMOUNT_DIVERGENCES, "Cargas do credor diferentes do valor corrigido",
                            queries.amountDivergences(scope))
                    .hint("Mantenha a correção ou aceite o valor do credor, com o motivo.")
                    .route("/titulos/correcoes-de-valor").param("aba", "divergencias")
                    .singleRoute(id -> "/titulos/" + id)
                    .build());
        }
        // estornos de pagamento recebido pelo credor (H07 parte 3): quem estornou ou informou não vê (não pode liberar);
        // nunca vence sozinha — "vencida" depois de app.debt.reversal-hold.overdue-after, para o alerta
        if (actor.has(Permission.PAYMENT_REVIEW) && actor.type() == Actor.ActorType.USER) {
            items.add(PendingWorkItem.of(REVERSAL_HOLDS, "Estornos de pagamento ao credor para conferir",
                            queries.reversalHolds(scope, actor.id(),
                                    Instant.now(clock).minus(properties.reversalHold().overdueAfter())))
                    .hint("Confira com o credor se o valor está em aberto antes de liberar a cobrança.")
                    .route("/pagamentos/baixas-do-credor").param("aba", "estornos")
                    .build());
        }
        // alertas da Receita (qualificação F2.2b, decisão 1772): pendência prioritária para revisão humana
        if (reviewsRegistryAlerts(actor)) {
            items.add(PendingWorkItem.of(REGISTRY_ALERTS, "Empresas com alerta da Receita", alertQueries.pending(scope))
                    .hint("Na ficha: registre a recuperação judicial ou falência, peça ao credor a devolução dos títulos ou, se não houver o que fazer, dispense com o motivo (quem tem acesso a todos os credores).")
                    .route("/devedores/alertas-receita")
                    .singleRoute(id -> "/devedores/" + id)
                    .build());
        }
        return items;
    }
}
