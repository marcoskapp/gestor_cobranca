package br.com.gestorcobranca.negotiation.infrastructure.term;

import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer;
import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateContent;
import br.com.gestorcobranca.negotiation.domain.model.term.TermVariable;
import br.com.gestorcobranca.negotiation.domain.service.TermText;
import br.com.gestorcobranca.shared.config.TimeConfig;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumMap;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Termo de acordo em PDF (PDFBox, Helvetica padrão, A4, corpo em 12 pt — CDC art. 54 §3º). As seções de partes,
 * débitos, condições, pagamentos, quebra e declaração são sempre geradas aqui a partir das condições aceitas; o
 * modelo do credor acrescenta título, abertura, cláusulas adicionais, foro e cidade, com os campos inseridos numa
 * passagem única ({@link TermText#fill}). Com texto do credor, o termo declara que as seções 1 a 5 prevalecem.
 * Caracteres de dados que a fonte não desenha são substituídos para que nenhum dado quebre a geração; o texto do
 * modelo já foi validado ao salvar.
 */
@Component
class PdfAgreementTermRenderer implements AgreementTermRenderer {

    static final String PRECEDENCE = "Em caso de divergência entre o texto acima e as seções 1 a 5, prevalecem as "
            + "seções 1 a 5, que reproduzem as condições aceitas.";
    static final String PREVIEW_NOTICE = "PRÉVIA PARA LEITURA - este documento não registra o aceite do acordo.";
    private static final Locale PT_BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", PT_BR);
    private static final Charset PDF_CHARSET = Charset.forName("windows-1252");
    private static final float MARGIN = 50;
    private static final float BODY_SIZE = 12;
    private static final float TITLE_SIZE = 15;
    private static final float LEADING_FACTOR = 1.35f;
    private static final float INDENT = 14;

    @Override
    public byte[] render(TermDocument d) {
        TermLayout layout = d.layout();
        TermTemplateContent content = layout.content();
        Map<TermVariable, String> values = values(d);
        List<Block> blocks = new ArrayList<>();
        blocks.add(Block.title(content.effectiveTitle()));
        blocks.add(Block.blank());
        if (d.proposalId() != null) {
            blocks.add(Block.text("Proposta: " + d.proposalId()));
        }
        if (d.replacedAgreementId() != null) {
            blocks.add(Block.text("Renegociação do acordo: " + d.replacedAgreementId()));
        }
        blocks.add(Block.text("Credor: " + creditorLine(d)));
        blocks.add(Block.text("Devedor(a): " + d.debtorName() + (d.debtorDocument() == null ? "" : " - " + d.debtorDocument())));
        if (d.representative() != null) {
            blocks.add(Block.text("Aceito por: " + d.representative().name() + " - CPF " + d.representative().maskedDocument()
                    + " - " + d.representative().role() + ", em nome da empresa devedora"));
        }
        blocks.add(Block.text("Canal do aceite: " + (d.channel() == null ? "-" : d.channel())
                + "    Política de negociação: versão " + d.policyVersion()));
        paragraphs(blocks, TermText.fill(content.preamble(), values), false);
        blocks.add(Block.blank());
        blocks.add(Block.bold("1. Débitos negociados"));
        for (TermTitle t : d.titles()) {
            blocks.add(Block.indented("Título " + t.externalId() + "  vencimento " + date(t.dueDate()) + "  valor atualizado "
                    + money(t.updatedAmount())));
        }
        blocks.add(Block.blank());
        blocks.add(Block.bold("2. Condições"));
        blocks.add(Block.indented("Valor atualizado da dívida: " + money(d.updatedAmount())));
        blocks.add(Block.indented("Desconto concedido: " + money(d.discountAmount())));
        blocks.add(Block.indented("Valor negociado: " + money(d.negotiatedAmount())));
        if (d.financingInterest().signum() > 0) {
            blocks.add(Block.indented("Juros do parcelamento: " + money(d.financingInterest())));
        }
        blocks.add(Block.indented("Valor total do acordo: " + money(d.totalAmount())));
        blocks.add(Block.blank());
        blocks.add(Block.bold("3. Pagamentos"));
        for (TermInstallment i : d.schedule()) {
            String label = d.schedule().size() == 1 ? "À vista" : i.number() == 1 ? "Entrada" : "Parcela " + i.number();
            blocks.add(Block.indented(label + "  vencimento " + date(i.dueDate()) + "  " + money(i.amount())));
        }
        blocks.add(Block.blank());
        blocks.add(Block.bold("4. Quebra do acordo"));
        blocks.add(Block.indented(d.breakRule()));
        blocks.add(Block.blank());
        blocks.add(Block.bold("5. Declaração"));
        blocks.add(Block.indented("O(A) devedor(a) reconhece os débitos acima e aceita as condições deste termo pelo canal "
                + "indicado. A quitação de cada parcela ocorre com a confirmação do pagamento. O pagamento integral extingue "
                + "os débitos negociados, com a aplicação do desconto concedido."));
        int section = 6;
        if (content.clauses() != null) {
            blocks.add(Block.blank());
            blocks.add(Block.bold(section++ + ". Cláusulas adicionais"));
            paragraphs(blocks, TermText.fill(content.clauses(), values), true);
        }
        if (content.forum() != null) {
            blocks.add(Block.blank());
            blocks.add(Block.bold(section + ". Foro"));
            paragraphs(blocks, TermText.fill(content.forum(), values), true);
        }
        if (content.hasCreditorText()) {
            blocks.add(Block.blank());
            blocks.add(Block.text(PRECEDENCE));
        }
        blocks.add(Block.blank());
        if (content.signingCity() != null) {
            blocks.add(Block.text(content.signingCity() + ", "
                    + d.generatedAt().atZone(TimeConfig.BUSINESS_ZONE).toLocalDate().format(LONG_DATE) + "."));
        }
        blocks.add(Block.small("Emitido em " + d.generatedAt().atZone(TimeConfig.BUSINESS_ZONE).format(DATE_TIME)
                + " (horário de Brasília)." + (layout.modelLabel() == null ? "" : " Modelo: " + layout.modelLabel() + ".")));
        return write(blocks, d);
    }

    private static String creditorLine(TermDocument d) {
        TermLayout layout = d.layout();
        StringBuilder sb = new StringBuilder(d.creditorName());
        boolean legal = layout.creditorLegalName() != null && !layout.creditorLegalName().equals(d.creditorName());
        if (legal || layout.creditorCnpj() != null) {
            sb.append(" (");
            if (legal) {
                sb.append(layout.creditorLegalName());
            }
            if (layout.creditorCnpj() != null) {
                sb.append(legal ? ", " : "").append("CNPJ ").append(layout.creditorCnpj());
            }
            sb.append(')');
        }
        return sb.toString();
    }

    /** Valores dos campos do modelo, todos a partir do próprio documento. */
    static Map<TermVariable, String> values(TermDocument d) {
        TermLayout layout = d.layout();
        Map<TermVariable, String> v = new EnumMap<>(TermVariable.class);
        v.put(TermVariable.CREDOR_NOME, d.creditorName());
        v.put(TermVariable.CREDOR_RAZAO_SOCIAL, layout.creditorLegalName() == null ? d.creditorName()
                : layout.creditorLegalName());
        v.put(TermVariable.CREDOR_CNPJ, layout.creditorCnpj() == null ? "-" : layout.creditorCnpj());
        v.put(TermVariable.DEVEDOR_NOME, d.debtorName());
        v.put(TermVariable.DEVEDOR_DOCUMENTO, d.debtorDocument() == null ? "-" : d.debtorDocument());
        v.put(TermVariable.VALOR_TOTAL, money(d.totalAmount()));
        v.put(TermVariable.VALOR_NEGOCIADO, money(d.negotiatedAmount()));
        v.put(TermVariable.DESCONTO, money(d.discountAmount()));
        v.put(TermVariable.QUANTIDADE_PARCELAS, String.valueOf(d.schedule().size()));
        v.put(TermVariable.DATA_EMISSAO, d.generatedAt().atZone(TimeConfig.BUSINESS_ZONE).toLocalDate().format(DATE));
        v.put(TermVariable.CIDADE, layout.content().signingCity() == null ? "-" : layout.content().signingCity());
        v.put(TermVariable.NUMERO_PROPOSTA, d.proposalId() == null ? "(definido no aceite)" : d.proposalId().toString());
        return v;
    }

    private static void paragraphs(List<Block> blocks, String text, boolean indented) {
        if (text == null) {
            return;
        }
        for (String line : text.split("\n", -1)) {
            if (line.isBlank()) {
                blocks.add(Block.blank());
            } else {
                blocks.add(indented ? Block.indented(line) : Block.text(line));
            }
        }
    }

    private byte[] write(List<Block> blocks, TermDocument d) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDDocumentInformation info = document.getDocumentInformation();
            info.setTitle(d.proposalId() == null ? "Prévia do termo de acordo" : "Termo de acordo " + d.proposalId());
            info.setProducer("Gestor de Cobrança");
            Calendar created = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
            created.setTimeInMillis(d.generatedAt().toEpochMilli());
            info.setCreationDate(created);
            float width = PDRectangle.A4.getWidth() - 2 * MARGIN;
            PDPage page = null;
            PDPageContentStream content = null;
            float y = 0;
            try {
                for (Block block : blocks) {
                    PDType1Font font = block.bold() ? bold : regular;
                    float leading = block.size() * LEADING_FACTOR;
                    float x = MARGIN + (block.indented() ? INDENT : 0);
                    List<String> lines = block.text().isEmpty() ? List.of("")
                            : wrap(sanitize(block.text()), font, block.size(), width - (x - MARGIN));
                    for (String line : lines) {
                        if (page == null || y < MARGIN + leading) {
                            if (content != null) {
                                content.close();
                            }
                            page = new PDPage(PDRectangle.A4);
                            document.addPage(page);
                            content = new PDPageContentStream(document, page);
                            y = page.getMediaBox().getHeight() - MARGIN;
                            if (d.layout().preview()) {
                                // a marca de prévia vai em todas as páginas, acima da margem
                                content.beginText();
                                content.setFont(bold, 9);
                                content.newLineAtOffset(MARGIN, page.getMediaBox().getHeight() - MARGIN / 2);
                                content.showText(PREVIEW_NOTICE);
                                content.endText();
                            }
                        }
                        if (!line.isEmpty()) {
                            content.beginText();
                            content.setFont(font, block.size());
                            content.newLineAtOffset(x, y);
                            content.showText(line);
                            content.endText();
                        }
                        y -= block.text().isEmpty() ? leading * 0.6f : leading;
                    }
                    if (block.size() > BODY_SIZE) {
                        y -= leading * 0.3f;
                    }
                }
            } finally {
                if (content != null) {
                    content.close();
                }
            }
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao gerar o termo de acordo", e);
        }
    }

    private record Block(String text, float size, boolean bold, boolean indented) {
        static Block title(String t) {
            return new Block(t, TITLE_SIZE, true, false);
        }

        static Block text(String t) {
            return new Block(t, BODY_SIZE, false, false);
        }

        static Block indented(String t) {
            return new Block(t, BODY_SIZE, false, true);
        }

        static Block bold(String t) {
            return new Block(t, BODY_SIZE, true, false);
        }

        static Block small(String t) {
            return new Block(t, 9, false, false);
        }

        static Block blank() {
            return new Block("", BODY_SIZE, false, false);
        }
    }

    /** Quebra pela largura real do texto; palavra maior que a linha é cortada. */
    static List<String> wrap(String text, PDType1Font font, float size, float maxWidth) throws IOException {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" +")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (width(candidate, font, size) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
                continue;
            }
            if (!current.isEmpty()) {
                out.add(current.toString());
                current.setLength(0);
            }
            String rest = word;
            while (width(rest, font, size) > maxWidth) {
                int cut = rest.length() - 1;
                while (cut > 1 && width(rest.substring(0, cut), font, size) > maxWidth) {
                    cut--;
                }
                out.add(rest.substring(0, cut));
                rest = rest.substring(cut);
            }
            current.append(rest);
        }
        if (!current.isEmpty()) {
            out.add(current.toString());
        }
        return out;
    }

    private static float width(String text, PDType1Font font, float size) throws IOException {
        return font.getStringWidth(text) / 1000 * size;
    }

    /** Mantém o que a fonte desenha (Windows-1252) e troca o resto por "?". */
    static String sanitize(String text) {
        CharsetEncoder encoder = PDF_CHARSET.newEncoder();
        StringBuilder sb = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            if (c == '\t') {
                sb.append(' ');
            } else if (!Character.isISOControl(c) && encoder.canEncode(c)) {
                sb.append(c);
            } else {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    private static String money(BigDecimal value) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(value).replace(' ', ' ').replace(' ', ' ');
    }

    private static String date(LocalDate date) {
        return date == null ? "-" : date.format(DATE);
    }
}
