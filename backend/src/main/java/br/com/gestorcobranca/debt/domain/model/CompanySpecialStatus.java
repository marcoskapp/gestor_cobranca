package br.com.gestorcobranca.debt.domain.model;

/**
 * Situação especial do CNPJ vinda da base aberta da Receita, em lista fechada (decisão 1834; o texto da Receita nunca
 * é guardado). Só {@link #JUDICIAL_RECOVERY} e {@link #BANKRUPTCY} pedem revisão humana (decisão 1772); as demais são
 * informativas.
 */
public enum CompanySpecialStatus {
    JUDICIAL_RECOVERY, BANKRUPTCY, LIQUIDATION, INTERVENTION, OTHER;

    /** Recuperação judicial ou falência: leva ao registro do marcador de insolvência, por decisão de uma pessoa. */
    public boolean insolvency() {
        return this == JUDICIAL_RECOVERY || this == BANKRUPTCY;
    }
}
