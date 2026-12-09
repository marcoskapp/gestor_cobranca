package br.com.gestorcobranca.shared.security;

/**
 * Catálogo de permissões do sistema. Perfis (roles) são conjuntos configuráveis destas
 * permissões por tenant. Endpoints e casos de uso exigem permissões, nunca nomes de perfil.
 * <p>
 * Uso em controllers: {@code @PreAuthorize("hasAuthority('CASE_WORK')")}.
 * Novas permissões devem ser adicionadas aqui e aos perfis padrão em
 * {@code identity.domain.model.DefaultRoles}.
 */
public enum Permission {

    // Plataforma (somente operador do SaaS)
    TENANT_MANAGE("Gerenciar assessorias (plataforma)"),
    PLATFORM_BILLING_VIEW("Consultar o faturamento da plataforma de todas as assessorias (consumo da API, posição e extratos)"),
    PLATFORM_BILLING_MANAGE("Manter a política de cobrança da plataforma por assessoria e fechar e revisar os extratos da plataforma"),
    PLATFORM_API_TOKENS_MANAGE("Pausar, retomar e revogar tokens de integração de qualquer assessoria (plataforma)"),
    PLATFORM_COMPANY_REGISTRY_VIEW("Consultar o andamento da base aberta do CNPJ (plataforma)"),
    PLATFORM_COMPANY_REGISTRY_MANAGE("Liberar mês recusado, voltar ao mês anterior e tentar de novo a carga da base aberta do CNPJ (plataforma)"),

    // Administração da assessoria
    ORG_SETTINGS_MANAGE("Configurar assessoria e unidades"),
    USER_VIEW("Consultar usuários"),
    USER_MANAGE("Gerenciar usuários"),
    ROLE_MANAGE("Gerenciar perfis e permissões"),
    TEAM_MANAGE("Gerenciar equipes"),
    ACCESS_LOG_VIEW("Consultar log de acesso"),
    AUDIT_VIEW("Consultar trilha de auditoria"),
    INTEGRATION_MANAGE("Configurar integrações e provedores"),

    // API pública de integração dos credores (módulo publicapi)
    PUBLIC_API_TOKEN_VIEW("Consultar tokens de integração da API pública"),
    PUBLIC_API_TOKEN_MANAGE("Criar, revogar e rotacionar tokens de integração da API pública"),
    PUBLIC_API_USAGE_VIEW("Consultar consumo e extratos da API pública"),
    PUBLIC_API_BILLING_MANAGE("Fechar e revisar extratos de consumo da API pública"),
    TENANT_BILLING_VIEW("Consultar a cobrança da plataforma à assessoria pelo consumo da API (posição, política e extratos)"),

    // Credores e carteiras
    CREDITOR_VIEW("Consultar credores"),
    CREDITOR_MANAGE("Gerenciar credores"),
    CREDITOR_PORTAL_MANAGE("Liberar o portal do credor e gerenciar os usuários do credor (convidar, mudar perfil, revogar)"),
    CONTRACT_MANAGE("Gerenciar contratos de prestação de serviço"),
    PORTFOLIO_VIEW("Consultar carteiras"),
    PORTFOLIO_MANAGE("Gerenciar carteiras"),
    POLICY_VIEW("Consultar políticas de cobrança e negociação"),
    POLICY_MANAGE("Gerenciar políticas de cobrança e negociação"),
    // Áreas de consulta (menu por tarefa, decisão D6 da revisão de produto de 11/2026): abrem as telas da área; os
    // dados continuam protegidos pelas permissões de consulta acima, que outras telas usam sem abrir a área
    ORGANIZATION_AREA_VIEW("Abrir as telas de credores e carteiras (os nomes nas demais telas não dependem desta permissão)"),
    POLICY_AREA_VIEW("Abrir as telas de políticas de cobrança e índices de correção (o simulador e as propostas não dependem desta permissão)"),

    // Ingestão
    IMPORT_VIEW("Consultar importações"),
    IMPORT_EXECUTE("Importar carteiras e títulos"),
    IMPORT_APPROVE("Aprovar importações acima do limite (segunda pessoa, segregado de quem envia e efetiva)"),

