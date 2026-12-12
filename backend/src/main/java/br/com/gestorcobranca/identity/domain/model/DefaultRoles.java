package br.com.gestorcobranca.identity.domain.model;

import br.com.gestorcobranca.shared.security.Permission;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static br.com.gestorcobranca.shared.security.Permission.*;

/**
 * Perfis criados no provisionamento de cada assessoria (M01): administrador, gestor,
 * supervisor, operador, financeiro e auditor. As permissões podem ser ajustadas depois por quem
 * tem {@code ROLE_MANAGE}.
 * <p>
 * Remuneração variável: o gestor fecha períodos e ajusta extratos ({@code COMMISSION_STATEMENT_MANAGE});
 * o financeiro aprova ({@code COMMISSION_STATEMENT_APPROVE}). A segregação também é verificada em
 * tempo de execução (quem fecha ou ajusta não aprova), inclusive para o administrador, que tem ambas.
 * <p>
 * Negociação: perfis de alçada ({@code AUTHORITY_MANAGE}) são administrados pelo gestor e pelo
 * administrador; políticas de cobrança ({@code POLICY_MANAGE}) idem. Operadores consultam a
 * política ({@code POLICY_VIEW}) e simulam ({@code NEGOTIATION_SIMULATE}) dentro da própria alçada.
 * <p>
 * Contestações (docs/negocio/contestacoes.md §8): o operador trabalha as contestações atribuídas a ele
 * ({@code DISPUTE_WORK}: assumir as sem responsável, pedir documentos ao credor, registrar a resposta do credor,
 * resolver e responder ao devedor); o supervisor gerencia todas ({@code DISPUTE_MANAGE}: atribuir, redistribuir,
 * prazos por tipo, modelos e distribuição automática).
 * <p>
 * Jurídico (docs/design/juridico.md §B.5): o gestor conduz e aprova indicações; o jurídico interno
 * ({@code JURIDICO}) conduz os casos, aprova indicações, registra a autorização do credor e
 * consulta a dívida; o advogado de escritório parceiro ({@code ADVOGADO_PARCEIRO}) recebe somente
 * permissões do módulo legal, sem aprovar indicações, e o módulo restringe o acesso aos casos
 * atribuídos ao seu escritório além do escopo por credor.
 * <p>
 * Termo do acordo por credor (docs/tecnico/desenho/negociacao-e-alcadas.md, "Termo do acordo por credor"): o gestor e
 * o jurídico redigem o modelo ({@code AGREEMENT_TERM_TEMPLATE_MANAGE}); o jurídico e o administrador publicam e
 * aposentam ({@code AGREEMENT_TERM_TEMPLATE_PUBLISH}). Quem redigiu ou alterou a versão não a publica, inclusive o
 * administrador.
 * <p>
 * Prestação de contas (docs/tecnico/desenho/prestacao-de-contas.md §8): o financeiro mantém as regras de
 * comissão ({@code COMMISSION_MANAGE}), calcula, ajusta e envia demonstrativos ({@code SETTLEMENT_CLOSE}) e
 * registra repasses ({@code SETTLEMENT_TRANSFER}); o gestor aprova ({@code SETTLEMENT_APPROVE}). Quem calcula
 * ou pede ajuste não aprova, inclusive o administrador.
 * <p>
 * Importação (docs/tecnico/desenho/importacao.md §5): o gestor importa ({@code IMPORT_EXECUTE}) e aprova, como
 * segunda pessoa, efetivações acima do limite ({@code IMPORT_APPROVE}); quem enviou o arquivo ou pediu a efetivação
 * não aprova, inclusive o administrador.
 * <p>
 * Telefonia (docs/tecnico/desenho/telefonia.md §7): o operador liga, entra no discador e tabula
 * as próprias chamadas ({@code TELEPHONY_USE}); o supervisor acompanha operadores e chamadas,
 * opera campanhas de discagem e ouve gravações ({@code TELEPHONY_SUPERVISE},
 * {@code CALL_RECORDING_LISTEN}); o gestor configura contas, ramais e campanhas
 * ({@code TELEPHONY_MANAGE}).
 * <p>
 * Assistente de IA (docs/tecnico/desenho/assistente.md): o gestor configura políticas, modos e o
 * desligamento por carteira ({@code ASSISTANT_MANAGE}); supervisor e gestor revisam a trilha dos
 * turnos, avaliam a amostra e acompanham a qualidade ({@code ASSISTANT_REVIEW}).
 * <p>
 * Conformidade da operação (docs/tecnico/desenho/conformidade.md): o operador registra o marcador de vulnerabilidade
 * ({@code VULNERABILITY_REGISTER}, inclusive confirmando a sugestão do assistente) e as reclamações recebidas
 * ({@code COMPLAINT_REGISTER}); supervisor, gestor e compliance retiram marcadores e configuram os efeitos na oferta
 * ({@code VULNERABILITY_MANAGE}) e tratam as reclamações ({@code COMPLAINT_MANAGE}); só gestor e compliance (e o
 * administrador) veem a categoria do marcador ({@code VULNERABILITY_SENSITIVE_VIEW}, inclui saúde).
 * <p>
 * Menu por tarefa (docs/negocio/perfis-de-acesso.md, "Áreas de consulta"): ver um dado em outra tela não abre a área
 * que o administra. O operador vê o score no caso ({@code SCORING_VIEW}), usa a política no simulador
 * ({@code POLICY_VIEW}) e os nomes de credor e carteira nas listas ({@code CREDITOR_VIEW}, {@code PORTFOLIO_VIEW}),
 * mas só abre a área do score, as políticas e índices ou os cadastros de credores e carteiras quem tem a tarefa:
 * {@code SCORING_AREA_VIEW}, {@code POLICY_AREA_VIEW} e {@code ORGANIZATION_AREA_VIEW}. O supervisor consulta as
 * políticas (aprova propostas acima da alçada), mas não a área do score nem os cadastros.
 * <p>
 * API pública (docs/tecnico/desenho/api-publica.md §4): gestor e integrações criam, revogam e rotacionam tokens dos
 * credores ({@code PUBLIC_API_TOKEN_MANAGE}) — só com escopos cujas permissões o próprio perfil tem; o financeiro e o
 * gestor fecham e revisam extratos ({@code PUBLIC_API_BILLING_MANAGE}; os preços ficam no contrato do credor, com
 * {@code CONTRACT_MANAGE}); o auditor consulta tokens e consumo.
 * <p>
 * Classificação de desempenho (docs/tecnico/desenho/distribuicao-por-desempenho.md §6): o supervisor revê e ajusta
 * a das suas equipes ({@code TIER_REVIEW}, herdada pelo gestor); só o gestor (e o administrador) define os parâmetros
 * e apura ({@code TIER_MANAGE}) e publica a rodada inteira ({@code TIER_REVIEW} com {@code PERFORMANCE_VIEW_ALL}).
 * <p>
 * Margem por credor e carteira (docs/tecnico/desenho/margem-por-carteira.md §7): gestor, financeiro e auditor
 * consultam o painel e o relatório ({@code COST_VIEW}); só o financeiro (e o administrador) mantém tarifas, câmbio e
 * custos fixos ({@code COST_MANAGE}) e as faixas de custo de pessoas ({@code COST_RATE_MANAGE}). Nenhum perfil vê o
 * custo de uma pessoa: o painel mostra só o custo agregado.
 * <p>
 * Faturamento da plataforma (docs/negocio/api-publica.md §9): só o administrador da plataforma mantém a política de
 * cobrança de cada assessoria e fecha e revisa os extratos ({@code PLATFORM_BILLING_MANAGE}, exclusiva da plataforma,
 * com {@code PLATFORM_BILLING_VIEW}); na assessoria, só o administrador consulta, sem alterar, a cobrança da
 * plataforma pelo consumo da API ({@code TENANT_BILLING_VIEW}, que o perfil ADMIN recebe por ter todas as permissões
 * da assessoria). O administrador da plataforma também pausa, retoma e revoga tokens de integração de qualquer
 * assessoria para bloquear consumo indevido ({@code PLATFORM_API_TOKENS_MANAGE}, exclusiva da plataforma).
 */
