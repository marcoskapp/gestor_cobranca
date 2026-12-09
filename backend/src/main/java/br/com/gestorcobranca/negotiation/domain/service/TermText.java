package br.com.gestorcobranca.negotiation.domain.service;

import br.com.gestorcobranca.negotiation.domain.model.term.TermVariable;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.DocumentPatterns;

import java.nio.charset.CharsetEncoder;
import java.nio.charset.Charset;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regras do texto que o credor escreve no modelo do termo e a inserção dos campos.
 * <ul>
 *   <li>Só caracteres que a fonte do PDF desenha (Windows-1252), quebra de linha onde o campo permite e nenhum
 *       caractere de controle ou de direção de texto — o que se vê no editor é o que sai no PDF.</li>
 *   <li>Campos só da lista fechada {@link TermVariable}, escritos {@code {{nome}}}; nenhuma outra sintaxe de modelo
 *       ({@code ${}}, {@code #{}}, {@code <%}) e nenhuma chave solta.</li>
 *   <li>Sem documento, e-mail, telefone, endereço de site ou sequência longa de dígitos (conta, chave Pix) no texto
 *       fixo: dados das partes vêm dos campos, e o termo não pode indicar outro destino de pagamento.</li>
 *   <li>A inserção é de passagem única: um valor que contenha {@code {{x}}} sai literalmente.</li>
 * </ul>
 */
public final class TermText {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.]+)\\s*}}");
    private static final Pattern FOREIGN_SYNTAX = Pattern.compile("\\$\\{|#\\{|<%|%>|\\{%|\\{\\{|}}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern DOCUMENT = Pattern.compile(
            "\\b\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}\\b|\\b\\d{2}\\.?\\d{3}\\.?\\d{3}/?\\d{4}-?\\d{2}\\b");
    private static final Pattern PHONE = Pattern.compile(
            "(?:\\+?55[\\s-]?)?\\(?\\b\\d{2}\\)?[\\s-]?9?\\d{4}[\\s-]?\\d{4}\\b");
    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)\\S+|\\b[a-z0-9-]+\\.(?:com|br|net|org|io|app)\\b");
    private static final Pattern RANDOM_KEY = Pattern.compile(
            "(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d(?:[.-]?\\d){7,}");
    private static final Charset PDF_CHARSET = Charset.forName("windows-1252");
    /** Linhas por campo (impede empurrar conteúdo para páginas em branco). */
    public static final int MAX_LINES = 120;
    /** Linha que imita uma seção travada (1 a 5) ou o aviso de prévia. */
    private static final Pattern RESERVED_LINE = Pattern.compile(
            "(?iu)^\\s*(?:[1-5]\\s*[.)\\-–]\\s*(?:d[ée]bitos|condi[çc][õo]es|pagamentos|quebra|declara[çc][ãa]o)"
                    + "|pr[ée]via\\s+para\\s+leitura)");

    private TermText() {
    }

    /**
     * Normaliza e valida um campo do modelo.
     *
     * @param field         nome do campo para a mensagem ("título", "cláusulas"…)
     * @param multiline     aceita quebras de linha
     * @param withVariables aceita campos {@code {{nome}}}
     * @return o texto normalizado (quebras {@code \n}, sem espaços nas pontas) ou nulo se vazio
     */
    public static String normalize(String key, String field, String text, int maxLength, boolean multiline,
                                   boolean withVariables) {
        try {
            return normalize(field, text, maxLength, multiline, withVariables);
        } catch (BusinessRuleException e) {
            // a tela mostra o motivo junto do campo: o campo e o motivo (sem o nome do campo) vão em details
            String prefix = capitalize(field) + ": ";
            String reason = e.getMessage().startsWith(prefix) ? e.getMessage().substring(prefix.length()) : e.getMessage();
            throw new BusinessRuleException(e.code(), e.getMessage(), Map.of("field", key, "reason", reason));
        }
    }

    /** Mesma regra, sem identificar o campo na recusa. */
    public static String normalize(String field, String text, int maxLength, boolean multiline, boolean withVariables) {
        if (text == null) {
            return null;
        }
        // espaços no fim das linhas e mais de uma linha em branco seguida não chegam ao PDF
        String value = text.replace("\r\n", "\n").replace('\r', '\n').replaceAll("[ \\t]+\n", "\n")
                .replaceAll("\n{3,}", "\n\n").strip();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > maxLength) {
            throw invalid("too_long", "%s: até %d caracteres".formatted(capitalize(field), maxLength));
        }
        if (value.lines().count() > MAX_LINES) {
            throw invalid("too_many_lines", "%s: até %d linhas".formatted(capitalize(field), MAX_LINES));
        }
        if (value.lines().anyMatch(l -> RESERVED_LINE.matcher(l).find())) {
            throw invalid("reserved", ("%s: não repita os títulos das seções geradas pela plataforma (débitos, "
                    + "condições, pagamentos, quebra, declaração) nem o aviso de prévia").formatted(capitalize(field)));
        }
        CharsetEncoder encoder = PDF_CHARSET.newEncoder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\n') {
                if (!multiline) {
                    throw invalid("line_break", "%s: escreva numa linha só".formatted(capitalize(field)));
                }
                continue;
            }
            if (Character.isISOControl(c) || !encoder.canEncode(c)) {
                throw invalid("character", "%s: o caractere \"%s\" não pode ser impresso no termo. Troque-o ou apague-o"
                        .formatted(capitalize(field), printable(c)));
            }
        }
        Matcher m = PLACEHOLDER.matcher(value);
        StringBuilder rest = new StringBuilder();
        while (m.find()) {
            if (!withVariables) {
                throw invalid("variable_not_allowed", "%s: não aceita campos".formatted(capitalize(field)));
            }
            if (TermVariable.byKey(m.group(1)).isEmpty()) {
                throw invalid("variable_unknown", "%s: o campo {{%s}} não existe. Use um dos campos da lista"
                        .formatted(capitalize(field), m.group(1)));
            }
            m.appendReplacement(rest, " ");
        }
        m.appendTail(rest);
        String fixed = rest.toString();
        if (FOREIGN_SYNTAX.matcher(fixed).find()) {
            throw invalid("syntax", "%s: escreva os campos como {{nome_do_campo}}, sem outros símbolos de chave"
                    .formatted(capitalize(field)));
        }
        if (containsContactOrPayment(fixed)) {
            throw invalid("personal_data", ("%s: o texto fixo não pode ter CPF, CNPJ, e-mail, telefone, site, chave Pix "
                    + "ou número de conta. Para os dados das partes, use os campos (ex.: {{credor_cnpj}})")
                    .formatted(capitalize(field)));
        }
        return value;
    }

    /** Campos usados num texto já validado. */
    public static Set<TermVariable> variables(String text) {
        Set<TermVariable> found = EnumSet.noneOf(TermVariable.class);
        if (text != null) {
            Matcher m = PLACEHOLDER.matcher(text);
            while (m.find()) {
                TermVariable.byKey(m.group(1)).ifPresent(found::add);
            }
        }
        return found;
    }

    /** Insere os valores numa passagem única (o resultado nunca é reavaliado). */
    public static String fill(String text, Map<TermVariable, String> values) {
        if (text == null) {
            return null;
        }
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            TermVariable v = TermVariable.byKey(m.group(1))
                    .orElseThrow(() -> new IllegalStateException("Campo desconhecido num modelo validado"));
            String value = values.get(v);
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? "-" : value));
        }
        m.appendTail(out);
        return out.toString();
    }

    static boolean containsContactOrPayment(String text) {
        return EMAIL.matcher(text).find() || DOCUMENT.matcher(text).find()
                || DocumentPatterns.containsAlphanumericCnpj(text) || PHONE.matcher(text).find()
                || URL.matcher(text).find() || RANDOM_KEY.matcher(text).find()
                || LONG_DIGITS.matcher(text).find();
    }

    private static String printable(char c) {
        return Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                ? "U+%04X".formatted((int) c) : String.valueOf(c);
    }

    private static String capitalize(String field) {
        return Character.toUpperCase(field.charAt(0)) + field.substring(1);
    }

    private static BusinessRuleException invalid(String code, String message) {
        return new BusinessRuleException("term_template.text_" + code, message);
    }
}
