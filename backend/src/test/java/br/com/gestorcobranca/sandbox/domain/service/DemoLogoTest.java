package br.com.gestorcobranca.sandbox.domain.service;

import br.com.gestorcobranca.shared.branding.LogoImage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** O logotipo fictício do sandbox passa pela mesma conferência do envio pela tela e já sai sem metadados. */
class DemoLogoTest {

    @Test
    void generatedLogoIsAValidCleanPng() {
        byte[] logo = DemoLogo.png("#1F4E79", "#0E7C66");
        LogoImage image = LogoImage.sanitize(logo);
        assertThat(image.contentType()).isEqualTo("image/png");
        assertThat(image.bytes()).isEqualTo(logo);
        assertThat(image.width()).isEqualTo(DemoLogo.WIDTH);
        assertThat(image.height()).isEqualTo(DemoLogo.HEIGHT);
    }
}
