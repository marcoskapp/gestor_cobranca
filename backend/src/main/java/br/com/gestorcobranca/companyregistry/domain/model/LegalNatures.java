package br.com.gestorcobranca.companyregistry.domain.model;

/**
 * Naturezas jurídicas tratadas como pessoa natural (decisão 1773c): empresário individual (213-5) e o grupo 4 da
 * tabela de naturezas jurídicas, "Pessoas Físicas" (401-4, 402-2, 408-1, 409-0, 411-1, 412-0 e qualquer outra do
 * grupo). A mesma regra está no {@code check} das tabelas da base (V2700): mudar exige migration.
 */
public final class LegalNatures {

    public static final int INDIVIDUAL_ENTREPRENEUR = 2135;

    private LegalNatures() {
    }

    public static boolean isNaturalPerson(int legalNature) {
        return legalNature == INDIVIDUAL_ENTREPRENEUR || (legalNature >= 4000 && legalNature <= 4999);
    }

    /**
     * Código de 4 dígitos do arquivo ("2135"), de 1000 a 9999 (o intervalo do {@code check} da V2700); fora disso, -1 —
     * "0000" (não informada) deixa a empresa sem natureza, tratada como pessoa natural, em vez de derrubar a carga.
     */
    public static int fromFileCode(String raw) {
        if (raw == null || raw.length() != 4) {
            return -1;
        }
        for (int i = 0; i < 4; i++) {
            if (raw.charAt(i) < '0' || raw.charAt(i) > '9') {
                return -1;
            }
        }
        int value = Integer.parseInt(raw);
        return value >= 1000 ? value : -1;
    }
}
