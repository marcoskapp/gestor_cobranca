package br.com.gestorcobranca.debt.application.port.in.creditor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Títulos do credor no portal do credor (Portal 2, ADR 0017). O credor vem sempre do ator {@code CREDITOR}; cada
 * método confere o tipo do ator e a permissão e roda na própria transação somente leitura, com o tempo limite das
 * fontes do portal ({@code CreditorPortalReadTimeout}). Nenhum método recebe o credor.
 */
public interface CreditorTitleQueries {

    /** Itens por página da busca. */
    int PAGE_SIZE = 50;
    /** Tamanho máximo do termo da busca. */
    int TERM_MAX = 80;

    /**
     * Busca exata ({@code CREDITOR_PORTAL_OVERVIEW}) pelo número do título <b>ou</b> do contrato de origem no credor
     * — nunca por prefixo, trecho ou documento. Termo fora do padrão, inexistente, de outro credor ou de titular com
     * dados eliminados → página vazia (a mesma resposta, sem erro). Ordem: vencimento e id; o cursor é opaco.
     * O termo nunca vai para log, métrica ou evento.
     */
    TitlePage search(TitleSearch query);

    /**
     * Título do credor do ator ({@code CREDITOR_PORTAL_OVERVIEW}); de outro credor → vazio com {@code SCOPE_DENIED} no
     * log de acesso; inexistente → vazio. Titular com dados eliminados: referência mascarada, sem documento.
     */
    Optional<CreditorTitle> title(UUID titleId);

    /**
     * Nome do titular do título ({@code CREDITOR_DEBTOR_NAME_VIEW}), com {@code SENSITIVE_DATA_VIEWED} no log de acesso
     * ({@code origin=creditor_portal}, {@code resource=debtor_name}, {@code resourceId} = título — nunca o nome). Título
     * de outro credor ou inexistente → 404 ({@code SCOPE_DENIED} para outro credor). Titular com dados eliminados →
     * {@code anonymized}, sem nome e sem registro.
     */
    DebtorName debtorName(UUID titleId);

    /** Carteiras do credor do ator, pelo nome ({@code CREDITOR_PORTAL_OVERVIEW}). */
    List<PortfolioOption> portfolios();

    /**
     * @param term        número do título ou do contrato no credor (exato, até {@value #TERM_MAX} caracteres)
     * @param portfolioId filtro opcional de carteira (de outro credor → página vazia)
     * @param cursor      posição devolvida pela página anterior (nulo na primeira)
     */
    record TitleSearch(String term, UUID portfolioId, String cursor) {
    }

    /** @param nextCursor nulo quando não há mais itens */
    record TitlePage(List<CreditorTitle> items, String nextCursor) {
    }

    record PortfolioOption(UUID id, String name) {
    }

    /**
     * Título em lista branca (sem nome do devedor, contato, observação, texto do motivo, lote ou ids internos além do
     * próprio título e da carteira).
     *
     * @param displayReference   número do título no credor como veio na carga (com {@code /parcela}), ou a forma
     *                           mascarada quando o titular teve os dados eliminados
     * @param masked             referência mascarada (titular com dados eliminados)
     * @param contractReference  número do contrato de origem no credor (forma de exibição); nulo sem contrato
     * @param documentMasked     documento do devedor mascarado; nulo com os dados eliminados
     * @param status             OPEN, SETTLED, CANCELLED, SUSPENDED ou RETURNED
     * @param cancellationReason motivo codificado do cancelamento (só em CANCELLED; nulo sem código)
     * @param suspension         só em SUSPENDED: CREDITOR_IMPORT_PAID ou CREDITOR_IMPORT_CANCELLED (o credor informou
     *                           pagamento ou cancelamento na carga), CREDITOR (pedido do credor por outro caminho) ou
     *                           AGENCY (pela assessoria) — nunca o texto do motivo
     * @param disputeBlocked     contestação aberta que suspende a cobrança do título
     * @param suspensionRequestId pedido de origem da suspensão pedida pela pessoa do credor no portal em vigor (Portal
     *                           3); nulo fora dela
     */
    record CreditorTitle(UUID id, String displayReference, boolean masked, String contractReference,
                         Integer installmentNumber, LocalDate dueDate, BigDecimal principal, BigDecimal openBalance,
                         PortfolioOption portfolio, String documentMasked, String status, String cancellationReason,
                         String suspension, boolean disputeBlocked, UUID suspensionRequestId) {
    }

    /** @param name nulo quando {@code anonymized} */
    record DebtorName(boolean anonymized, String name) {
    }
}
