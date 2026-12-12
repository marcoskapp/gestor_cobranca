package br.com.gestorcobranca.identity.application.service;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Forma reduzida do nome de um usuário da assessoria mostrada a quem está fora dela (decisão 1893): primeiro nome e
 * inicial do último sobrenome. O cadastro aceita qualquer caractere no nome; aqui saem os de controle, os de direção do
 * texto (bidi) e as marcas U+061C, U+200E e U+200F, para que um nome não imite outro na tela do credor. Um primeiro
 * termo com "@" ou dígito (e-mail ou telefone no campo nome) dá nulo, e o chamador mostra só "Assessoria".
 */
final class ShortDisplayName {

    static final int MAX_LENGTH = 40;

    private ShortDisplayName() {
    }

    /** @return "Ana S.", só "Ana" com um nome só, ou nulo se nada sobrar depois do saneamento */
    static String of(String fullName) {
        if (fullName == null) {
            return null;
        }
        String clean = Normalizer.normalize(fullName, Normalizer.Form.NFC)
                .replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ")
                .replaceAll("^[\\s\\p{Z}]+|[\\s\\p{Z}]+$", "");
        if (clean.isEmpty()) {
            return null;
        }
        String[] parts = clean.split("[\\s\\p{Z}]+");
        if (notAName(parts[0])) {
            return null;
        }
        String first = cut(parts[0]);
        if (parts.length == 1) {
            return first;
        }
        String last = parts[parts.length - 1];
        if (notAName(last)) {
            return first;
        }
        int initial = last.codePointAt(0);
        String letter = Character.isLetter(initial) ? new String(Character.toChars(initial)).toUpperCase(Locale.ROOT) + "." : "";
        return letter.isEmpty() ? first : first + " " + letter;
    }

    /** E-mail ou telefone digitado no campo nome não é nome (SEG-20261211-03). */
    private static boolean notAName(String word) {
        return word.indexOf('@') >= 0 || word.codePoints().anyMatch(Character::isDigit);
    }

    private static String cut(String word) {
        if (word.codePointCount(0, word.length()) <= MAX_LENGTH - 3) {
            return word;
        }
        return word.substring(0, word.offsetByCodePoints(0, MAX_LENGTH - 3));
    }
}