    // Devedores e dívidas
    DEBTOR_VIEW("Consultar devedores"),
    DEBTOR_MANAGE("Editar devedores e contatos"),
    DEBTOR_SENSITIVE_VIEW("Visualizar dados pessoais sem máscara"),
    DEBTOR_QUALIFY("Registrar a verificação pública de empresa devedora"),
    DEBTOR_QUALIFY_VIEW("Ver a situação da empresa devedora (acesso registrado)"),
    DEBTOR_QUALIFY_MANAGE("Configurar a qualificação de empresas devedoras (base legal)"),
    DEBT_TITLE_MANAGE("Suspender, cancelar e ajustar títulos"),
    TITLE_AMOUNT_ADJUST("Corrigir manualmente o valor do título (até o limite; acima, pede aprovação)"),
    TITLE_AMOUNT_APPROVE("Aprovar correções de valor de título pedidas por outra pessoa e definir o limite"),
    COLLATERAL_MANAGE("Gerenciar garantias, avaliações e partes da obrigação (coobrigados)"),
    PRESCRIPTION_MANAGE("Classificar a natureza do título e registrar interrupções de prescrição"),

    // Operação de cobrança
    CASE_VIEW("Consultar casos de cobrança"),
    CASE_WORK("Trabalhar casos de cobrança"),
    CASE_ASSIGN("Distribuir e reatribuir casos"),
    CASE_MANAGE("Suspender, encaminhar ao jurídico e encerrar casos"),
    QUEUE_MANAGE("Configurar filas e parâmetros da operação de cobrança"),
    TABULATION_MANAGE("Configurar tabulações de interação"),
    INTERACTION_REGISTER("Registrar interações e tabulações"),
    TASK_MANAGE("Gerenciar tarefas e retornos"),
    DISPUTE_MANAGE("Gerenciar contestações"),
    CREDITOR_REQUEST_MANAGE("Pedidos dos credores: triagem, reclassificação e acompanhamento das instruções (sem os temas de conformidade)"),
    DISPUTE_WORK("Trabalhar as contestações atribuídas a si"),

    // Negociação e acordos
    NEGOTIATION_SIMULATE("Simular negociações"),
    NEGOTIATION_PROPOSE("Registrar propostas"),
    NEGOTIATION_APPROVE("Aprovar propostas fora da alçada"),
    AUTHORITY_MANAGE("Gerenciar perfis de alçada de negociação e sua atribuição"),
    AGREEMENT_VIEW("Consultar acordos"),
    AGREEMENT_FORMALIZE("Formalizar acordos"),
    AGREEMENT_CANCEL("Cancelar acordos"),
    AGREEMENT_TERM_TEMPLATE_MANAGE("Redigir o modelo do termo de acordo de cada credor (rascunho e prévia)"),
    AGREEMENT_TERM_TEMPLATE_PUBLISH("Revisar e publicar ou aposentar o modelo do termo de acordo (não publica o que redigiu)"),

    // Pagamentos
    PAYMENT_VIEW("Consultar pagamentos"),
    PAYMENT_REGISTER_EXTERNAL("Registrar pagamento externo"),
    PAYMENT_REVIEW("Revisar pagamentos informados"),
    PAYMENT_INSTRUCTION_CREATE("Gerar Pix, boleto e link de pagamento"),
    PAYMENT_REVERSE("Registrar estornos"),
    RECONCILIATION_MANAGE("Conciliar pagamentos e divergências"),

    // Comissão e prestação de contas
    COMMISSION_VIEW("Consultar comissões"),
    COMMISSION_MANAGE("Gerenciar regras de comissão"),
    SETTLEMENT_VIEW("Consultar demonstrativos"),
    SETTLEMENT_CLOSE("Fechar e enviar demonstrativos"),
    SETTLEMENT_APPROVE("Aprovar demonstrativos e ajustes da prestação de contas (segregado de quem calcula)"),
    SETTLEMENT_TRANSFER("Registrar repasses ao credor e recebimentos do credor"),

