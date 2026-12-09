package br.com.gestorcobranca.negotiation.domain.service;

import br.com.gestorcobranca.negotiation.domain.model.term.DebtorDocumentDisplay;
import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateContent;
import br.com.gestorcobranca.negotiation.domain.model.term.TermVariable;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TermTextTest {

    private static String clauses(String text) {
        return TermText.normalize("cláusulas", text, 10_000, true, true);
    }

    @Test
    void aceitaTextoJuridicoComCamposConhecidosEPontuacaoTipografica() {
        String text = "O(A) devedor(a) {{devedor_nome}} confessa a dívida com {{credor_razao_social}} — "
                + "nos termos do art. 784, III, do CPC e da Lei nº 8.078, de 11 de setembro de 1990 (“CDC”).\r\n\r\n\r\n"
                + "§ 1º O valor de {{valor_total}} será pago em {{quantidade_parcelas}} vezes.   ";
        String normalized = clauses(text);
        assertThat(normalized).doesNotContain("\r").doesNotContain("\n\n\n").endsWith("vezes.");
        assertThat(TermText.variables(normalized)).containsExactlyInAnyOrder(TermVariable.DEVEDOR_NOME,
                TermVariable.CREDOR_RAZAO_SOCIAL, TermVariable.VALOR_TOTAL, TermVariable.QUANTIDADE_PARCELAS);
    }

    @Test
    void vazioViraNulo() {
        assertThat(clauses("  \n ")).isNull();
        assertThat(clauses(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{{devedor_cpf}}", "{{ T(java.lang.Runtime) }}", "${credor_nome}", "#{credor_nome}",
            "<% out %>", "{% if x %}", "{{credor_nome}", "{{{{credor_nome}}}}"})
    void recusaCampoDesconhecidoEOutraSintaxeDeModelo(String text) {
        assertThatThrownBy(() -> clauses("Texto " + text))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").asString().startsWith("term_template.text_");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CPF 529.982.247-25", "CNPJ 11.222.333/0001-81", "contato@credor.com.br",
            "(11) 98765-4321", "https://pague.aqui", "www.credor.com.br", "acesse credor.com.br",
            "chave 123e4567-e89b-12d3-a456-426614174000", "conta 12345678-9",
            "linha 34191790010104351004791020150008291070026000",
            "00020126580014br.gov.bcb.pix0136123e4567e12d3a456426614174000"})
    void recusaDocumentoContatoEDestinoDePagamentoNoTextoFixo(String text) {
        assertThatThrownBy(() -> clauses("Pague em " + text))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "term_template.text_personal_data");
    }

    @ParameterizedTest
    @ValueSource(strings = {"‮esrever", "tab\tinterno", "emoji 😀", "seta → aqui", "nulo \u0000"})
    void recusaCaractereQueOPdfNaoDesenhaOuDeControle(String text) {
        assertThatThrownBy(() -> clauses(text))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "term_template.text_character");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1. Débitos negociados", "2) Condições", "5 - Declaração", "PRÉVIA PARA LEITURA"})
    void recusaImitarAsSecoesDaPlataforma(String text) {
        assertThatThrownBy(() -> clauses("Cláusula\n" + text))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "term_template.text_reserved");
    }

    @Test
    void recusaLinhasDeMaisETextoLongo() {
        assertThatThrownBy(() -> clauses("x\n".repeat(TermText.MAX_LINES + 1)))
                .hasFieldOrPropertyWithValue("code", "term_template.text_too_many_lines");
        assertThatThrownBy(() -> TermText.normalize("foro", "a".repeat(11), 10, true, true))
                .hasFieldOrPropertyWithValue("code", "term_template.text_too_long");
    }

    @Test
    void recusaIdentificaOCampoEOMotivoSemONome() {
        assertThatThrownBy(() -> TermText.normalize("title", "título", "a\nb", 120, false, false))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
                    assertThat(e.code()).isEqualTo("term_template.text_line_break");
                    assertThat(e.details()).containsEntry("field", "title")
                            .containsEntry("reason", "escreva numa linha só");
                });
    }

    @Test
    void campoDeUmaLinhaNaoAceitaQuebraNemCampos() {
        assertThatThrownBy(() -> TermText.normalize("título", "a\nb", 120, false, false))
                .hasFieldOrPropertyWithValue("code", "term_template.text_line_break");
        assertThatThrownBy(() -> TermText.normalize("título", "{{credor_nome}}", 120, false, false))
                .hasFieldOrPropertyWithValue("code", "term_template.text_variable_not_allowed");
    }

    @Test
    void insercaoEmPassagemUnicaNaoReavaliaOValor() {
        String filled = TermText.fill("Devedor: {{devedor_nome}}; credor: {{credor_nome}}",
                Map.of(TermVariable.DEVEDOR_NOME, "{{credor_cnpj}} $1 \\", TermVariable.CREDOR_NOME, "Banco A"));
        assertThat(filled).isEqualTo("Devedor: {{credor_cnpj}} $1 \\; credor: Banco A");
    }

    @Test
    void textoCanonicoEHashMudamComQualquerCampo() {
        TermTemplateContent a = new TermTemplateContent("Termo", null, "Cláusula", null, "São Paulo",
                DebtorDocumentDisplay.MASKED);
        TermTemplateContent b = new TermTemplateContent("Termo", null, "Cláusula", null, "São Paulo",
                DebtorDocumentDisplay.FULL);
        assertThat(a.canonical()).isEqualTo("""
                term-template-v1
                title:5:Termo
                preamble:-
                clauses:8:Cláusula
                forum:-
                signingCity:9:São Paulo
                debtorDocument:6:MASKED
                """);
        assertThat(a.sha256()).hasSize(64).isNotEqualTo(b.sha256());
        assertThat(TermTemplateContent.platformDefault().hasCreditorText()).isFalse();
        assertThat(a.hasCreditorText()).isTrue();
    }
}
