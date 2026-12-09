package br.com.gestorcobranca.negotiation.domain.model.term;

import br.com.gestorcobranca.negotiation.domain.service.TermText;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Texto que o credor define no termo de acordo. As seções geradas pela plataforma (partes, débitos, condições,
 * pagamentos, quebra, declaração e emissão) não fazem parte do modelo e não podem ser substituídas.
 *
 * @param title          título do documento (nulo = título padrão)
 * @param preamble       texto antes das seções da plataforma, depois da identificação das partes
 * @param clauses        cláusulas adicionais, depois da declaração
 * @param forum          cláusula de foro
 * @param signingCity    cidade de assinatura
 * @param debtorDocument CPF/CNPJ do devedor mascarado ou completo
 */
public record TermTemplateContent(String title, String preamble, String clauses, String forum, String signingCity,
                                  DebtorDocumentDisplay debtorDocument) {

    public static final String DEFAULT_TITLE = "TERMO DE ACORDO E CONFISSÃO DE DÍVIDA";
    public static final int TITLE_MAX = 120;
    public static final int PREAMBLE_MAX = 4_000;
    public static final int CLAUSES_MAX = 10_000;
    public static final int FORUM_MAX = 600;
    public static final int CITY_MAX = 80;
    /** Formato do texto canônico (hash); mudar o formato exige nova versão, nunca alterar a v1. */
    static final String CANONICAL_FORMAT = "term-template-v1";

    /** Normaliza e valida (as mensagens dizem qual campo corrigir). */
    public TermTemplateContent {
        title = TermText.normalize("title", "título", title, TITLE_MAX, false, false);
        preamble = TermText.normalize("preamble", "texto de abertura", preamble, PREAMBLE_MAX, true, true);
        clauses = TermText.normalize("clauses", "cláusulas adicionais", clauses, CLAUSES_MAX, true, true);
        forum = TermText.normalize("forum", "foro", forum, FORUM_MAX, true, true);
        signingCity = TermText.normalize("signingCity", "cidade de assinatura", signingCity, CITY_MAX, false, false);
        debtorDocument = debtorDocument == null ? DebtorDocumentDisplay.MASKED : debtorDocument;
    }

    /** O modelo padrão da plataforma: título padrão, sem textos do credor, documento mascarado. */
    public static TermTemplateContent platformDefault() {
        return new TermTemplateContent(null, null, null, null, null, DebtorDocumentDisplay.MASKED);
    }

    public String effectiveTitle() {
        return title == null ? DEFAULT_TITLE : title;
    }

    /** Há texto do credor que precisa da regra de prevalência das seções da plataforma. */
    public boolean hasCreditorText() {
        return preamble != null || clauses != null || forum != null;
    }

    /**
     * Texto canônico (formato v1, congelado): cada campo com nome e tamanho, para que o SHA-256 identifique
     * exatamente o conteúdo publicado.
     */
    public String canonical() {
        StringBuilder sb = new StringBuilder(CANONICAL_FORMAT).append('\n');
        field(sb, "title", title);
        field(sb, "preamble", preamble);
        field(sb, "clauses", clauses);
        field(sb, "forum", forum);
        field(sb, "signingCity", signingCity);
        field(sb, "debtorDocument", debtorDocument.name());
        return sb.toString();
    }

    public String sha256() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void field(StringBuilder sb, String name, String value) {
        sb.append(name).append(':');
        if (value == null) {
            sb.append("-\n");
        } else {
            sb.append(value.length()).append(':').append(value).append('\n');
        }
    }
}
