package br.com.gestorcobranca.creditorrequest.domain.model;

import br.com.gestorcobranca.shared.domain.Guard;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Texto de uma mensagem (fase C2): normalizado (quebras de linha {@code \n}, forma NFC, sem espaços nas pontas),
 * obrigatório e com até {@value #MAX_LENGTH} caracteres. Recusa NUL e caracteres de controle C0 e C1 (exceto quebra de linha e
 * tabulação; inclui U+0085) e os de direção do texto (U+061C, U+200E, U+200F, U+202A–U+202E, U+2066–U+2069), que
 * disfarçam o que se lê (decisão 1885). A mesma regra vale na
 * web (tamanho) e aqui (todas). O texto pode ter dado pessoal: nunca vai para mensagem de erro, log, evento ou métrica.
 */
public final class MessageText {

    public static final int MAX_LENGTH = 4000;
    private static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]|[\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]");

    private MessageText() {
    }

    /** @return o texto normalizado, pronto para gravar */
    public static String normalize(String raw) {
        String text = raw == null ? "" : Normalizer.normalize(raw.replace("\r\n", "\n"), Normalizer.Form.NFC).strip();
        Guard.require(!text.isEmpty(), "creditor_request.text_required", "Escreva a mensagem");
        Guard.require(text.codePointCount(0, text.length()) <= MAX_LENGTH, "creditor_request.text_too_long",
                "A mensagem pode ter até %d caracteres".formatted(MAX_LENGTH));
        Guard.require(!FORBIDDEN.matcher(text).find(), "creditor_request.text_invalid",
                "A mensagem tem caracteres que não são aceitos. Apague-os e tente de novo");
        return text;
    }
}
