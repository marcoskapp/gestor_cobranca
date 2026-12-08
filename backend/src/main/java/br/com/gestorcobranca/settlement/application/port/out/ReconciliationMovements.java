package br.com.gestorcobranca.settlement.application.port.out;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Leitura dos movimentos × título ({@code settlement.receipt_line}) para o portal do credor: a ficha do demonstrativo
 * e o arquivo de baixas (ADR 0013). Nunca lê a referência do título gravada no recebimento ({@code title_reference}):
 * a referência vem do debt ({@code debt :: references}). O credor é sempre o do ator (o chamador já conferiu).
 */
public interface ReconciliationMovements {

    /** Quantas linhas ficaram disponíveis no período, contando até {@code limit} (devolve no máximo {@code limit}). */
    long countAvailable(UUID creditorId, LocalDate from, LocalDate to, long limit);

    /**
     * Próximo lote das linhas disponíveis no período, pela chave (data de disponibilidade, recebimento, linha).
     *
     * @param after última linha do lote anterior (nulo no primeiro)
     */
    List<MovementRow> availableBatch(UUID creditorId, LocalDate from, LocalDate to, Cursor after, int size);

    /** @param kind PAYMENT, REVERSAL, DISCOUNT ou DISCOUNT_REVERSAL; nulo = todos */
    long countInStatement(UUID statementId, String kind);

    List<MovementRow> inStatement(UUID statementId, String kind, long offset, int limit);

    /**
     * Posição (0 = primeira) da linha {@code lineId} na lista do demonstrativo, na mesma ordem e filtro de
     * {@link #inStatement}; vazio se a linha não é deste demonstrativo (ou não passa no filtro).
     */
    java.util.Optional<Long> positionInStatement(UUID statementId, String kind, UUID lineId);

    /** Soma das linhas do demonstrativo por tipo (PAYMENT, REVERSAL, DISCOUNT, DISCOUNT_REVERSAL), sem filtro. */
    java.util.Map<String, BigDecimal> totalsInStatement(UUID statementId);

    /**
     * Movimentos do título no credor (Portal 2, ficha do título; índice {@code ix_receipt_line_title}): pagamentos,
     * estornos, descontos e estornos de desconto, do mais recente ao mais antigo, no máximo {@code limit}. O
     * demonstrativo só vem quando já enviado ao credor (como em {@link MovementRow#statementId()}).
     */
    List<MovementRow> ofTitle(UUID creditorId, UUID titleId, int limit);

    /** Linhas de pagamento e estorno dos recebimentos (para ratear honorários, comissão e efeito no repasse). */
    List<LineWeight> weights(Collection<UUID> receiptIds);

    record Cursor(LocalDate availableOn, UUID receiptId, UUID lineId) {
    }

    /** @param honorarium componente de honorários da linha (nulo sem componentes) */
    record LineWeight(UUID receiptId, UUID lineId, String kind, BigDecimal total, BigDecimal honorarium,
                      boolean componentsKnown) {
    }

    /**
     * Uma linha movimento × título, com os dados do recebimento, do acordo e da apuração. Valores do recebimento
     * (honorários, comissão, efeito no repasse) são do recebimento inteiro: o chamador rateia entre as linhas.
     *
     * @param statementSequence  número do demonstrativo, só quando já enviado ao credor (SENT, ACKNOWLEDGED, CONTESTED)
     * @param reversedStatementId demonstrativo (enviado) da linha estornada, para o link na ficha
     * @param ruleCode            regra de comissão aplicada; nulo enquanto não apurado
     */
    record MovementRow(UUID lineId, UUID receiptId, String kind, UUID reversesLineId, LocalDate availableOn,
                       LocalDate paidOn, LocalDate occurredOn, UUID titleId, List<Integer> installmentNumbers,
                       BigDecimal principal, BigDecimal interest, BigDecimal fine, BigDecimal fees,
                       BigDecimal honorarium, BigDecimal total, boolean componentsKnown, String method,
                       String receivedBy, UUID agreementId, BigDecimal agreementAmount,
                       Integer agreementInstallmentCount, String titleStatusAfter, String agreementStatusAfter,
                       UUID statementId, Integer statementSequence, UUID reversedStatementId,
                       Integer reversedStatementSequence, BigDecimal agencyHonorarium, BigDecimal creditorHonorarium,
                       BigDecimal commission, BigDecimal fixedFee, BigDecimal transferEffect, BigDecimal rate,
                       String ruleCode) {
    }
}