public final class DefaultRoles {

    public static final String ADMIN = "ADMIN";
    public static final String GESTOR = "GESTOR";
    public static final String SUPERVISOR = "SUPERVISOR";
    public static final String OPERADOR = "OPERADOR";
    public static final String FINANCEIRO = "FINANCEIRO";
    public static final String AUDITOR = "AUDITOR";
    public static final String JURIDICO = "JURIDICO";
    public static final String ADVOGADO_PARCEIRO = "ADVOGADO_PARCEIRO";
    public static final String ANALISTA_CARTEIRA = "ANALISTA_CARTEIRA";
    public static final String ESTRATEGIA = "ESTRATEGIA";
    public static final String QUALIDADE = "QUALIDADE";
    public static final String COMPLIANCE = "COMPLIANCE";
    public static final String INTEGRACAO = "INTEGRACAO";
    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";

    public record Definition(String code, String name, String description, Set<Permission> permissions) {
    }

    private DefaultRoles() {
    }

    public static List<Definition> forTenant() {
        Set<Permission> admin = EnumSet.allOf(Permission.class);
        admin.removeAll(Permission.PLATFORM_ONLY);
        admin.removeAll(Permission.CREDITOR_ONLY);

        Set<Permission> operador = EnumSet.of(
                CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW,
                DEBTOR_VIEW, CASE_VIEW, CASE_WORK, INTERACTION_REGISTER, TASK_MANAGE,
                NEGOTIATION_SIMULATE, NEGOTIATION_PROPOSE, AGREEMENT_VIEW, AGREEMENT_FORMALIZE,
                PAYMENT_VIEW, PAYMENT_INSTRUCTION_CREATE, PAYMENT_REGISTER_EXTERNAL,
                MESSAGE_SEND, INBOX_VIEW, TELEPHONY_USE, ASSISTANT_USE, SCORING_VIEW, PERFORMANCE_VIEW_OWN,
                DISPUTE_WORK, VULNERABILITY_REGISTER, COMPLAINT_REGISTER, DEBTOR_QUALIFY, DEBTOR_QUALIFY_VIEW);

        Set<Permission> supervisor = EnumSet.copyOf(operador);
        supervisor.addAll(EnumSet.of(USER_VIEW, TEAM_MANAGE, CASE_ASSIGN, CASE_MANAGE, QUEUE_MANAGE, DISPUTE_MANAGE,
                NEGOTIATION_APPROVE, AGREEMENT_CANCEL, INBOX_MANAGE, CONTACT_RESTRICTION_MANAGE,
                CAMPAIGN_VIEW, DASHBOARD_VIEW, REPORT_VIEW, DEBTOR_MANAGE, IMPORT_VIEW, PERFORMANCE_VIEW_TEAM,
                QUALITY_EVALUATE, LEGAL_VIEW, TELEPHONY_SUPERVISE, CALL_RECORDING_LISTEN, ASSISTANT_REVIEW,
                POLICY_AREA_VIEW, VULNERABILITY_MANAGE, COMPLAINT_MANAGE, TIER_REVIEW, CREDITOR_REQUEST_MANAGE));

        Set<Permission> gestor = EnumSet.copyOf(supervisor);
        gestor.addAll(EnumSet.of(CREDITOR_MANAGE, CONTRACT_MANAGE, PORTFOLIO_MANAGE, POLICY_MANAGE, IMPORT_EXECUTE,
                DEBT_TITLE_MANAGE, TITLE_AMOUNT_ADJUST, TITLE_AMOUNT_APPROVE, COLLATERAL_MANAGE, PRESCRIPTION_MANAGE, SEGMENT_MANAGE, CAMPAIGN_MANAGE, CAMPAIGN_EXECUTE, EXPERIMENT_MANAGE,
                TEMPLATE_MANAGE, COMMISSION_VIEW, SETTLEMENT_VIEW, REPORT_EXPORT, SCORING_MANAGE,
                PORTAL_MANAGE, ACCESS_LOG_VIEW, DEBTOR_SENSITIVE_VIEW, PERFORMANCE_VIEW_ALL, COMMISSION_PLAN_MANAGE,
                TABULATION_MANAGE,
                COMMISSION_STATEMENT_MANAGE, AUTHORITY_MANAGE,
                LEGAL_MANAGE, LEGAL_AUTHORIZE, LEGAL_EXPENSE_MANAGE, TELEPHONY_MANAGE, SETTLEMENT_APPROVE,
                ASSISTANT_MANAGE, IMPORT_APPROVE,
                PUBLIC_API_TOKEN_VIEW, PUBLIC_API_TOKEN_MANAGE, PUBLIC_API_USAGE_VIEW, PUBLIC_API_BILLING_MANAGE,
                ORGANIZATION_AREA_VIEW, SCORING_AREA_VIEW, VULNERABILITY_SENSITIVE_VIEW, COST_VIEW, TIER_MANAGE,
                CREDITOR_PORTAL_MANAGE, AGREEMENT_TERM_TEMPLATE_MANAGE));

        Set<Permission> financeiro = EnumSet.of(
                CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW, DEBTOR_VIEW, CASE_VIEW, AGREEMENT_VIEW,
                PAYMENT_VIEW, PAYMENT_REGISTER_EXTERNAL, PAYMENT_REVIEW, PAYMENT_INSTRUCTION_CREATE, PAYMENT_REVERSE,
                RECONCILIATION_MANAGE, COMMISSION_VIEW, COMMISSION_MANAGE, SETTLEMENT_VIEW, SETTLEMENT_CLOSE,
                DASHBOARD_VIEW, REPORT_VIEW, REPORT_EXPORT, PERFORMANCE_VIEW_ALL, COMMISSION_STATEMENT_APPROVE,
                LEGAL_VIEW, LEGAL_EXPENSE_MANAGE, SETTLEMENT_TRANSFER, PUBLIC_API_USAGE_VIEW, PUBLIC_API_BILLING_MANAGE,
                TITLE_AMOUNT_ADJUST, TITLE_AMOUNT_APPROVE, ORGANIZATION_AREA_VIEW, POLICY_AREA_VIEW,
                COST_VIEW, COST_MANAGE, COST_RATE_MANAGE, DEBTOR_QUALIFY_VIEW);

        Set<Permission> auditor = EnumSet.of(
                USER_VIEW, ACCESS_LOG_VIEW, AUDIT_VIEW, CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW, IMPORT_VIEW,
                DEBTOR_VIEW, CASE_VIEW, AGREEMENT_VIEW, PAYMENT_VIEW, COMMISSION_VIEW, SETTLEMENT_VIEW,
                CAMPAIGN_VIEW, INBOX_VIEW, SCORING_VIEW, DASHBOARD_VIEW, REPORT_VIEW, PERFORMANCE_VIEW_ALL, LEGAL_VIEW,
                PUBLIC_API_TOKEN_VIEW, PUBLIC_API_USAGE_VIEW, ORGANIZATION_AREA_VIEW, POLICY_AREA_VIEW,
                SCORING_AREA_VIEW, COST_VIEW, DEBTOR_QUALIFY_VIEW);

        Set<Permission> juridico = EnumSet.of(
                CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW, DEBTOR_VIEW, CASE_VIEW, AGREEMENT_VIEW,
                COLLATERAL_MANAGE, PRESCRIPTION_MANAGE, DASHBOARD_VIEW,
                LEGAL_VIEW, LEGAL_MANAGE, LEGAL_AUTHORIZE, LEGAL_EXPENSE_MANAGE, ORGANIZATION_AREA_VIEW,
                POLICY_AREA_VIEW, DEBTOR_QUALIFY, DEBTOR_QUALIFY_VIEW, AGREEMENT_TERM_TEMPLATE_MANAGE,
                AGREEMENT_TERM_TEMPLATE_PUBLISH);

        Set<Permission> advogadoParceiro = EnumSet.of(LEGAL_VIEW, LEGAL_MANAGE, LEGAL_EXPENSE_MANAGE);

        // Carga e saneamento de carteiras: importação (sem aprovar a própria carga), títulos e devedores.
        Set<Permission> analistaCarteira = EnumSet.of(
                CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW, IMPORT_VIEW, IMPORT_EXECUTE,
                DEBTOR_VIEW, DEBTOR_MANAGE, DEBT_TITLE_MANAGE, COLLATERAL_MANAGE, CASE_VIEW, DASHBOARD_VIEW, REPORT_VIEW,
                ORGANIZATION_AREA_VIEW, POLICY_AREA_VIEW, DEBTOR_QUALIFY, DEBTOR_QUALIFY_VIEW);

        // Estratégia de cobrança: segmentos, réguas, testes A/B, templates e score, sem operar casos. Vê a situação da
        // empresa devedora para usá-la como critério de segmento e de fila (decisão 2061, do responsável).
        Set<Permission> estrategia = EnumSet.of(
                CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW, CASE_VIEW, AGREEMENT_VIEW, PAYMENT_VIEW,
                SEGMENT_MANAGE, CAMPAIGN_VIEW, CAMPAIGN_MANAGE, CAMPAIGN_EXECUTE, EXPERIMENT_MANAGE, TEMPLATE_MANAGE,
                SCORING_VIEW, SCORING_MANAGE, DASHBOARD_VIEW, REPORT_VIEW, REPORT_EXPORT, PERFORMANCE_VIEW_ALL,
                ORGANIZATION_AREA_VIEW, POLICY_AREA_VIEW, SCORING_AREA_VIEW, DEBTOR_QUALIFY_VIEW);

        // Monitoria e qualidade: avaliações, revisão do assistente e escuta de gravações.
        Set<Permission> qualidade = EnumSet.of(
                USER_VIEW, CREDITOR_VIEW, PORTFOLIO_VIEW, CASE_VIEW, DEBTOR_VIEW, AGREEMENT_VIEW, INBOX_VIEW,
                QUALITY_EVALUATE, ASSISTANT_REVIEW, CALL_RECORDING_LISTEN, PERFORMANCE_VIEW_ALL,
                DASHBOARD_VIEW, REPORT_VIEW, DEBTOR_QUALIFY_VIEW);

        // Compliance / encarregado de dados: restrições de contato, titulares (LGPD), retenção e trilhas.
        Set<Permission> compliance = EnumSet.of(
                USER_VIEW, CREDITOR_VIEW, PORTFOLIO_VIEW, POLICY_VIEW, DEBTOR_VIEW, DEBTOR_SENSITIVE_VIEW, CASE_VIEW,
                CONTACT_RESTRICTION_MANAGE, DATA_SUBJECT_REQUEST_MANAGE, RETENTION_MANAGE,
                VULNERABILITY_REGISTER, VULNERABILITY_MANAGE, VULNERABILITY_SENSITIVE_VIEW, COMPLAINT_REGISTER,
                COMPLAINT_MANAGE, ACCESS_LOG_VIEW, AUDIT_VIEW, INBOX_VIEW, DASHBOARD_VIEW, REPORT_VIEW, ORGANIZATION_AREA_VIEW,
                POLICY_AREA_VIEW, DEBTOR_QUALIFY_VIEW, DEBTOR_QUALIFY_MANAGE);

        // Integrações técnicas: canais, provedores e cargas automáticas; sem dados de devedores.
        Set<Permission> integracao = EnumSet.of(
                CREDITOR_VIEW, PORTFOLIO_VIEW, INTEGRATION_MANAGE, CHANNEL_MANAGE, IMPORT_VIEW, IMPORT_EXECUTE,
                PUBLIC_API_TOKEN_VIEW, PUBLIC_API_TOKEN_MANAGE, PUBLIC_API_USAGE_VIEW, ORGANIZATION_AREA_VIEW);

        return List.of(
                new Definition(ADMIN, "Administrador", "Acesso total à assessoria", admin),
                new Definition(GESTOR, "Gestor", "Gestão de credores, carteiras, estratégias e resultados", gestor),
                new Definition(SUPERVISOR, "Supervisor", "Coordenação de equipes, distribuição e aprovações", supervisor),
                new Definition(OPERADOR, "Operador", "Atendimento e negociação com devedores", operador),
                new Definition(FINANCEIRO, "Financeiro", "Pagamentos, conciliação, comissão e prestação de contas", financeiro),
                new Definition(AUDITOR, "Auditor", "Consulta e auditoria, somente leitura", auditor),
                new Definition(JURIDICO, "Jurídico", "Condução dos casos jurídicos, autorização do credor e custas",
                        juridico),
                new Definition(ADVOGADO_PARCEIRO, "Advogado parceiro",
                        "Advogado de escritório parceiro: somente os casos jurídicos atribuídos ao escritório",
                        advogadoParceiro),
                new Definition(ANALISTA_CARTEIRA, "Analista de carteiras",
                        "Importação e saneamento de carteiras, títulos, garantias e devedores", analistaCarteira),
                new Definition(ESTRATEGIA, "Estratégia de cobrança",
                        "Segmentos, réguas, testes A/B, templates e score de propensão", estrategia),
                new Definition(QUALIDADE, "Monitoria e qualidade",
                        "Avaliação de atendimentos, revisão do assistente de IA e escuta de gravações", qualidade),
                new Definition(COMPLIANCE, "Compliance e privacidade",
                        "Restrições de contato, titulares (LGPD), vulnerabilidade, reclamações, retenção e trilhas",
                        compliance),
                new Definition(INTEGRACAO, "Integrações",
                        "Canais, provedores e cargas automáticas, sem acesso a dados de devedores", integracao));
    }

    public static Definition platformAdmin() {
        return new Definition(PLATFORM_ADMIN, "Administrador da plataforma",
                "Provisionamento de assessorias, faturamento da plataforma, controle dos tokens de integração e operação "
                        + "da base do CNPJ",
                EnumSet.of(TENANT_MANAGE, PLATFORM_BILLING_VIEW, PLATFORM_BILLING_MANAGE, PLATFORM_API_TOKENS_MANAGE,
                        PLATFORM_COMPANY_REGISTRY_VIEW, PLATFORM_COMPANY_REGISTRY_MANAGE,
                        USER_VIEW, USER_MANAGE,
                        ROLE_MANAGE, ACCESS_LOG_VIEW, AUDIT_VIEW));
    }
}
