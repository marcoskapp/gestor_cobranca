package br.com.gestorcobranca.companyregistry.domain.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Situação especial do estabelecimento em lista fechada. A Receita publica texto livre; o texto nunca é guardado, só a
 * categoria (decisão 1769). Texto desconhecido vira {@link #OTHER}.
 */
public enum SpecialStatus {
    JUDICIAL_RECOVERY, BANKRUPTCY, LIQUIDATION, INTERVENTION, OTHER;

    /** Categoria do texto do arquivo; vazio quando não há situação especial. */
    public static Optional<SpecialStatus> classify(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String text = raw.strip().toUpperCase(Locale.ROOT);
        if (text.isEmpty()) {
            return Optional.empty();
        }
        if (text.startsWith("RECUPERACAO JUDICIAL")) {
            return Optional.of(JUDICIAL_RECOVERY);
        }
        if (text.equals("FALIDO") || text.startsWith("FALENCIA")) {
            return Optional.of(BANKRUPTCY);
        }
        if (text.equals("EM LIQUIDACAO") || text.startsWith("LIQUIDACAO")) {
            return Optional.of(LIQUIDATION);
        }
        if (text.startsWith("INTERVENCAO")) {
            return Optional.of(INTERVENTION);
        }
        return Optional.of(OTHER);
    }
}
