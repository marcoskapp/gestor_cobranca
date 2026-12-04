package br.com.gestorcobranca.shared.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Documento de identificação fiscal brasileiro (CPF ou CNPJ) na forma canônica (ADR 0015): CPF com 11 dígitos; CNPJ
 * com 14 caracteres, numérico ou alfanumérico ({@code [0-9A-Z]{12}} e 2 dígitos verificadores), sempre em maiúsculas,
 * com os dígitos verificadores validados. É a chave principal de identidade de um devedor (RB01): nomes iguais nunca
 * bastam para consolidar pessoas.
 */
public record Document(DocumentType type, String number) {

    public enum DocumentType { CPF, CNPJ }

    public Document {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(number, "number");
        if (!isValid(type, number)) {
            throw new BusinessRuleException("document.invalid", "Documento %s inválido".formatted(type));
        }
    }

    /** Cria a partir de texto livre (com ou sem máscara), inferindo o tipo pelo tamanho. */
    public static Document parse(String raw) {
        if (raw == null) {
            throw new BusinessRuleException("document.required", "Documento obrigatório");
        }
        // largura total e formas compatíveis viram ASCII antes de tudo (mesma regra para CPF, CNPJ numérico e alfanumérico)
        raw = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        if (!hasOnlyMaskCharacters(raw)) {
            return parseAlphanumeric(raw);
        }
        String digits = raw.replaceAll("\\D", "");
        return switch (digits.length()) {
            case 11 -> new Document(DocumentType.CPF, digits);
            case 14 -> new Document(DocumentType.CNPJ, digits);
            default -> throw new BusinessRuleException("document.invalid", "Documento deve ter 11 (CPF) ou 14 (CNPJ) dígitos");
        };
    }

    private static final Pattern DOCUMENT_TEXT = Pattern.compile("[\\d.\\-/\\s]+");
    /** Separadores da máscara e espaços (o mesmo conjunto de {@link #DOCUMENT_INPUT}, sem os dígitos). */
    private static final Pattern MASK_SEPARATORS = Pattern.compile("[.\\-/\\s\\p{Zs}\\u2028\\u2029\\uFEFF]+");
    /** CNPJ alfanumérico sem máscara: 12 caracteres ASCII alfanuméricos e 2 dígitos verificadores. */
    private static final Pattern ALPHANUMERIC_CNPJ = Pattern.compile("[0-9A-Za-z]{12}[0-9]{2}");
    /** CNPJ alfanumérico com cada separador opcional só na sua posição da máscara ({@code XX.XXX.XXX/XXXX-NN}). */
    private static final Pattern MASKED_ALPHANUMERIC_CNPJ = Pattern.compile(
            "[0-9A-Za-z]{2}[.\\s\\p{Zs}]?[0-9A-Za-z]{3}[.\\s\\p{Zs}]?[0-9A-Za-z]{3}[/\\s\\p{Zs}]?[0-9A-Za-z]{4}"
                    + "[-\\s\\p{Zs}]?[0-9]{2}");
    /** Rótulo "CPF" colado a 11 dígitos (forma de CNPJ alfanumérico). */
    private static final Pattern LABELED_CPF = Pattern.compile("CPF(\\d{11})");
    private static final Pattern CPF_FORM = Pattern.compile("\\d{11}");
    private static final Pattern CNPJ_FORM = Pattern.compile("[0-9A-Z]{12}\\d{2}");

    /**
     * CNPJ alfanumérico (issue #41, fatia C; Receita, desde 31/07/2026): largura total vira ASCII (NFKC), os separadores
     * da máscara saem e as letras vão para maiúsculas com {@link java.util.Locale#ROOT} antes de conferir o dígito
     * verificador e de qualquer índice — "ab…" e "AB…" são o mesmo CNPJ. Qualquer outro caractere (letra de outro
     * alfabeto, rótulo, pontuação estranha) é recusado: nunca descartado (decisão 1775).
     */
    private static Document parseAlphanumeric(String raw) {
        String canonical = canonicalAlphanumeric(raw)
                .orElseThrow(() -> new BusinessRuleException("document.invalid", "Documento com caractere não aceito"));
        return new Document(DocumentType.CNPJ, canonical);
    }

