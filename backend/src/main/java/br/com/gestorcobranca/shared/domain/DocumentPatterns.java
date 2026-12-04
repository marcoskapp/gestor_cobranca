package br.com.gestorcobranca.shared.domain;

import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reconhecimento único de CNPJ alfanumérico em texto livre (issue #41, fatia A): o mesmo critério para logs, texto
 * enviado a provedores de IA, recusa de dado pessoal em templates e mascaramento para exibição. Nenhum outro lugar deve
 * reconhecer CPF/CNPJ por regex própria.
 * <p>
 * Candidato: 12 caracteres {@code [0-9A-Za-z]} seguidos de 2 dígitos, com ou sem a pontuação da máscara
 * ({@code XX.XXX.XXX/XXXX-NN}), sem letra ou dígito colado antes ou depois, e com ao menos uma letra (o CNPJ só numérico
 * continua com as regras numéricas de cada consumidor). Reconhecido quando:
 * <ul>
 *   <li>tem a barra entre os grupos de 8 e 4 caracteres (própria do CNPJ) — reconhecido mesmo com dígito verificador
 *   errado (documento digitado com erro continua sendo dado pessoal); ou</li>
 *   <li>não tem pontuação e o dígito verificador confere (módulo 11 sobre o código ASCII − 48, em maiúsculas) — sem a
 *   conferência, identificadores e códigos alfanuméricos seriam mascarados por coincidência.</li>
 * </ul>
 * Caracteres de largura total viram ASCII só para reconhecer (um por um, sem mudar o comprimento); o texto devolvido
 * só muda nos CNPJs reconhecidos. Outras formas compatíveis (dígitos matemáticos, circulados) são resíduo aceito. A
 * regex é linear, sem aninhamento.
 */
public final class DocumentPatterns {

    private static final Pattern CANDIDATE = Pattern.compile(
            "(?<![0-9A-Za-z])([0-9A-Za-z]{2})(\\.?)([0-9A-Za-z]{3})(\\.?)([0-9A-Za-z]{3})(/?)([0-9A-Za-z]{4})(-?)([0-9]{2})"
                    + "(?![0-9A-Za-z])");
    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern CANONICAL = Pattern.compile("[0-9A-Z]{12}[0-9]{2}");
    private static final char FULL_WIDTH_FIRST = (char) 0xFF01;
    private static final char FULL_WIDTH_LAST = (char) 0xFF5E;
    private static final int FULL_WIDTH_OFFSET = 0xFEE0;
    private static final int[] W1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] W2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    /** Um CNPJ alfanumérico reconhecido: a forma canônica (14 caracteres, maiúsculas) e o trecho original. */
    public record Found(String canonical, String original) {

        /** Forma mascarada para exibição e logs: {@code **.XXX.XXX/XXXX-**} (mesmas posições de {@link Document#masked()}). */
        public String masked() {
            return "**." + canonical.substring(2, 5) + "." + canonical.substring(5, 8) + "/" + canonical.substring(8, 12)
                    + "-**";
        }
    }

    private DocumentPatterns() {
    }

    /** O texto contém algum CNPJ alfanumérico reconhecido. */
    public static boolean containsAlphanumericCnpj(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        Matcher m = CANDIDATE.matcher(foldWidth(text));
        while (m.find()) {
            if (recognize(m) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Troca cada CNPJ alfanumérico reconhecido pelo texto que {@code replacement} devolver; o resto do texto fica
     * exatamente igual (sem nenhum reconhecido, devolve o próprio {@code text}).
     */
    public static String replaceAlphanumericCnpj(String text, Function<Found, String> replacement) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        // mesmo comprimento: os índices do texto convertido valem para o original
        Matcher m = CANDIDATE.matcher(foldWidth(text));
        StringBuilder out = null;
        int last = 0;
        while (m.find()) {
            Found found = recognize(m);
            if (found == null) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(text.length());
            }
            out.append(text, last, m.start()).append(replacement.apply(found));
            last = m.end();
        }
        return out == null ? text : out.append(text, last, text.length()).toString();
    }

    /** Mascara os CNPJs alfanuméricos reconhecidos ({@link Found#masked()}). */
    public static String maskAlphanumericCnpj(String text) {
        return replaceAlphanumericCnpj(text, Found::masked);
    }

    /**
     * CNPJ alfanumérico canônico válido: 12 caracteres {@code [0-9A-Z]}, 2 dígitos verificadores, ao menos uma letra e
     * não um caractere só repetido.
     */
    public static boolean isValidAlphanumericCnpj(String canonical) {
        if (canonical == null || !CANONICAL.matcher(canonical).matches() || !LETTER.matcher(canonical).find()) {
            return false;
        }
        return digit(canonical, W1) == canonical.charAt(12) - '0' && digit(canonical, W2) == canonical.charAt(13) - '0';
    }

    private static Found recognize(Matcher m) {
        String raw = m.group();
        if (!LETTER.matcher(raw).find()) {
            return null;
        }
        String canonical = (m.group(1) + m.group(3) + m.group(5) + m.group(7) + m.group(9)).toUpperCase(Locale.ROOT);
        // a barra entre os grupos de 8 e 4 caracteres é própria do CNPJ
        boolean slashed = !m.group(6).isEmpty();
        return slashed || isValidAlphanumericCnpj(canonical) ? new Found(canonical, raw) : null;
    }

    private static int digit(String value, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (value.charAt(i) - '0') * weights[i];
        }
        int r = sum % 11;
        return r < 2 ? 0 : 11 - r;
    }

    /** Largura total (U+FF01–U+FF5E) vira ASCII, caractere por caractere; nada mais muda. */
    private static String foldWidth(String text) {
        char[] chars = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= FULL_WIDTH_FIRST && c <= FULL_WIDTH_LAST) {
                if (chars == null) {
                    chars = text.toCharArray();
                }
                chars[i] = (char) (c - FULL_WIDTH_OFFSET);
            }
        }
        return chars == null ? text : new String(chars);
    }
}
