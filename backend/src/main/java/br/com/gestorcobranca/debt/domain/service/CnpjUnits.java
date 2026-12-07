package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.shared.domain.Document;

import java.util.Optional;

/**
 * Matriz e filial pelo número do CNPJ (decisão 1847): a ordem {@code 0001} é a matriz; as demais, filiais. A base aberta
 * guardada não traz o indicador de matriz da Receita (decisão 1769), e a ordem 0001 é a convenção da própria Receita
 * para a matriz. Vale também para o CNPJ alfanumérico (valor do caractere = código ASCII − 48).
 */
public final class CnpjUnits {

    private static final String HEADQUARTERS_ORDER = "0001";

    private CnpjUnits() {
    }

    /** A matriz da mesma empresa, se o documento for de filial; vazio para matriz ou CPF. */
    public static Optional<Document> headquartersOf(Document document) {
        if (document == null || document.type() != Document.DocumentType.CNPJ) {
            return Optional.empty();
        }
        String number = document.number();
        if (number.substring(8, 12).equals(HEADQUARTERS_ORDER)) {
            return Optional.empty();
        }
        String twelve = number.substring(0, 8) + HEADQUARTERS_ORDER;
        int first = digit(twelve);
        int second = digit(twelve + first);
        return Optional.of(new Document(Document.DocumentType.CNPJ, twelve + first + second));
    }

    private static int digit(String base) {
        int sum = 0;
        int weight = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            sum += (base.charAt(i) - '0') * weight;
            weight = weight == 9 ? 2 : weight + 1;
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
