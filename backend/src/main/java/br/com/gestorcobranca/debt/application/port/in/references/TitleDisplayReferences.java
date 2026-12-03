package br.com.gestorcobranca.debt.application.port.in.references;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Referência de exibição dos títulos de um credor, em lote (ADR 0013, RS-127/RS-130). Usada só pelo settlement, na
 * leitura do arquivo de baixas e da ficha do demonstrativo do portal do credor, com o credor do ator.
 * <p>
 * Garantias: só títulos do {@code creditorId} informado (título de outro credor, ou credor fora do escopo do ator, é
 * omitido do resultado, sem erro); no máximo {@link #MAX_BATCH} ids por chamada (o chamador divide em lotes); somente
 * a forma de exibição ({@code displayExternalId}), nunca o valor gravado.
 */
public interface TitleDisplayReferences {

    int MAX_BATCH = 1000;

    Map<UUID, TitleDisplay> displayReferences(UUID creditorId, Set<UUID> titleIds);

    /**
     * @param displayReference  identificação do título no credor, como veio na carga ({@code externalId}, com
     *                          {@code /parcela} quando houver), ou a forma mascarada quando o titular foi anonimizado
     * @param titleReference    a mesma identificação, sem a parcela
     * @param installmentNumber parcela do título no credor (nula quando não há)
     * @param masked            a referência é a forma mascarada (titular anonimizado: "dados do titular eliminados")
     * @param contractReference identificação do contrato de origem no credor (forma de exibição); nulo sem contrato
     * @param currentStatus     situação atual do título (OPEN, SETTLED, SUSPENDED, CANCELLED, RETURNED)
     */
    record TitleDisplay(String displayReference, String titleReference, Integer installmentNumber, boolean masked,
                        String contractReference, String currentStatus) {
    }
}
