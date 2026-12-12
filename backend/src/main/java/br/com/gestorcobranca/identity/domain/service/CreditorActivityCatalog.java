package br.com.gestorcobranca.identity.domain.service;

import br.com.gestorcobranca.shared.logging.access.AccessEventType;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Lista branca de "Minha atividade" do portal do credor (fatia 7; RS-47 a RS-49): o que a pessoa do credor fez,
 * lido da auditoria ({@code shared.audit_event}, ator {@code CREDITOR}) e do log de acesso. Só o que está aqui aparece,
 * como um código curto e uma referência (tipo e id) — nunca o antes/depois, metadados, motivo, nome do ator, IP ou
 * sessão. Toda ação de auditoria com "creditor" no nome e todo tipo do log de acesso têm decisão explícita (incluído ou
 * excluído, com o motivo): {@code CreditorActivityCatalogTest} falha quando surge um sem decisão.
 */
public final class CreditorActivityCatalog {

    /** Código curto exposto ao portal (o texto em linguagem do credor fica na tela). */
    public enum Activity {
        STATEMENT_ACKNOWLEDGED, STATEMENT_CONTESTED, DISPUTE_RESPONDED, PAYMENT_REPORTED, SIGNED_IN, SIGNED_OUT,
        PASSWORD_CHANGED, MFA_ENROLLED, FILE_DOWNLOADED,
        /** Arquivo de baixas gerado no portal (SEG-20261202-13). */
        FILE_EXPORTED,
        /** Informou se recebeu o produto devolvido numa contestação (devolução de produto, fase C1). */
        DISPUTE_RETURN_REPORTED,
        /** Enviou mensagem à assessoria numa contestação (fase C2, decisão 1891). */
        DISPUTE_MESSAGE_SENT,
        /**
         * Consultou o nome do devedor na ficha do título (Portal 2, decisão 1910): só na aba do time, com a referência
         * ao título — nunca o nome.
         */
        DEBTOR_NAME_VIEWED,
        /**
         * Abriu a ficha "Devedor" a partir de um título (ADR 0020; decisão do responsável de 08/12/2026): só na aba do
         * time, como o nome, com a referência ao título âncora — nunca o devedor.
         */
        DEBTOR_ANALYSIS_VIEWED,
        /** Enviou uma instrução à assessoria (Portal 3): a referência é o pedido. */
        REQUEST_SENT,
        /** Escreveu num pedido já aberto (Portal 3). */
        REQUEST_MESSAGE_SENT,
        /** Suspendeu na hora a cobrança de um título (Portal 3): a referência é o título. */
        TITLE_SUSPENDED,
        /** Suspendeu na hora a cobrança do devedor na carteira (Portal 3): sem referência (o caso nunca sai ao credor). */
        CASE_SUSPENDED
    }

    /** Ações de auditoria da própria pessoa do credor que aparecem. */
    private static final Map<String, Activity> AUDIT = Map.of(
            "settlement_statement.acknowledged", Activity.STATEMENT_ACKNOWLEDGED,
            "settlement_statement.contested", Activity.STATEMENT_CONTESTED,
            "dispute.creditor_responded", Activity.DISPUTE_RESPONDED,
            "dispute.return_reported", Activity.DISPUTE_RETURN_REPORTED,
            "payment.creditor_portal_reported", Activity.PAYMENT_REPORTED,
            "creditor_request.message_sent", Activity.DISPUTE_MESSAGE_SENT,
            "creditor_request.opened", Activity.REQUEST_SENT,
            "creditor_request.instruction_message_sent", Activity.REQUEST_MESSAGE_SENT,
            "debt_title.suspended", Activity.TITLE_SUSPENDED,
            "collection_case.creditor_hold_placed", Activity.CASE_SUSPENDED);

