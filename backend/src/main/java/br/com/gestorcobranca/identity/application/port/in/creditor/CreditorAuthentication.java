package br.com.gestorcobranca.identity.application.port.in.creditor;

import java.io.InputStream;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Autenticação da pessoa do credor (ADR 0011). Ordem do login: senha → MFA (sempre obrigatório) → troca da senha
 * vencida, se houver → sessão. Falhas respondem sempre a mesma mensagem genérica (o motivo real fica no log de acesso);
 * o contador de bloqueio é persistido antes da resposta.
 */
public interface CreditorAuthentication {

    /** Marca da assessoria para a tela de entrada; vazio para assessoria inexistente ou inativa. */
    Optional<SiteView> site(String tenantSlug);

    /**
     * Marca do credor no endereço {@code /credor/<assessoria>/<site>} (RS-144). Vazio só para assessoria inexistente ou
     * inativa; endereço desconhecido, credor sem liberação, portal desativado ou credor inativo devolvem a mesma marca
     * neutra ({@code brand} nulo), pelo mesmo caminho de código.
     */
    Optional<CreditorSiteView> creditorSite(String tenantSlug, String siteSlug);

    /** Logotipo da marca do credor; vazio (o mesmo 404) para marca neutra, portal desativado ou sem logotipo. */
    Optional<LogoContent> creditorSiteLogo(String tenantSlug, String siteSlug);

    /**
     * @param siteSlug endereço do credor de onde a pessoa entrou (opcional; nulo = endereço neutro da assessoria). Se
     *                 informado e não for o do credor da conta com o portal aberto, a recusa é a mesma da senha errada
     *                 e não conta tentativa na conta (RS-147).
     */
    CreditorLoginResult login(String tenantSlug, String siteSlug, String email, String password, CreditorClient client);

    CreditorLoginResult verifyMfa(String stepToken, String code, CreditorClient client);

    /** Senha vencida (depois do MFA): define a nova senha e abre a sessão. */
    CreditorLoginResult changeExpiredPassword(String stepToken, String newPassword, CreditorClient client);

    /**
     * Abre a ativação do convite: gera o segredo do autenticador (ainda não confirmado). O convite só é consumido em
     * {@link #completeActivation}. Link inválido, vencido, usado ou de conta revogada: a mesma recusa.
     */
    ActivationStart startActivation(String invitationToken);

    /** Conclui a ativação numa transação: senha + código do autenticador; só então abre a sessão. */
    CreditorLoginResult completeActivation(String invitationToken, String newPassword, String code, CreditorClient client);

    CreditorLoginResult refresh(String refreshToken, CreditorClient client);

    /** Encerra a sessão corrente da pessoa do credor. */
    void logout();

    /** Dados da conta autenticada (pessoa, perfil, credor e assessoria). */
    CreditorMeView me();

    /** Sempre a mesma resposta; link de redefinição só para conta ativa. */
    void requestPasswordReset(String tenantSlug, String email, CreditorClient client);

    /** Nova senha pelo link; não zera o bloqueio por tentativas (só o login completo com MFA zera). */
    void completePasswordReset(String resetToken, String newPassword, CreditorClient client);

    record CreditorClient(String ip, String userAgent) {
    }

    enum LoginStatus { AUTHENTICATED, MFA_REQUIRED, PASSWORD_CHANGE_REQUIRED }

    /**
     * @param refreshToken só para o cookie {@code HttpOnly}; nunca no corpo da resposta
     */
    record CreditorLoginResult(LoginStatus status, String accessToken, Instant accessTokenExpiresAt, String refreshToken,
                               Instant refreshTokenExpiresAt, String stepToken, CreditorMeView me) {

        public static CreditorLoginResult step(LoginStatus status, String stepToken) {
            return new CreditorLoginResult(status, null, null, null, null, stepToken, null);
        }

        /** Sem os tokens (acesso, refresh e etapa) nem a conta: nada de credencial em log ou mensagem de erro (RS-82). */
        @Override
        public String toString() {
            return "CreditorLoginResult[status=%s, accessTokenExpiresAt=%s, refreshTokenExpiresAt=%s]"
                    .formatted(status, accessTokenExpiresAt, refreshTokenExpiresAt);
        }
    }

    /** @param siteSlug endereço próprio atual do credor no portal (nulo = só o endereço neutro da assessoria) */
    record CreditorMeView(UUID userId, String name, String email, String role, String roleLabel, Set<String> permissions,
                          UUID creditorId, String creditorName, String tenantSlug, String tenantName, Instant lastLoginAt,
                          String siteSlug) {
    }

    /**
     * @param account  e-mail mascarado da conta convidada (para a pessoa conferir que o link é dela)
     * @param siteSlug endereço próprio atual do credor (a tela troca de endereço antes de mostrar a marca — RS-150)
     */
    record ActivationStart(String name, String account, String creditorName, String tenantName, String secret,
                           String otpAuthUri, String siteSlug) {

        /** Sem o segredo do autenticador nem o {@code otpauth://} (RS-82): o segredo só vai no corpo da resposta. */
        @Override
        public String toString() {
            return "ActivationStart[creditorName=%s, tenantName=%s, secret=***, otpAuthUri=***]"
                    .formatted(creditorName, tenantName);
        }
    }

    record SiteView(String slug, String name) {
    }

    /**
     * Entrada pelo endereço do credor: nome da assessoria e a marca do credor, ou {@code brand} nulo (marca neutra).
     * Nunca leva ids, chave de arquivo, CNPJ, razão social nem o próprio endereço (RS-144).
     */
    record CreditorSiteView(String name, CreditorBrandView brand) {
    }

    /**
     * @param creditorName nome fantasia do credor (nulo sem nome fantasia: a razão social nunca sai aqui)
     * @param logoVersion  12 primeiros caracteres do SHA-256 do logotipo, para a URL versionada (nulo sem logotipo)
     */
    record CreditorBrandView(String creditorName, String primaryColor, String accentColor, String logoVersion) {
    }

    /** Logotipo para servir pela aplicação (nunca URL do armazenamento). */
    record LogoContent(String contentType, String sha256, InputStream content) {
    }

    /** Muitas tentativas a partir do mesmo IP: bloqueado até {@code until} (o controller responde 429). */
    final class LoginThrottledException extends RuntimeException {

        private final transient Instant until;

        public LoginThrottledException(Instant until) {
            super("Muitas tentativas. Aguarde alguns minutos e tente de novo.");
            this.until = until;
        }

        public Instant until() {
            return until;
        }
    }
}
