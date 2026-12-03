package br.com.gestorcobranca.identity.infrastructure.mail;

import br.com.gestorcobranca.shared.config.AsyncConfig;

import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.CreditorMailBrand;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.LogoReference;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import br.com.gestorcobranca.shared.branding.BrandingRules;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Envio de e-mails de identidade via SMTP (compatível com Amazon SES SMTP). O envio ocorre
 * <strong>após o commit</strong> da transação e de forma assíncrona: falha de e-mail nunca
 * desfaz a operação, e e-mail nunca é enviado para operação desfeita. Falhas são registradas
 * no log técnico e na métrica {@code mail.sent{outcome=error}}.
 */
@Component
class SmtpIdentityMailer implements IdentityMailer {

    private static final Logger LOG = LoggerFactory.getLogger(SmtpIdentityMailer.class);
    private static final String LOGO_CID = "marca-credor";
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.of("America/Sao_Paulo"));

    private final JavaMailSender mailSender;
    private final TaskExecutor executor;
    private final MeterRegistry meterRegistry;
    private final FileStorage fileStorage;
    private final TenantExecution tenantExecution;
    private final String from;

    SmtpIdentityMailer(JavaMailSender mailSender, @Qualifier(AsyncConfig.MAIL_EXECUTOR) TaskExecutor executor,
                       MeterRegistry meterRegistry, FileStorage fileStorage, TenantExecution tenantExecution,
                       @Value("${app.mail.from:no-reply@gestorcobranca.com.br}") String from) {
        this.mailSender = mailSender;
        this.executor = executor;
        this.meterRegistry = meterRegistry;
        this.fileStorage = fileStorage;
        this.tenantExecution = tenantExecution;
        this.from = from;
    }

    @Override
    public void sendActivation(String to, String name, String tenantName, String link, Instant expiresAt) {
        String body = """
                <p>Olá, %s.</p>
                <p>Você recebeu acesso ao Gestor de Cobrança da assessoria <strong>%s</strong>.</p>
                <p><a href="%s">Clique aqui para definir sua senha</a>. O link expira em %s.</p>
                <p>Se você não esperava este convite, ignore esta mensagem.</p>
                """.formatted(escape(name), escape(tenantName), escape(link), FORMAT.format(expiresAt));
        sendAfterCommit("activation", to, "Ative seu acesso ao Gestor de Cobrança", body);
    }

    @Override
    public void sendPasswordReset(String to, String name, String link, Instant expiresAt) {
        String body = """
                <p>Olá, %s.</p>
                <p>Recebemos uma solicitação para redefinir sua senha.</p>
                <p><a href="%s">Clique aqui para criar uma nova senha</a>. O link expira em %s.</p>
                <p>Se você não fez esta solicitação, ignore esta mensagem; sua senha atual continua válida.</p>
                """.formatted(escape(name), escape(link), FORMAT.format(expiresAt));
        sendAfterCommit("password_reset", to, "Redefinição de senha — Gestor de Cobrança", body);
    }

    @Override
    public void sendCreditorInvitation(String to, String name, String tenantName, String creditorName, String link,
                                       Instant expiresAt, CreditorMailBrand brand) {
        String body = """
                <p>Olá, %s.</p>
                <p>A assessoria <strong>%s</strong> liberou para você o portal do credor <strong>%s</strong>, onde você
                acompanha a cobrança das carteiras, a prestação de contas e as contestações.</p>
                <p><a href="%s"%s>Clique aqui para criar sua senha e cadastrar o autenticador</a>. O link é pessoal, vale
                uma vez e expira em %s.</p>
                <p>Se você não esperava este convite, ignore esta mensagem e avise a assessoria.</p>
                """.formatted(escape(name), escape(tenantName), escape(creditorName), escape(link), linkStyle(brand),
                FORMAT.format(expiresAt));
        sendAfterCommit("creditor_invitation", to, "Seu acesso ao portal do credor — " + tenantName, branded(brand, body),
                brand);
    }

    @Override
    public void sendCreditorPasswordReset(String to, String name, String tenantName, String link, Instant expiresAt,
                                          CreditorMailBrand brand) {
        String body = """
                <p>Olá, %s.</p>
                <p>Recebemos uma solicitação para redefinir sua senha do portal do credor da assessoria <strong>%s</strong>.</p>
                <p><a href="%s"%s>Clique aqui para criar uma nova senha</a>. O link expira em %s. O autenticador continua o
                mesmo.</p>
                <p>Se você não fez esta solicitação, ignore esta mensagem; sua senha atual continua válida.</p>
                """.formatted(escape(name), escape(tenantName), escape(link), linkStyle(brand), FORMAT.format(expiresAt));
        sendAfterCommit("creditor_password_reset", to, "Redefinição de senha — portal do credor", branded(brand, body),
                brand);
    }

    @Override
    public void sendCreditorLockout(String to, String name, String tenantName, String entryLink, CreditorMailBrand brand) {
        String body = """
                <p>Olá, %s.</p>
                <p>Seu acesso ao portal do credor da assessoria <strong>%s</strong> foi bloqueado temporariamente após
                tentativas inválidas. Aguarde alguns minutos e <a href="%s"%s>entre de novo</a>.</p>
                <p>Se não foi você, avise a assessoria.</p>
                """.formatted(escape(name), escape(tenantName), escape(entryLink), linkStyle(brand));
        sendAfterCommit("creditor_lockout", to, "[Segurança] Acesso ao portal do credor bloqueado temporariamente",
                branded(brand, body), brand);
    }

    @Override
    public void sendSecurityAlert(String to, String name, String subject, String message) {
        String body = "<p>Olá, %s.</p><p>%s</p>".formatted(escape(name), escape(message));
        sendAfterCommit("security_alert", to, "[Segurança] " + subject, body);
    }

    private void sendAfterCommit(String type, String to, String subject, String html) {
        sendAfterCommit(type, to, subject, html, null);
    }

    private void sendAfterCommit(String type, String to, String subject, String html, CreditorMailBrand brand) {
        Runnable send = () -> executor.execute(() -> send(type, to, subject, html, brand));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    private void send(String type, String to, String subject, String html, CreditorMailBrand brand) {
        try {
            // o logotipo é lido aqui, na tarefa assíncrona depois do commit (nunca dentro da transação de quem pediu)
            byte[] logoBytes = brand != null && brand.hasLogo() ? readLogo(brand.logo()) : null;
            boolean logo = logoBytes != null;
            if (!logo && brand != null && brand.hasLogo()) {
                // logotipo indisponível na hora do envio: o nome no lugar da imagem (nunca uma imagem quebrada)
                html = html.replace(logoTag(brand), brand.creditorName() == null ? "" : nameTag(brand));
            }
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, logo, "UTF-8");
            // sempre o remetente da plataforma, nunca um endereço do credor (RS-160)
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            if (logo) {
                // embutido (CID) a partir dos bytes já validados e sem metadados: nada é buscado de fora ao abrir
                helper.addInline(LOGO_CID, new ByteArrayResource(logoBytes), brand.logo().contentType());
            }
            mailSender.send(message);
            meterRegistry.counter("mail.sent", "type", type, "outcome", "success").increment();
        } catch (MessagingException | MailException e) {
            meterRegistry.counter("mail.sent", "type", type, "outcome", "error").increment();
            // sem o destinatário: o MDC (tenantId, actorId, requestId) basta para correlacionar
            LOG.error("Falha ao enviar e-mail de identidade ({})", type, e);
        }
    }

    /**
     * Bytes do logotipo validado, no tenant da conta e com o SHA-256 gravado conferido; qualquer falha deixa o e-mail sem
     * logotipo (o nome do credor continua no cabeçalho).
     */
    private byte[] readLogo(LogoReference ref) {
        byte[][] read = new byte[1][];
        try {
            tenantExecution.withTenantContext(ref.tenantId(), "identity.creditor_mail_logo", () -> {
                try (InputStream in = fileStorage.open(ref.fileKey())) {
                    read[0] = in.readNBytes(BrandingRules.MAX_LOGO_BYTES + 1);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            byte[] bytes = read[0];
            if (bytes == null || bytes.length > BrandingRules.MAX_LOGO_BYTES
                    || !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(ref.sha256())) {
                LOG.atWarn().addKeyValue("operation", "creditor_mail_logo").log("Logotipo do credor divergente; e-mail sem logotipo");
                return null;
            }
            return bytes;
        } catch (RuntimeException | NoSuchAlgorithmException e) {
            LOG.atWarn().addKeyValue("operation", "creditor_mail_logo").addKeyValue("error", e.getClass().getSimpleName())
                    .log("Logotipo do credor indisponível; e-mail sem logotipo");
            return null;
        }
    }

    /** Cabeçalho com a marca do credor (logotipo embutido e nome fantasia escapado), ou o corpo como veio. */
    private static String branded(CreditorMailBrand brand, String body) {
        if (brand == null || (!brand.hasLogo() && brand.creditorName() == null)) {
            return body;
        }
        String border = !BrandingRules.isColorFormat(brand.primaryColor()) ? "" : " style=\"border-bottom:3px solid %s;padding-bottom:8px\""
                .formatted(brand.primaryColor());
        String logo = brand.hasLogo() ? logoTag(brand) : nameTag(brand);
        return "<div%s>%s</div>%s".formatted(border, logo, body);
    }

    private static String logoTag(CreditorMailBrand brand) {
        return "<img src=\"cid:%s\" alt=\"%s\" style=\"max-height:48px;max-width:200px\">"
                .formatted(LOGO_CID, escape(brand.creditorName()));
    }

    private static String nameTag(CreditorMailBrand brand) {
        return "<strong>%s</strong>".formatted(escape(brand.creditorName()));
    }

    /** Cor do link com a primária já validada ({@code #RRGGBB}); sem marca, o estilo padrão do cliente de e-mail. */
    private static String linkStyle(CreditorMailBrand brand) {
        return brand == null || !BrandingRules.isColorFormat(brand.primaryColor()) ? "" : " style=\"color:%s\"".formatted(brand.primaryColor());
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }
}