    /**
     * Ações de auditoria com decisão de <b>não</b> aparecer: feitas pela assessoria ou pelo sistema sobre o credor ou
     * sobre a pessoa do credor (decisão da fatia 7: ações da assessoria ficam fora de "Minha atividade"), ou repetidas.
     */
    private static final Set<String> AUDIT_EXCLUDED = Set.of(
            // duplica payment.creditor_portal_reported (o mesmo informe gravado pelo caminho comum do payment)
            "payment.informed",
            // revisão, alocação e conciliação do pagamento (PaymentRecorder): ações da assessoria ou do sistema
            "payment.confirmed", "payment.rejected", "payment.reversed", "payment.reallocated", "payment.reconciled",
            "payment.approved",
            // suspensão do título pela carga do credor (H07 2b): gravada pelo processamento da carga (sistema)
            "debt_title.suspended_by_creditor_report",
            "payment_divergence.opened", "payment_divergence.resolved", "payment_instruction.created",
            // cadastro do credor, contatos de contestação e liberação do portal: ações da assessoria
            "creditor.created", "creditor.updated", "creditor.status_changed",
            "creditor_dispute_contact.created", "creditor_dispute_contact.updated", "creditor_dispute_contact.deactivated",
            "creditor_portal.enabled", "creditor_portal.disabled",
            // marca própria do credor no portal: cadastrada pela assessoria (ficha do credor)
            "creditor_portal.site_changed", "creditor_portal.logo_removed", "creditor_portal.site_copied_from_debtor",
            // aviso de eliminação ao credor (D01h): aberto e remetido pela assessoria (compliance)
            "creditor_erasure_notice.opened", "creditor_erasure_notice.notified",
            // convite, perfil, revogação e redefinição pela assessoria; ativação e senha gravadas no login (ator do
            // sistema) — a pessoa vê a ativação e a troca de senha pelo log de acesso (MFA_ENROLLED, PASSWORD_CHANGED)
            "creditor_user.invited", "creditor_user.invitation_issued", "creditor_user.invitation_resent",
            "creditor_user.invite_refused", "creditor_user.access_reset", "creditor_user.role_changed",
            "creditor_user.revoked", "creditor_user.activated", "creditor_user.password_changed",
            "creditor_user.password_reset_issued",
            // pedidos da assessoria ao credor e a autorização jurídica: ações da assessoria
            "dispute.creditor_requested", "dispute.creditor_request_cancelled", "dispute.creditor_request_overdue",
            "creditor_authorization.requested", "creditor_authorization.decided",
            // confirmação, recusa e substituição da declaração de recebimento (fase C1): ações da assessoria, ou, na
            // substituição pela nova declaração do credor (causa new_report), repetição de dispute.return_reported, que já
            // aparece; o credor vê o resultado na ficha da contestação
            "dispute.return_report_confirmed", "dispute.return_report_declined", "dispute.return_report_superseded",
            // mensagens do credor (fase C2): a resposta, a juntada como evidência (nos dois módulos), o registro do
            // pedido formal e o encerramento são da assessoria ou do sistema; a verificação de malware, a
            // anonimização e o apagamento pelo prazo de retenção são do sistema
            "creditor_request.message_answered", "creditor_request.document_attached",
            "dispute.creditor_document_attached", "creditor_request.formal_request_recorded", "creditor_request.closed",
            "creditor_request.document_released", "creditor_request.document_infected",
            "creditor_request.document_failed", "creditor_request.anonymized", "creditor_request.retention_erased",
            // instruções do credor (Portal 3): assumir, ciente, conclusão, recusa, reclassificação e a resposta são da
            // assessoria; a retomada (no dono e a mensagem do sistema no pedido) também
            "creditor_request.taken", "creditor_request.acknowledged", "creditor_request.completed",
            "creditor_request.declined", "creditor_request.triaged", "creditor_request.resumed",
            "collection_case.creditor_hold_released");

