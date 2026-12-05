package br.com.gestorcobranca.support;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CNPJ fictício válido e diferente a cada chamada, para assessorias criadas nos testes: o CNPJ é único entre as
 * assessorias (decisão 1801) e o banco dos ITs é compartilhado entre as classes. Raiz de 8 dígitos em sequência a partir de um ponto sorteado (nunca
 * {@code 11444777}, a do tenant da plataforma nos testes), filial 0001 e dígitos verificadores calculados.
 */
public final class TestCnpj {

    private static final String PLATFORM_ROOT = "11444777";

    private TestCnpj() {
    }

    /** Com máscara ({@code 00.000.000/0001-00}), como digitado na tela. */
    public static String next() {
        String digits = digits();
        return digits.substring(0, 2) + "." + digits.substring(2, 5) + "." + digits.substring(5, 8) + "/"
                + digits.substring(8, 12) + "-" + digits.substring(12);
    }

    /** Sequência da JVM a partir de um ponto sorteado: nunca repete dentro da execução (banco compartilhado entre ITs). */
    private static final AtomicInteger NEXT_ROOT =
            new AtomicInteger(ThreadLocalRandom.current().nextInt(10_000_000, 90_000_000));

    /** Só os 14 dígitos. */
    public static String digits() {
        String root;
        do {
            root = String.format("%08d", NEXT_ROOT.getAndIncrement() % 100_000_000);
        } while (root.equals(PLATFORM_ROOT) || root.chars().distinct().count() == 1);
        String base = root + "0001";
        String first = base + checkDigit(base);
        return first + checkDigit(first);
    }

    /** Outra unidade (filial) da mesma empresa: mesma raiz de {@code cnpjDigits}, filial {@code branch}. */
    public static String branch(String cnpjDigits, int branch) {
        String base = cnpjDigits.substring(0, 8) + String.format("%04d", branch);
        String first = base + checkDigit(base);
        return first + checkDigit(first);
    }

    private static int checkDigit(String digits) {
        int[] weights = digits.length() == 12 ? new int[]{5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2}
                : new int[]{6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (digits.charAt(i) - '0') * weights[i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
