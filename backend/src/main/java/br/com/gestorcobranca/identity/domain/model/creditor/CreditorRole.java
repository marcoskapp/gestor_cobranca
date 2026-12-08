package br.com.gestorcobranca.identity.domain.model.creditor;

import br.com.gestorcobranca.shared.security.Permission;

import java.util.EnumSet;
import java.util.Set;

import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_ACTIVITY_VIEW;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_DEBTOR_NAME_VIEW;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_DISPUTE_RESPOND;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_PAYMENT_REPORT;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_PORTAL_OVERVIEW;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_RECONCILIATION_EXPORT;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_REQUEST_SEND;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_TITLE_SUSPEND;
import static br.com.gestorcobranca.shared.security.Permission.CREDITOR_STATEMENT_RESPOND;

/**
 * Perfil da pessoa do credor no portal do credor (fixo em código — decisão 1396). As permissões são só do conjunto
 * {@link Permission#CREDITOR_ONLY}, resolvidas no servidor a cada requisição (nunca vão no token).
 */
public enum CreditorRole {

    /**
     * Gestão de recuperação: vê tudo e age em contestações e pagamentos; vê a atividade do time; baixa o arquivo de
     * baixas; vê o nome do devedor na ficha do título (Portal 2, decisão 1906); envia instruções à assessoria e é o
     * único perfil que suspende na hora a cobrança de um título ou caso (Portal 3, decisão 1936). Abre a ficha
     * "Devedor" (ADR 0020), como o Financeiro, o Jurídico e o Compliance (decisão do responsável, 08/12/2026).
     */
    GESTOR("Gestão de recuperação", EnumSet.of(CREDITOR_PORTAL_OVERVIEW, CREDITOR_DISPUTE_RESPOND, CREDITOR_PAYMENT_REPORT,
            CREDITOR_ACTIVITY_VIEW, CREDITOR_RECONCILIATION_EXPORT, CREDITOR_DEBTOR_NAME_VIEW, CREDITOR_REQUEST_SEND,
            CREDITOR_TITLE_SUSPEND, CREDITOR_DEBTOR_ANALYSIS_VIEW)),
    /**
     * Financeiro: aceita ou contesta a prestação de contas, informa pagamento direto, baixa o arquivo de baixas e vê o
     * nome do devedor na ficha do título e envia instruções à assessoria.
     */
    FINANCEIRO("Financeiro", EnumSet.of(CREDITOR_PORTAL_OVERVIEW, CREDITOR_STATEMENT_RESPOND, CREDITOR_PAYMENT_REPORT,
            CREDITOR_RECONCILIATION_EXPORT, CREDITOR_DEBTOR_NAME_VIEW, CREDITOR_REQUEST_SEND,
            CREDITOR_DEBTOR_ANALYSIS_VIEW)),
    /**
     * Jurídico: responde às contestações que aguardam o credor, vê o nome do devedor na ficha do título e envia
     * instruções à assessoria.
     */
    JURIDICO("Jurídico", EnumSet.of(CREDITOR_PORTAL_OVERVIEW, CREDITOR_DISPUTE_RESPOND, CREDITOR_DEBTOR_NAME_VIEW,
            CREDITOR_REQUEST_SEND, CREDITOR_DEBTOR_ANALYSIS_VIEW)),
    /**
     * Compliance: acompanha e vê a atividade dos usuários do próprio credor (sem o nome do devedor); lê os pedidos à
     * assessoria, sem enviar; abre a ficha "Devedor" sem o nome (ADR 0020).
     */
    COMPLIANCE("Compliance", EnumSet.of(CREDITOR_PORTAL_OVERVIEW, CREDITOR_ACTIVITY_VIEW, CREDITOR_DEBTOR_ANALYSIS_VIEW)),
    /** Só consulta (sem o nome do devedor). */
    LEITURA("Consulta", EnumSet.of(CREDITOR_PORTAL_OVERVIEW));

    private final String label;
    private final Set<Permission> permissions;

    CreditorRole(String label, Set<Permission> permissions) {
        this.label = label;
        this.permissions = Set.copyOf(permissions);
    }

    public String label() {
        return label;
    }

    public Set<Permission> permissions() {
        return permissions;
    }
}