    /**
     * Tipos do log de acesso da própria pessoa que aparecem ({@code FILE_DOWNLOADED} e {@code DATA_EXPORTED} só com a
     * origem do portal: o arquivo de baixas, SEG-20261202-13).
     */
    private static final Map<AccessEventType, Activity> ACCESS = new EnumMap<>(Map.of(
            AccessEventType.LOGIN_SUCCESS, Activity.SIGNED_IN,
            AccessEventType.LOGOUT, Activity.SIGNED_OUT,
            AccessEventType.PASSWORD_CHANGED, Activity.PASSWORD_CHANGED,
            AccessEventType.MFA_ENROLLED, Activity.MFA_ENROLLED,
            AccessEventType.FILE_DOWNLOADED, Activity.FILE_DOWNLOADED,
            AccessEventType.DATA_EXPORTED, Activity.FILE_EXPORTED));

    /**
     * Tipos do log de acesso que aparecem <b>só na aba do time</b> ({@code CREDITOR_ACTIVITY_VIEW}) e só com a origem do
     * portal e um dos recursos de {@link #TEAM_SENSITIVE_RESOURCES}: a consulta do nome do devedor (Portal 2, decisão
     * 1910) e a abertura da ficha "Devedor" (ADR 0020). Outras leituras de dado sensível pela pessoa do credor continuam
     * fora.
     */
    private static final Set<AccessEventType> TEAM_ACCESS = EnumSet.of(AccessEventType.SENSITIVE_DATA_VIEWED);

    /** Recurso do nome do devedor na ficha do título. */
    public static final String TEAM_SENSITIVE_RESOURCE = "debtor_name";
    /** Recurso da abertura da ficha "Devedor" (ADR 0020). */
    public static final String DEBTOR_ANALYSIS_RESOURCE = "debtor_analysis";

    /** Recursos aceitos no {@code SENSITIVE_DATA_VIEWED} da aba do time e a atividade de cada um. */
    private static final Map<String, Activity> TEAM_SENSITIVE_RESOURCES = Map.of(
            TEAM_SENSITIVE_RESOURCE, Activity.DEBTOR_NAME_VIEWED,
            DEBTOR_ANALYSIS_RESOURCE, Activity.DEBTOR_ANALYSIS_VIEWED);

    /**
     * Tipos do log de acesso que não aparecem: falhas e recusas (segurança, investigadas pela assessoria), renovação de
     * sessão (ruído), eventos de outros atores (usuário interno, devedor, integração, plataforma).
     */
    private static final Set<AccessEventType> ACCESS_EXCLUDED = EnumSet.of(
            AccessEventType.LOGIN_FAILURE, AccessEventType.LOGIN_BLOCKED, AccessEventType.MFA_CHALLENGE,
            AccessEventType.MFA_SUCCESS, AccessEventType.MFA_FAILURE, AccessEventType.MFA_RESET,
            AccessEventType.TOKEN_REFRESHED, AccessEventType.TOKEN_REUSE_DETECTED, AccessEventType.SESSION_REVOKED,
            AccessEventType.SESSION_EXPIRED, AccessEventType.PASSWORD_RESET_REQUESTED,
            AccessEventType.PASSWORD_RESET_COMPLETED, AccessEventType.USER_CREATED, AccessEventType.USER_UPDATED,
            AccessEventType.USER_DISABLED, AccessEventType.USER_ENABLED, AccessEventType.USER_UNLOCKED,
            AccessEventType.ROLE_CHANGED, AccessEventType.PERMISSION_CHANGED, AccessEventType.SCOPE_CHANGED,
            AccessEventType.ACCESS_DENIED, AccessEventType.SCOPE_DENIED, AccessEventType.UNAUTHENTICATED,
            AccessEventType.PERSONAL_DATA_SEARCHED,
            AccessEventType.COMPENSATION_DATA_VIEWED, AccessEventType.WEBHOOK_REJECTED,
            AccessEventType.DISPUTE_LINK_REJECTED, AccessEventType.TERM_LINK_OPENED, AccessEventType.TERM_LINK_REJECTED,
            AccessEventType.MALWARE_DETECTED,
            AccessEventType.INBOUND_MAIL_REJECTED, AccessEventType.PORTAL_LOGIN_SUCCESS,
            AccessEventType.PORTAL_LOGIN_FAILURE, AccessEventType.PORTAL_CODE_REQUESTED,
            AccessEventType.PORTAL_LINK_ISSUED, AccessEventType.PORTAL_LOCKED, AccessEventType.PORTAL_LOGOUT,
            AccessEventType.PORTAL_SESSION_REVOKED, AccessEventType.PORTAL_SESSION_RESUMED,
            AccessEventType.PORTAL_PRIVACY_ACKNOWLEDGED,
            AccessEventType.RATE_LIMITED, AccessEventType.INTEGRATION_ENDPOINT_CHANGED,
            AccessEventType.SUPPORT_DATA_QUERIED, AccessEventType.SUPPORT_TICKET_OPENED,
            // a própria consulta da atividade do time não vira atividade (registro de quem consultou)
            AccessEventType.USER_DIRECTORY_QUERIED, AccessEventType.PUBLIC_API_REQUEST,
            AccessEventType.INTEGRATION_TOKEN_REJECTED, AccessEventType.INTEGRATION_TOKEN_CREATED,
            AccessEventType.INTEGRATION_TOKEN_REVOKED, AccessEventType.INTEGRATION_TOKEN_ROTATED,
            AccessEventType.PLATFORM_TENANT_DATA_VIEWED, AccessEventType.INTEGRATION_TOKEN_PAUSED,
            AccessEventType.INTEGRATION_TOKEN_RESUMED);

