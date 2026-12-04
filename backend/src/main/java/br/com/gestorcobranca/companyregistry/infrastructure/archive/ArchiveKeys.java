package br.com.gestorcobranca.companyregistry.infrastructure.archive;

import java.util.regex.Pattern;

/** Chaves dos zips: sempre {@code reference/companyregistry/AAAA-MM/<nome da lista fechada>}. */
final class ArchiveKeys {

    static final String PREFIX = "reference/companyregistry/";
    private static final Pattern RELATIVE = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])/(Empresas|Estabelecimentos)\\d\\.zip$");

    private ArchiveKeys() {
    }

    static String full(String relative) {
        if (relative == null || !RELATIVE.matcher(relative).matches()) {
            throw new IllegalArgumentException("chave fora do formato da base do CNPJ");
        }
        return PREFIX + relative;
    }
}
