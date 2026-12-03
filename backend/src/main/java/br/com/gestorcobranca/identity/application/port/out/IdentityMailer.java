package br.com.gestorcobranca.identity.application.port.out;

import java.time.Instant;

/** Envio de e-mails transacionais de identidade (ativação, redefinição, alertas de segurança). */
public interface IdentityMailer {

    void sendActivation(String to, String name, String tenantName, String link, Instant expiresAt);

    void sendPasswordReset(String to, String name, String link, Instant expiresAt);

    /**
     * Convite do portal do credor (ADR 0011): o link leva à ativação (senha e autenticador). Sem dado de devedor; só o
     * nome da pessoa, da assessoria e do credor.
     */
    void sendCreditorInvitation(String to, String name, String tenantName, String creditorName, String link,
                                Instant expiresAt, CreditorMailBrand brand);

    void sendCreditorPasswordReset(String to, String name, String tenantName, String link, Instant expiresAt,
                                   CreditorMailBrand brand);

    /** Conta do portal do credor bloqueada por tentativas: aviso com o link da entrada do endereço do credor. */
    void sendCreditorLockout(String to, String name, String tenantName, String entryLink, CreditorMailBrand brand);

    /** Alerta de segurança: conta bloqueada, MFA redefinido, reuso de token detectado. */
    void sendSecurityAlert(String to, String name, String subject, String message);

    /**
     * Marca do credor nos e-mails do portal do credor (RS-160): o remetente continua o da plataforma; o logotipo vai
     * embutido (CID), lido pelo adaptador de e-mail <b>depois do commit, fora da transação</b> (decisão 1709), a partir
     * da referência ao arquivo já validado e sem metadados — com o SHA-256 conferido —, ou não vai. Sem marca própria,
     * {@link #NEUTRAL}.
     *
     * @param creditorName nome fantasia do credor (escapado no HTML), ou nulo
     * @param primaryColor cor primária {@code #RRGGBB} já validada, ou nula
     * @param logo         referência ao logotipo validado, ou nula
     */
    record CreditorMailBrand(String creditorName, String primaryColor, LogoReference logo) {

        public static final CreditorMailBrand NEUTRAL = new CreditorMailBrand(null, null, null);

        public boolean hasLogo() {
            return logo != null;
        }
    }

    /** Arquivo do logotipo no armazenamento (chave do tenant, tipo e SHA-256 gravados no envio). */
    record LogoReference(java.util.UUID tenantId, String fileKey, String contentType, String sha256) {

        /** Sem a chave do arquivo (nunca em log). */
        @Override
        public String toString() {
            return "LogoReference[contentType=%s]".formatted(contentType);
        }
    }
}