    /** Tipo do registro citado → referência exposta (lista branca; fora dela, sem referência). */
    private static final Map<String, String> REFERENCES = Map.of(
            "settlement_statement", "STATEMENT",
            "dispute", "DISPUTE",
            "payment", "PAYMENT",
            "statement_export", "STATEMENT_FILE",
            "dispute_evidence", "DISPUTE_DOCUMENT",
            "creditor_request", "REQUEST",
            "debt_title", "TITLE",
            // nome do devedor consultado na ficha do título e ficha "Devedor" aberta: a referência é o título
            // (resourceId), nunca o devedor
            TEAM_SENSITIVE_RESOURCE, "TITLE",
            DEBTOR_ANALYSIS_RESOURCE, "TITLE");

    /** Origem exigida no {@code FILE_DOWNLOADED} e no {@code DATA_EXPORTED} (feitos no portal do credor). */
    public static final String PORTAL_ORIGIN = "creditor_portal";

    private CreditorActivityCatalog() {
    }

    public static Optional<Activity> audit(String action) {
        return Optional.ofNullable(AUDIT.get(action));
    }

    public static Optional<Activity> access(AccessEventType type) {
        return Optional.ofNullable(ACCESS.get(type));
    }

    /** Referência do registro citado pela atividade (tipo exposto), ou vazio fora da lista branca. */
    public static Optional<String> reference(String entityType) {
        return Optional.ofNullable(entityType == null ? null : REFERENCES.get(entityType));
    }

    public static Set<String> auditActions() {
        return AUDIT.keySet();
    }

    public static Set<String> excludedAuditActions() {
        return AUDIT_EXCLUDED;
    }

    public static Set<AccessEventType> accessTypes() {
        return ACCESS.keySet();
    }

    /** Atividade dos tipos que aparecem só na aba do time ({@link #TEAM_ACCESS}), pelo recurso lido. */
    public static Optional<Activity> teamAccess(AccessEventType type, String resource) {
        return TEAM_ACCESS.contains(type) && resource != null
                ? Optional.ofNullable(TEAM_SENSITIVE_RESOURCES.get(resource)) : Optional.empty();
    }

    public static Set<AccessEventType> teamAccessTypes() {
        return TEAM_ACCESS;
    }

    /** Recursos do {@code SENSITIVE_DATA_VIEWED} que aparecem na aba do time. */
    public static Set<String> teamSensitiveResources() {
        return TEAM_SENSITIVE_RESOURCES.keySet();
    }

    public static Set<AccessEventType> excludedAccessTypes() {
        return ACCESS_EXCLUDED;
    }
}
