package br.com.gestorcobranca.debt.application.port.out;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Busca exata dos títulos de um credor pelo número do título ou do contrato de origem (portal do credor, Portal 2).
 * Igualdade pura (nunca {@code like}/prefixo), pelos índices {@code uk_debt_title_external} e
 * {@code uk_origin_contract_external} + {@code ix_debt_title_contract}; titular com dados eliminados fica de fora.
 */
public interface CreditorTitleSearchReader {

    /**
     * @param externalId  número exato já normalizado (o valor gravado do título ou do contrato)
     * @param portfolioId filtro opcional de carteira
     * @param afterDue    cursor: vencimento do último item da página anterior (nulo na primeira página)
     * @param afterId     cursor: id do último item da página anterior
     * @param limit       itens a ler (o serviço pede um a mais para saber se há próxima página)
     * @return ids em ordem de vencimento e id
     */
    List<UUID> find(UUID creditorId, String externalId, UUID portfolioId, LocalDate afterDue, UUID afterId, int limit);
}
