package br.com.gestorcobranca.negotiation.infrastructure.term;

import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermDocument;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermInstallment;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermLayout;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermTitle;
import br.com.gestorcobranca.negotiation.domain.model.term.DebtorDocumentDisplay;
import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateContent;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class PdfAgreementTermRendererTest {

    private static final List<TermInstallment> SCHEDULE = IntStream.rangeClosed(1, 60)
            .mapToObj(n -> new TermInstallment(n, LocalDate.of(2026, 11, 2).plusMonths(n - 1), new BigDecimal("100.00")))
            .toList();

    private static TermDocument document(String debtorName, TermLayout layout) {
        return new TermDocument(UUID.fromString("00000000-0000-0000-0000-000000000001"), null, "Banco A", debtorName,
                "529.***.***-25", List.of(new TermTitle("T-60", LocalDate.of(2026, 8, 24), new BigDecimal("1234.56"))),
                new BigDecimal("6100.00"), new BigDecimal("100.00"), new BigDecimal("6000.00"), BigDecimal.ZERO,
                new BigDecimal("6000.00"), SCHEDULE, "Quebra após 2 parcelas em atraso há mais de 5 dias.", 3, "PHONE",
                Instant.parse("2026-11-02T13:00:00Z"), null, layout);
    }

    private static String text(byte[] pdf) throws Exception {
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(loaded);
        }
    }

    @Test
    void modeloPadraoTemCondicoesCronogramaEQuebraEmVariasPaginas() throws Exception {
        byte[] pdf = new PdfAgreementTermRenderer().render(document("Maria Devedora – São Paulo ✓", null));
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(loaded.getNumberOfPages()).isGreaterThan(1);
        }
        assertThat(text(pdf)).contains("TERMO DE ACORDO E CONFISSÃO DE DÍVIDA", "Banco A",
                        "Maria Devedora – São Paulo ?", "T-60", "R$ 1.234,56", "Parcela 60", "Quebra após 2 parcelas")
                .doesNotContain(PdfAgreementTermRenderer.PRECEDENCE, "PRÉVIA", "6. Cláusulas");
    }

    @Test
    void modeloDoCredorAcrescentaTextosComCamposSemTocarNasSecoesDaPlataforma() throws Exception {
        TermTemplateContent content = new TermTemplateContent("INSTRUMENTO PARTICULAR DE CONFISSÃO DE DÍVIDA",
                "Pelo presente instrumento, {{devedor_nome}} ({{devedor_documento}}) e {{credor_razao_social}} ajustam:",
                "O devedor declara ciência do valor de {{valor_total}} em {{quantidade_parcelas}} pagamentos.",
                "Fica eleito o foro do domicílio do devedor.", "Curitiba", DebtorDocumentDisplay.MASKED);
        String text = text(new PdfAgreementTermRenderer().render(document("Maria {{credor_cnpj}}",
                new TermLayout(content, "modelo do credor, versão 2", "Banco A S.A.", "11.222.333/0001-81", false))));
        assertThat(text).contains("INSTRUMENTO PARTICULAR DE CONFISSÃO DE DÍVIDA",
                "Banco A (Banco A S.A., CNPJ 11.222.333/0001-81)",
                // o valor com {{…}} sai literalmente (passagem única)
                "Pelo presente instrumento, Maria {{credor_cnpj}} (529.***.***-25) e Banco A S.A. ajustam:",
                "R$ 6.000,00 em 60 pagamentos", "1. Débitos negociados", "5. Declaração", "6. Cláusulas adicionais",
                "7. Foro", "Fica eleito o foro", "Curitiba, 2 de novembro de 2026.", "Modelo: modelo do credor, versão 2.");
        // a nota de precedência pode quebrar em mais de uma linha
        assertThat(text.replaceAll("\\s+", " ")).contains(PdfAgreementTermRenderer.PRECEDENCE);
        assertThat(text.indexOf("ajustam:")).isLessThan(text.indexOf("1. Débitos negociados"));
        assertThat(text.indexOf("5. Declaração")).isLessThan(text.indexOf("6. Cláusulas adicionais"));
    }

    @Test
    void previaMarcaTodasAsPaginasESemPropostaIndicaQueONumeroVemNoAceite() throws Exception {
        TermTemplateContent content = new TermTemplateContent(null, null, "Proposta {{numero_proposta}}.", null, null,
                DebtorDocumentDisplay.MASKED);
        TermDocument base = document("Maria", new TermLayout(content, null, null, null, true));
        TermDocument withoutProposal = new TermDocument(null, null, base.creditorName(), base.debtorName(),
                base.debtorDocument(), base.titles(), base.updatedAmount(), base.discountAmount(), base.negotiatedAmount(),
                base.financingInterest(), base.totalAmount(), base.schedule(), base.breakRule(), base.policyVersion(),
                base.channel(), base.generatedAt(), null, base.layout());
        byte[] pdf = new PdfAgreementTermRenderer().render(withoutProposal);
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            int pages = loaded.getNumberOfPages();
            assertThat(pages).isGreaterThan(1);
            for (int page = 1; page <= pages; page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                assertThat(stripper.getText(loaded)).contains(PdfAgreementTermRenderer.PREVIEW_NOTICE);
            }
        }
        assertThat(text(pdf)).contains("Proposta (definido no aceite).").doesNotContain("Proposta: ");
    }

    @Test
    void palavraMaiorQueALinhaECortada() throws Exception {
        String longWord = "x".repeat(400);
        String text = text(new PdfAgreementTermRenderer().render(document(longWord, null)));
        assertThat(text.replaceAll("\\s", "")).contains(longWord);
    }
}
