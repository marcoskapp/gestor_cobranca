package br.com.gestorcobranca.shared.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Detector único de CNPJ alfanumérico em texto (issue #41, fatia A). Todos os CNPJs abaixo são fictícios, com dígitos
 * verificadores calculados pela regra da Receita (módulo 11 sobre o código ASCII − 48).
 */
class DocumentPatternsTest {

    @Test
    void validAlphanumericCnpjByTheReceitaRule() {
        assertThat(DocumentPatterns.isValidAlphanumericCnpj("12ABC34501DE35")).isTrue();
        assertThat(DocumentPatterns.isValidAlphanumericCnpj("93T7B46950S490")).isTrue();
        // dígito verificador errado, minúsculas, letra no DV, só números (fica com as regras numéricas)
        assertThat(DocumentPatterns.isValidAlphanumericCnpj("12ABC34501DE36")).isFalse();
        assertThat(DocumentPatterns.isValidAlphanumericCnpj("12abc34501de35")).isFalse();
        assertThat(DocumentPatterns.isValidAlphanumericCnpj("12ABC34501DE3A")).isFalse();
        assertThat(DocumentPatterns.isValidAlphanumericCnpj("11222333000181")).isFalse();
    }

    @Test
    void recognizesBareFormOnlyWithValidCheckDigits() {
        assertThat(DocumentPatterns.containsAlphanumericCnpj("cnpj 12ABC34501DE35 informado")).isTrue();
        // minúsculas: normalizadas antes de conferir o DV
        assertThat(DocumentPatterns.containsAlphanumericCnpj("cnpj 12abc34501de35")).isTrue();
        // sem pontuação e DV errado: pode ser só um código
        assertThat(DocumentPatterns.containsAlphanumericCnpj("pedido 12ABC34501DE36")).isFalse();
    }

    @Test
    void slashedFormIsAlwaysRecognizedEvenWithWrongCheckDigits() {
        assertThat(DocumentPatterns.containsAlphanumericCnpj("CNPJ 12.ABC.345/01DE-36")).isTrue();
        // pontuação parcial: a barra basta
        assertThat(DocumentPatterns.containsAlphanumericCnpj("CNPJ 12ABC345/01DE-36")).isTrue();
        // sem a barra e com DV errado: pode ser um identificador de título
        assertThat(DocumentPatterns.containsAlphanumericCnpj("ref 12.ABC.34501DE36")).isFalse();
        assertThat(DocumentPatterns.maskAlphanumericCnpj("CNPJ 12.ABC.345/01DE-35 em aberto"))
                .isEqualTo("CNPJ **.ABC.345/01DE-** em aberto");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0b9f4c2e-1a3d-4e5f-8a7b-6c5d4e3f2a1b",          // UUID
            "gck_abcdefghijkl.AbCdEfGhIjKlMnOpQrStUv",       // token de integração
            "23793.38128 60000.000003 00000.000000 1 00000000000000", // linha digitável
            "0001234-03.2026.8.26.0100",                      // número CNJ
            "E12345678202612041530ABCDEFGHIJK",               // txid Pix
            "X12ABC34501DE35",                                // letra colada antes
            "12ABC34501DE35X",                                // letra colada depois
            "52998224725"                                     // CPF numérico: regras numéricas de cada consumidor
    })
    void ignoresIdentifiersThatAreNotAlphanumericCnpj(String text) {
        assertThat(DocumentPatterns.containsAlphanumericCnpj(text)).isFalse();
        assertThat(DocumentPatterns.maskAlphanumericCnpj(text)).isEqualTo(text);
    }

    @Test
    void fullWidthCharactersAreNormalizedFirst() {
        // "１２ＡＢＣ３４５０１ＤＥ３５" em largura total
        String fullWidth = new String(new int[] {0xFF11, 0xFF12, 0xFF21, 0xFF22, 0xFF23, 0xFF13, 0xFF14, 0xFF15, 0xFF10,
                0xFF11, 0xFF24, 0xFF25, 0xFF13, 0xFF15}, 0, 14);
        assertThat(DocumentPatterns.containsAlphanumericCnpj("cnpj " + fullWidth)).isTrue();
    }

    @Test
    void canonicalFormIgnoresTheDefaultLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            // com locale turco, "i".toUpperCase() vira "İ": a forma canônica usa Locale.ROOT
            // com locale turco, "i".toUpperCase() vira "İ" e o DV deixaria de conferir (CNPJ fictício com I)
            assertThat(DocumentPatterns.containsAlphanumericCnpj("cnpj 12ibc34501di43")).isTrue();
            String replaced = DocumentPatterns.replaceAlphanumericCnpj("cnpj 12ibc34501di43", DocumentPatterns.Found::canonical);
            assertThat(replaced).isEqualTo("cnpj 12IBC34501DI43");
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void embeddedReferenceIsMaskedInPlaceForDisplay() {
        // identificador de título com o CNPJ alfanumérico embutido (decisão 1472: o lado seguro)
        assertThat(Document.maskIfDocument("12ABC34501DE35-001")).isEqualTo("**ABC34501DE**-001");
        assertThat(Document.maskIfDocument("12.ABC.345/01DE-35")).isEqualTo("**.ABC.345/01DE-**");
    }

    @Test
    void textWithoutAlphanumericCnpjIsReturnedUntouched() {
        // sem CNPJ reconhecido, nada muda (nem "nº" vira "no")
        String text = "Parcela nº 3 de ½ salário";
        assertThat(DocumentPatterns.maskAlphanumericCnpj(text)).isSameAs(text);
        assertThat(DocumentPatterns.maskAlphanumericCnpj("Parcela nº 3, CNPJ 12ABC34501DE35"))
                .isEqualTo("Parcela nº 3, CNPJ **.ABC.345/01DE-**");
    }
}
