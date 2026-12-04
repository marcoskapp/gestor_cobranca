package br.com.gestorcobranca.companyregistry.domain.model;

import java.util.Optional;

/** Situação cadastral do estabelecimento na Receita Federal, com o código do arquivo dos dados abertos. */
public enum RegistrationStatus {
    NULL_REGISTRATION(1), ACTIVE(2), SUSPENDED(3), UNFIT(4), CLOSED(8);

    private final int code;

    RegistrationStatus(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    /** Lê o código do arquivo ("01", "02", "03", "04", "08"); qualquer outro valor fica vazio. */
    public static Optional<RegistrationStatus> fromFileCode(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 2) {
            return Optional.empty();
        }
        for (int i = 0; i < raw.length(); i++) {
            if (raw.charAt(i) < '0' || raw.charAt(i) > '9') {
                return Optional.empty();
            }
        }
        return fromCode(Integer.parseInt(raw));
    }

    public static Optional<RegistrationStatus> fromCode(int code) {
        for (RegistrationStatus status : values()) {
            if (status.code == code) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }
}