    // Desempenho e remuneração variável dos negociadores (módulo incentive)
    PERFORMANCE_VIEW_OWN("Consultar os próprios indicadores e extratos de comissão"),
    PERFORMANCE_VIEW_TEAM("Consultar indicadores e extratos da equipe"),
    PERFORMANCE_VIEW_ALL("Consultar indicadores e extratos de todos os negociadores"),
    COMMISSION_PLAN_MANAGE("Criar, publicar e simular planos de comissão de negociadores"),
    COMMISSION_STATEMENT_MANAGE("Fechar período, resolver contestações e ajustar extratos"),
    COMMISSION_STATEMENT_APPROVE("Aprovar e exportar extratos de comissão (financeiro)"),
    QUALITY_EVALUATE("Registrar monitorias de qualidade e ocorrências de conduta"),
    TIER_MANAGE("Definir os parâmetros da classificação de desempenho e apurar uma rodada"),
    TIER_REVIEW("Revisar e ajustar a classificação de desempenho no seu escopo e publicá-la (com visão de todos)"),

    // Comunicação
    MESSAGE_SEND("Enviar mensagens"),
    INBOX_VIEW("Consultar caixa de entrada"),
    INBOX_MANAGE("Atribuir e encerrar conversas"),
    TEMPLATE_MANAGE("Gerenciar templates"),
    CHANNEL_MANAGE("Configurar canais de comunicação"),

    // Campanhas
    SEGMENT_MANAGE("Gerenciar segmentos"),
    CAMPAIGN_VIEW("Consultar campanhas"),
    CAMPAIGN_MANAGE("Gerenciar campanhas e réguas"),
    CAMPAIGN_EXECUTE("Ativar, pausar e reprocessar campanhas"),
    EXPERIMENT_MANAGE("Gerenciar testes A/B"),

    // Compliance
    CONTACT_RESTRICTION_MANAGE("Gerenciar bloqueios e opt-out"),
    DATA_SUBJECT_REQUEST_MANAGE("Atender solicitações de titulares (LGPD)"),
    RETENTION_MANAGE("Gerenciar retenção e descarte"),
    VULNERABILITY_REGISTER("Registrar marcador de vulnerabilidade do devedor e confirmar as sugestões do assistente"),
    VULNERABILITY_SENSITIVE_VIEW("Ver a categoria do marcador de vulnerabilidade (inclui saúde, dado sensível; acesso registrado)"),
    VULNERABILITY_MANAGE("Retirar marcadores de vulnerabilidade, ver a categoria sensível e configurar os efeitos na oferta"),
    COMPLAINT_REGISTER("Registrar reclamações recebidas (Procon, consumidor.gov.br, Bacen, ouvidoria, Reclame Aqui)"),
    COMPLAINT_MANAGE("Tratar reclamações: responsável, resposta, encerramento e prazos por canal"),

    // Telefonia
    TELEPHONY_USE("Usar telefonia: clique para ligar, presença no discador e tabulação das próprias chamadas"),
    TELEPHONY_SUPERVISE("Acompanhar operadores e chamadas, operar campanhas de discagem e forçar saída"),
    TELEPHONY_MANAGE("Configurar telefonia, ramais e campanhas de discagem"),
    CALL_RECORDING_LISTEN("Ouvir e baixar gravações de chamadas (acesso registrado)"),

    // Portal de autonegociação
    PORTAL_MANAGE("Configurar portal de autonegociação"),

    // Score
    SCORING_VIEW("Consultar score de propensão"),
    SCORING_MANAGE("Gerenciar modelos de score"),
    SCORING_AREA_VIEW("Abrir a área do score: modelos, execuções, monitoramento, decisões e parâmetros (o score do caso não depende desta permissão)"),

    // IA
    ASSISTANT_USE("Usar assistente de IA"),
    ASSISTANT_MANAGE("Configurar assistente de IA: políticas, modos, prompts e desligamento por carteira"),
    ASSISTANT_REVIEW("Revisar conversas do assistente de IA: trilha dos turnos, avaliação por amostragem e métricas de qualidade"),

    // Jurídico (módulo legal)
    LEGAL_VIEW("Consultar casos jurídicos, processos, prazos e audiências"),
    LEGAL_MANAGE("Conduzir casos jurídicos: triagem, viabilidade, medidas, processos, prazos e audiências"),
    LEGAL_AUTHORIZE("Aprovar indicações ao jurídico e registrar a autorização do credor"),
    LEGAL_EXPENSE_MANAGE("Registrar e gerir custas e despesas jurídicas"),

