package br.com.gestorcobranca.shared.logging.access;

/** Tipos de evento de acesso e segurança registrados para rastreabilidade. */
public enum AccessEventType {
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    LOGIN_BLOCKED,
    MFA_CHALLENGE,
    MFA_SUCCESS,
    MFA_FAILURE,
    MFA_ENROLLED,
    MFA_RESET,
    TOKEN_REFRESHED,
    TOKEN_REUSE_DETECTED,
    LOGOUT,
    SESSION_REVOKED,
    SESSION_EXPIRED,
    PASSWORD_CHANGED,
    PASSWORD_RESET_REQUESTED,
    PASSWORD_RESET_COMPLETED,
    USER_CREATED,
    USER_UPDATED,
    USER_DISABLED,
    USER_ENABLED,
    USER_UNLOCKED,
    ROLE_CHANGED,
    PERMISSION_CHANGED,
    SCOPE_CHANGED,
    /** Requisição autenticada negada por permissão. */
    ACCESS_DENIED,
    /** Tentativa de acessar recurso de credor fora do escopo. */
    SCOPE_DENIED,
    /** Requisição sem autenticação válida em endpoint protegido. */
    UNAUTHENTICATED,
    /** Visualização de dado pessoal sem máscara (documento, contato). */
    SENSITIVE_DATA_VIEWED,
    /**
     * Busca de devedor por dado pessoal completo (CPF/CNPJ ou telefone) na busca rápida: critério, quantidade e ids
     * devolvidos — nunca o termo buscado.
     */
    PERSONAL_DATA_SEARCHED,
    /** Consulta a remuneração (extrato, razão ou simulação de comissão) de outro usuário. */
    COMPENSATION_DATA_VIEWED,
    /** Exportação de dados (relatórios, evidências). */
    DATA_EXPORTED,
    /** Download de arquivo armazenado (termos, evidências, importações). */
    FILE_DOWNLOADED,
    /** Webhook recebido com assinatura inválida. */
    WEBHOOK_REJECTED,
    /** Link seguro de evidências de contestação recusado (token desconhecido, vencido ou limite de downloads). */
    DISPUTE_LINK_REJECTED,
    /** Link de leitura do termo de acordo aberto pelo devedor (sem login, pelo token). */
    TERM_LINK_OPENED,
    /** Link de leitura do termo recusado (token inválido, vencido, revogado, esgotado ou proposta encerrada). */
    TERM_LINK_REJECTED,
    /** Arquivo recebido de sistema externo com malware detectado na quarentena (conteúdo apagado). */
    MALWARE_DETECTED,
    /**
     * E-mail recebido no endereço de resposta de um pedido ao credor e retido na quarentena por motivo de segurança
     * (autenticação SPF/DKIM/DMARC, vírus ou remetente não cadastrado).
     */
    INBOUND_MAIL_REJECTED,
    /** Acesso do devedor ao portal de autonegociação (sessão aberta por link ou documento + código). */
    PORTAL_LOGIN_SUCCESS,
    /** Código, link ou desafio de conhecimento inválido no portal (sem revelar se o documento existe). */
    PORTAL_LOGIN_FAILURE,
    /** Pedido de código de acesso ao portal (registrado mesmo para documento inexistente). */
    PORTAL_CODE_REQUESTED,
    /** Link de acesso de uso único emitido (por operador ou sistema). */
    PORTAL_LINK_ISSUED,
    /** Bloqueio progressivo do acesso ao portal por documento ou IP. */
    PORTAL_LOCKED,
    /** Sessão do portal encerrada pelo devedor. */
    PORTAL_LOGOUT,
    /**
     * Sessão do portal revogada (gestão, anonimização, novo acesso acima do limite, nova entrada no mesmo navegador,
     * reuso do token de renovação).
     */
    PORTAL_SESSION_REVOKED,
    /** Sessão do portal retomada pelo cookie de renovação depois de recarregar a página (decisão 1683). */
    PORTAL_SESSION_RESUMED,
    /** Aviso de privacidade do portal reconhecido pelo devedor. */
    PORTAL_PRIVACY_ACKNOWLEDGED,
    RATE_LIMITED,
    /** Endereço de integração financeira (URL do PSP, autenticação do webhook) criado ou alterado — alerta. */
    INTEGRATION_ENDPOINT_CHANGED,
    /**
     * Consulta de dados feita pelo chat de suporte em nome do usuário (ferramenta somente leitura), registrada como
     * se ele tivesse aberto a tela: ferramenta, tipo de registro, ids consultados e conversa — nunca o conteúdo.
     */
    SUPPORT_DATA_QUERIED,
    /** Chamado de suporte aberto num rastreador externo (issue no GitHub) com o e-mail de quem abriu. */
    SUPPORT_TICKET_OPENED,
    /**
     * Consulta à lista restrita de usuários atribuíveis (ex.: advogado interno, responsável por prazo — decisão 686):
     * campo, caso e quantidade devolvida, nunca o texto buscado.
     */
    USER_DIRECTORY_QUERIED,
    /**
     * Requisição à API pública autenticada por token de integração: rota, método, status, bytes trafegados,
     * latência, credor e prefixo do token (uma linha por requisição; sucesso = status abaixo de 400).
     */
    PUBLIC_API_REQUEST,
    /** Token de integração recusado (inexistente, segredo errado, revogado, expirado, IP fora da lista). */
    INTEGRATION_TOKEN_REJECTED,
    /** Token de integração criado (segredo exibido uma única vez). */
    INTEGRATION_TOKEN_CREATED,
    /** Token de integração revogado, com motivo. */
    INTEGRATION_TOKEN_REVOKED,
    /** Token de integração rotacionado (novo segredo; o anterior expira ao fim da carência). */
    INTEGRATION_TOKEN_ROTATED,
    /**
     * Consulta da equipe da plataforma a dados de uma assessoria (consumo, posição e extratos do faturamento da
     * plataforma): recurso, assessoria consultada e ids — nunca valores. Gravado no log de acesso da plataforma.
     */
    PLATFORM_TENANT_DATA_VIEWED,
    /**
     * Token de integração pausado pela equipe da plataforma (bloqueio reversível de consumo): token, prefixo, credor,
     * assessoria, motivo e retomada agendada. Gravado no log de acesso da plataforma.
     */
    INTEGRATION_TOKEN_PAUSED,
    /** Pausa de um token de integração encerrada pela plataforma ou pela retomada automática agendada. */
    INTEGRATION_TOKEN_RESUMED
}