    /**
     * Forma canônica de um candidato a CNPJ alfanumérico, sem validar o dígito verificador; vazio se não tiver a forma
     * ou se for um CPF válido com o rótulo "CPF" colado — essa combinação tem a forma de CNPJ alfanumérico e em cerca de
     * 0,26% dos casos passaria no dígito verificador do CNPJ: é recusada como rótulo, nunca lida como o CNPJ de outra
     * empresa (RB01).
     */
    private static Optional<String> canonicalAlphanumeric(String raw) {
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC).strip();
        // separador só nas posições da máscara (SEG-20261204-14): um rótulo com espaço ou pontuação antes de um CPF
        // ("CPF 529…", "CIC 529…") nunca vira um candidato de 14 caracteres
        if (!MASKED_ALPHANUMERIC_CNPJ.matcher(text).matches()) {
            return Optional.empty();
        }
        String compact = MASK_SEPARATORS.matcher(text).replaceAll("");
        if (!ALPHANUMERIC_CNPJ.matcher(compact).matches()) {
            return Optional.empty();
        }
        String canonical = compact.toUpperCase(java.util.Locale.ROOT);
        Matcher labeled = LABELED_CPF.matcher(canonical);
        if (labeled.matches() && validCpf(labeled.group(1))) {
            return Optional.empty();
        }
        return Optional.of(canonical);
    }
    /**
     * Entrada aceita por {@link #parse}: dígitos ASCII, os separadores da máscara ({@code . - /}) e qualquer espaço — o
     * mesmo conjunto do {@code \s} do JavaScript ({@code hasNonMaskCharacters} no frontend): ASCII, separadores Unicode
     * ({@code \p{Zs}}, como o NBSP e o espaço estreito de planilhas e PDFs), U+2028/U+2029 e o BOM.
     */
    private static final Pattern DOCUMENT_INPUT = Pattern.compile("[0-9.\\-/\\s\\p{Zs}\\u2028\\u2029\\uFEFF]*");

    /**
     * O texto só tem dígitos e separadores da máscara. Quem normaliza documento por conta própria confere isto antes de
     * descartar o que não é dígito (issue #41): letra nunca é descartada em silêncio.
     */
    public static boolean hasOnlyMaskCharacters(String raw) {
        return raw != null && DOCUMENT_INPUT.matcher(raw).matches();
    }

    /** Tudo o que não é dígito ASCII nem letra: separadores da máscara, espaços e ruído de leitura (OCR, planilha). */
    private static final Pattern NOT_KEY_CHARACTER = Pattern.compile("[^0-9\\p{L}]+");

    /**
     * Chave de comparação de um documento digitado ou lido (agrupar, comparar, filtrar), sem validar: mantém só dígitos
     * ASCII e letras, estas em maiúsculas com {@link java.util.Locale#ROOT}. Sem letras, é igual aos dígitos do texto
     * (mesmo resultado do antigo {@code replaceAll("\\D", "")}); letras nunca são descartadas (issue #41): dois CNPJs
     * alfanuméricos que só diferem nas letras têm chaves diferentes.
     */
    public static String canonicalKey(String raw) {
        if (raw == null) {
            return "";
        }
        return NOT_KEY_CHARACTER.matcher(raw).replaceAll("").toUpperCase(java.util.Locale.ROOT);
    }

    /** A chave tem ao menos um dígito: sem dígito ("N/A", "não informado") não identifica documento. */
    public static boolean keyHasDigit(String key) {
        return key != null && key.chars().anyMatch(c -> c >= '0' && c <= '9');
    }
    private static final Pattern NON_DIGIT = Pattern.compile("\\D");
    /**
     * Trecho numérico: dígitos com qualquer separador que não seja letra entre eles (pontuação, espaço, tabulação,
     * espaço não separável, {@code _ : |}…), para nenhum separador esconder um documento da máscara. Linear: uma classe,
     * sem aninhamento.
     */
    private static final Pattern NUMERIC_TOKEN = Pattern.compile("[0-9](?:[^\\p{L}]*[0-9])?");

    /**
     * O texto inteiro é um CPF ou CNPJ válido (só dígitos, pontuação e espaços; 11 ou 14 dígitos com dígitos
     * verificadores corretos). Vazio para qualquer outro texto.
     */
    public static Optional<Document> detect(String text) {
        if (text != null && !DOCUMENT_TEXT.matcher(text.trim()).matches()) {
            // CNPJ alfanumérico (issue #41): o texto inteiro, com ou sem máscara, com dígito verificador correto
            return canonicalAlphanumeric(text.trim()).filter(n -> isValid(DocumentType.CNPJ, n))
                    .map(n -> new Document(DocumentType.CNPJ, n));
        }
        if (text == null) {
            return Optional.empty();
        }
        String digits = NON_DIGIT.matcher(text).replaceAll("");
        if (digits.length() == 11 && isValid(DocumentType.CPF, digits)
                || digits.length() == 14 && isValid(DocumentType.CNPJ, digits)) {
            return Optional.of(parse(digits));
        }
        return Optional.empty();
    }

    /**
     * Texto para exibir a terceiros sem expor documento (decisão 1472): o texto inteiro que é CPF/CNPJ vira a forma
     * mascarada; em qualquer outro texto, todo CPF/CNPJ válido que apareça em qualquer posição de um trecho numérico
     * (dígitos com ou sem pontuação e espaços — ex.: o identificador de título {@code 52998224725-001},
     * {@code 0052998224725}, {@code 529982247-25-001}) tem os mesmos dígitos de {@link #masked()} trocados por
     * {@code *}, no lugar, mantendo o resto. Mascarar por coincidência (cerca de 1% das janelas de 11 dígitos) é o lado
     * seguro. CPF sem os zeros à esquerda não é reconhecido. Só para identificadores curtos (referência de título ou
     * contrato): em texto livre, números sem relação se juntariam num trecho e seriam mascarados por coincidência.
     * Resíduo aceito: letras usadas como separador entre os grupos ({@code 529a982b247c25}) não são reconhecidas.
     */
    public static String maskIfDocument(String text) {
        if (text == null) {
            return null;
        }
        // dígitos de largura total e outras formas compatíveis viram ASCII (o texto é só para exibição)
        text = Normalizer.normalize(text, Normalizer.Form.NFKC);
        Optional<Document> whole = detect(text);
        if (whole.isPresent()) {
            return whole.get().masked();
        }
        // CNPJ alfanumérico (issue #41): mesmas posições de masked() escondidas no lugar, antes dos trechos numéricos
        text = DocumentPatterns.replaceAlphanumericCnpj(text, found -> hideAlphanumeric(found.original()));
        return NUMERIC_TOKEN.matcher(text).replaceAll(m -> Matcher.quoteReplacement(maskEmbedded(m.group())));
    }

    /** Esconde os caracteres 1, 2, 13 e 14 do CNPJ alfanumérico (ignorando a pontuação), no lugar. */
    private static String hideAlphanumeric(String original) {
        StringBuilder out = new StringBuilder(original);
        int seen = 0;
        for (int i = 0; i < out.length(); i++) {
            if (Character.isLetterOrDigit(out.charAt(i))) {
                if (seen == 0 || seen == 1 || seen == 12 || seen == 13) {
                    out.setCharAt(i, '*');
                }
                seen++;
            }
        }
        return out.toString();
    }

    private static String maskEmbedded(String token) {
        List<Integer> at = new ArrayList<>();
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c >= '0' && c <= '9') {
                at.add(i);
                digits.append(c);
            }
        }
        // a união de todas as janelas válidas: um CNPJ que valha por coincidência não esconde só parte de um CPF real
        StringBuilder out = new StringBuilder(token);
        for (int i = 0; i + 11 <= at.size(); i++) {
            if (i + 14 <= at.size() && isValid(DocumentType.CNPJ, digits.substring(i, i + 14))) {
                hide(out, at, i, i + 1, i + 12, i + 13);
            }
            if (isValid(DocumentType.CPF, digits.substring(i, i + 11))) {
                hide(out, at, i, i + 1, i + 2, i + 9, i + 10);
            }
        }
        return out.toString();
    }

    private static void hide(StringBuilder out, List<Integer> at, int... digitIndexes) {
        for (int d : digitIndexes) {
            out.setCharAt(at.get(d), '*');
        }
    }

    /**
     * @param number forma canônica: CPF só com dígitos; CNPJ com dígitos ou alfanumérico (12 caracteres {@code [0-9A-Z]},
     *               em maiúsculas, e 2 dígitos verificadores calculados sobre o código ASCII − 48)
     */
    public static boolean isValid(DocumentType type, String number) {
        if (number == null) {
            return false;
        }
        return switch (type) {
            case CPF -> CPF_FORM.matcher(number).matches() && validCpf(number);
            case CNPJ -> CNPJ_FORM.matcher(number).matches() && validCnpj(number);
        };
    }

    /** Forma mascarada para exibição e logs: ***.456.789-** / **.345.678/0001-** */
    public String masked() {
        return switch (type) {
            case CPF -> "***." + number.substring(3, 6) + "." + number.substring(6, 9) + "-**";
            case CNPJ -> "**." + number.substring(2, 5) + "." + number.substring(5, 8) + "/" + number.substring(8, 12) + "-**";
        };
    }

    /**
     * Raiz do CNPJ: os 8 primeiros caracteres (dígitos ou, no CNPJ alfanumérico, letras), comuns à matriz e às filiais da mesma empresa. Vazio para CPF. O agrupamento
     * por grupo econômico além da raiz depende de consulta cadastral externa (issue #31).
     */
    public java.util.Optional<String> cnpjRoot() {
        return type == DocumentType.CNPJ ? java.util.Optional.of(number.substring(0, 8)) : java.util.Optional.empty();
    }

    /** Número do estabelecimento do CNPJ (4 caracteres depois da raiz: {@code 0001} é a matriz). Vazio para CPF. */
    public java.util.Optional<String> cnpjBranch() {
        return type == DocumentType.CNPJ ? java.util.Optional.of(number.substring(8, 12)) : java.util.Optional.empty();
    }

    /** Matriz pelo sufixo do CNPJ ({@code 0001}); falso para CPF. */
    public boolean isHeadOffice() {
        return cnpjBranch().map("0001"::equals).orElse(false);
    }

    public String formatted() {
        return switch (type) {
            case CPF -> "%s.%s.%s-%s".formatted(number.substring(0, 3), number.substring(3, 6), number.substring(6, 9), number.substring(9));
            case CNPJ -> "%s.%s.%s/%s-%s".formatted(number.substring(0, 2), number.substring(2, 5), number.substring(5, 8), number.substring(8, 12), number.substring(12));
        };
    }

    private static boolean validCpf(String cpf) {
        if (cpf.length() != 11 || cpf.chars().distinct().count() == 1) {
            return false;
        }
        return checkDigit(cpf, 9, 10) == cpf.charAt(9) - '0'
                && checkDigit(cpf, 10, 11) == cpf.charAt(10) - '0';
    }

    private static int checkDigit(String cpf, int length, int startWeight) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (cpf.charAt(i) - '0') * (startWeight - i);
        }
        int mod = (sum * 10) % 11;
        return mod == 10 ? 0 : mod;
    }

    private static boolean validCnpj(String cnpj) {
        if (cnpj.length() != 14 || cnpj.chars().distinct().count() == 1) {
            return false;
        }
        int[] w1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] w2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        return cnpjDigit(cnpj, w1) == cnpj.charAt(12) - '0'
                && cnpjDigit(cnpj, w2) == cnpj.charAt(13) - '0';
    }

    private static int cnpjDigit(String cnpj, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (cnpj.charAt(i) - '0') * weights[i];
        }
        int mod = sum % 11;
        return mod < 2 ? 0 : 11 - mod;
    }

    @Override
    public String toString() {
        // nunca expor o número completo em toString (evita vazamento acidental em logs)
        return type + "(" + masked() + ")";
    }
}