    // Gestão e relatórios
    DASHBOARD_VIEW("Consultar painéis"),
    REPORT_VIEW("Consultar relatórios"),
    REPORT_EXPORT("Exportar relatórios"),

    // Custos operacionais e margem por credor e carteira (módulo costing)
    COST_VIEW("Consultar o painel e o relatório de margem por credor e carteira e os cadastros de custo"),
    COST_MANAGE("Manter tarifas de canal, câmbio, custos fixos e rateio e reapurar os custos"),
    COST_RATE_MANAGE("Manter as faixas de custo de pessoas e a faixa de cada usuário"),

    // Portal do credor (ADR 0011): só a pessoa do credor recebe — nenhum perfil da assessoria, o assistente ou a
    // integração (CREDITOR_ONLY)
    CREDITOR_PORTAL_OVERVIEW("Portal do credor: consultar a visão geral, a prestação de contas e as contestações do credor"),
    CREDITOR_STATEMENT_RESPOND("Portal do credor: aceitar ou contestar a prestação de contas"),
    CREDITOR_DISPUTE_RESPOND("Portal do credor: responder às contestações que aguardam o credor"),
    CREDITOR_PAYMENT_REPORT("Portal do credor: informar pagamento feito direto ao credor"),
    CREDITOR_ACTIVITY_VIEW("Portal do credor: consultar a atividade dos usuários do próprio credor"),
    CREDITOR_RECONCILIATION_EXPORT("Portal do credor: baixar o arquivo de baixas para conciliação no sistema do credor"),
    CREDITOR_DEBTOR_NAME_VIEW("Portal do credor: ver o nome do devedor na ficha do título (com limite diário e registro)"),
    CREDITOR_REQUEST_SEND("Portal do credor: enviar instruções e pedidos à assessoria e responder às perguntas dela"),
    CREDITOR_TITLE_SUSPEND("Portal do credor: suspender na hora a cobrança de um título ou caso (com nova verificação do MFA e limite diário)"),
    CREDITOR_DEBTOR_ANALYSIS_VIEW("Portal do credor: abrir a ficha do devedor com os títulos e a linha do tempo no credor (com limite diário e registro)");

    /**
     * Permissões exclusivas do operador da plataforma SaaS: só o perfil de sistema {@code PLATFORM_ADMIN} do tenant da
     * plataforma as recebe; nenhum perfil de assessoria, o assistente de IA ou um token de integração.
     */
    public static final java.util.Set<Permission> PLATFORM_ONLY = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(TENANT_MANAGE, PLATFORM_BILLING_VIEW, PLATFORM_BILLING_MANAGE,
                    PLATFORM_API_TOKENS_MANAGE, PLATFORM_COMPANY_REGISTRY_VIEW, PLATFORM_COMPANY_REGISTRY_MANAGE));

    /**
     * Permissões exclusivas da pessoa do credor no portal do credor ({@code Actor.ActorType.CREDITOR}): nenhum perfil de
     * assessoria (nem o administrador), o assistente de IA, o ator de sistema ou um token de integração as recebe
     * (invariante no construtor do {@code Actor}). As ações do credor exigem também o tipo do ator, como defesa em
     * profundidade.
     */
    public static final java.util.Set<Permission> CREDITOR_ONLY = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(CREDITOR_PORTAL_OVERVIEW, CREDITOR_STATEMENT_RESPOND, CREDITOR_DISPUTE_RESPOND,
                    CREDITOR_PAYMENT_REPORT, CREDITOR_ACTIVITY_VIEW, CREDITOR_RECONCILIATION_EXPORT,
                    CREDITOR_DEBTOR_NAME_VIEW, CREDITOR_REQUEST_SEND, CREDITOR_TITLE_SUSPEND,
                    CREDITOR_DEBTOR_ANALYSIS_VIEW));

    private final String description;

    Permission(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    public boolean isPlatformOnly() {
        return PLATFORM_ONLY.contains(this);
    }

    public boolean isCreditorOnly() {
        return CREDITOR_ONLY.contains(this);
    }
}
