package br.com.gestorcobranca.creditorrequest.domain.service;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * Protocolo da instrução do credor (Portal 3, decisão 1939): {@code PC-XXXX-XXXX}, 8 caracteres aleatórios do alfabeto
 * base32 de Crockford (sem I, L, O e U: não se confundem ao ditar), 40 bits — nunca derivado do id (o prefixo do UUIDv7
 * é a hora e colide). Único por assessoria (índice {@code uq_request_protocol}); na colisão, o serviço sorteia de novo.
 */
public final class RequestProtocol {

    static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    public static final Pattern FORMAT = Pattern.compile("PC-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private RequestProtocol() {
    }

    public static String next() {
        StringBuilder sb = new StringBuilder("PC-");
        for (int i = 0; i < 8; i++) {
            if (i == 4) {
                sb.append('-');
            }
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
