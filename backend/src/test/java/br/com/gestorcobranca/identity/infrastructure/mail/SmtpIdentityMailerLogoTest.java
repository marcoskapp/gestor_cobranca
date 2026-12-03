package br.com.gestorcobranca.identity.infrastructure.mail;

import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.CreditorMailBrand;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer.LogoReference;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Logotipo do e-mail indisponível na hora do envio: o nome do credor no lugar da imagem, nunca uma imagem quebrada. */
class SmtpIdentityMailerLogoTest {

    @Test
    void logoUnavailableAtSendTimeFallsBackToTheCreditorName() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        // o contexto do tenant não executa a leitura: o arquivo fica indisponível
        TenantExecution tenants = mock(TenantExecution.class);
        SmtpIdentityMailer mailer = new SmtpIdentityMailer(sender, Runnable::run, new SimpleMeterRegistry(),
                mock(FileStorage.class), tenants, "no-reply@exemplo.test");
        CreditorMailBrand brand = new CreditorMailBrand("Credor Fictício", "#1F4E79",
                new LogoReference(UUID.randomUUID(), "tenants/x/logo", "image/png", "0".repeat(64)));

        mailer.sendCreditorLockout("pessoa@credor.exemplo.test", "Pessoa", "Assessoria Exemplo",
                "https://exemplo.test/credor/aurora/credor-demo/entrar", brand);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        String content = (String) sent.getValue().getContent(); // sem logotipo: corpo HTML simples, sem partes
        assertThat(content).doesNotContain("cid:").contains("<strong>Credor Fict&iacute;cio</strong>");
    }
}
