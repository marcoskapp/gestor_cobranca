package br.com.gestorcobranca.ingestion.domain.service.pdf;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Texto do PDF enviado ao modelo: nenhum documento chega ao provedor de IA. */
class PromptTextTest {

    @Test
    void alphanumericCnpjNeverReachesTheModel() {
        // issue #41: CNPJ alfanumérico fictício; os dígitos já viravam 9, as letras também saem
        assertThat(PromptText.mask("CNPJ: 12.ABC.345/01DE-35")).isEqualTo("CNPJ: 99.999.999/9999-99");
        assertThat(PromptText.mask("cnpj 12abc34501de35 vence")).doesNotContain("abc").doesNotContain("de35");
    }
}
