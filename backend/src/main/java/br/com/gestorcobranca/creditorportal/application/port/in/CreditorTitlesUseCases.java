package br.com.gestorcobranca.creditorportal.application.port.in;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Consulta de títulos no portal do credor (Portal 2, corte mínimo; ADR 0017): busca exata pelo número do título ou do
 * contrato, ficha do título e "Mostrar nome" com cota diária. Compõe as portas {@code :: creditor} dos donos (debt,
 * collection, negotiation, payment, settlement), cada uma na própria transação: a fonte fora do ar deixa só a sua parte
 * indisponível ({@code unavailable}). Records próprios, em lista branca; o credor vem sempre do ator.
 */
public interface CreditorTitlesUseCases {

    /**
     * Busca exata ({@code CREDITOR_PORTAL_OVERVIEW}); não encontrado, de outro credor ou de titular com dados eliminados
     * → lista vazia. O filtro de situação vale só sobre a página (a página pode vir menor, com {@code nextCursor}).
     */
    TitleList search(TitleSearchQuery query);

    List<Portfolio> portfolios();

    /** Ficha do título do credor do ator; de outro credor ou inexistente → 404. */
    TitleDetail title(UUID titleId);

    /**
     * Nome do titular ({@code CREDITOR_DEBTOR_NAME_VIEW}), contado na cota diária da pessoa (429
     * {@code creditor_portal.debtor_name_quota} até a meia-noite). Titular com dados eliminados → nome nulo, sem gastar
     * a cota.
     */
    DebtorName debtorName(UUID titleId);

    /**
     * @param situation código de {@code TitleSituationRule.Code} (menos UNAVAILABLE); nulo = todas
     */
    record TitleSearchQuery(String term, UUID portfolioId, String situation, String cursor) {
    }

    /** @param unavailable fontes fora do ar nesta resposta (CASES, AGREEMENTS) */
    record TitleList(List<TitleListItem> items, String nextCursor, List<String> unavailable) {
    }

    record Portfolio(UUID id, String name) {
    }

    /**
     * @param code             SETTLED, CANCELLED, RETURNED, REPORTED_BY_YOU, LEGAL, CONFORMITY, SUSPENDED_BY_YOU,
     *                         DISPUTED, SUSPENDED_BY_AGENCY, IN_AGREEMENT, NOT_IN_COLLECTION, IN_COLLECTION ou
     *                         UNAVAILABLE
     * @param reportedKind     PAID ou CANCELLED (só REPORTED_BY_YOU)
     * @param paidInstallments parcelas pagas do acordo (só IN_AGREEMENT)
     */
    record Situation(String code, String cancellationReason, String reportedKind, Integer paidInstallments,
                     Integer installmentCount) {
    }

    record TitleListItem(UUID titleId, String reference, boolean masked, String contractReference,
                         Integer installmentNumber, String documentMasked, Situation situation, BigDecimal openBalance,
                         LocalDate dueDate, Portfolio portfolio, boolean underAgreement) {
    }

    /**
     * @param lastContactOn     dia do último contato efetivo (só a data)
     * @param paymentInReview   há pagamento informado pelo credor em análise (ao lado da situação)
     * @param paymentReport     título aceitando o "Informar pagamento" (com {@code CREDITOR_PAYMENT_REPORT}); senão nulo
     * @param canShowDebtorName a pessoa tem {@code CREDITOR_DEBTOR_NAME_VIEW} e o titular não foi anonimizado
     * @param unavailable       fontes fora do ar (CASES, AGREEMENTS, PAYMENTS, MOVEMENTS, DISPUTES)
     * @param titleSuspended    o título está suspenso (qualquer origem): a suspensão na hora só vale para o devedor
     *                          na carteira (Portal 3)
     * @param suspensionRequestId pedido de origem da suspensão pedida no portal em vigor (do título ou da marca do
     *                          caso), só em {@code SUSPENDED_BY_YOU}; nulo nas demais
     */
    record TitleDetail(UUID titleId, String reference, boolean masked, String contractReference,
                       Integer installmentNumber, String documentMasked, LocalDate dueDate, BigDecimal principal,
                       BigDecimal openBalance, Portfolio portfolio, Situation situation, LocalDate lastContactOn,
                       boolean paymentInReview, List<Agreement> agreements, List<Movement> movements,
                       List<ReportedPayment> reportedPayments, List<Dispute> disputes, PaymentReport paymentReport,
                       boolean canShowDebtorName, List<String> unavailable, boolean titleSuspended,
                       UUID suspensionRequestId) {
    }

    record Agreement(String status, BigDecimal total, BigDecimal discountAmount, int installmentCount, int paidCount,
                     int overdueCount, NextInstallment next, LocalDate createdOn) {
    }

    record NextInstallment(int number, LocalDate dueDate, BigDecimal amount) {
    }

    /** @param movementId e {@code statementId} só com o demonstrativo enviado ao credor */
    record Movement(UUID movementId, String kind, LocalDate occurredOn, LocalDate paidOn, BigDecimal amount,
                    String receivedBy, UUID statementId, Integer statementSequence) {
    }

    /** @param status IN_REVIEW ou REJECTED */
    record ReportedPayment(UUID id, String status, BigDecimal amount, LocalDate paidOn, Instant informedAt,
                           Instant decidedAt, String rejectionReason) {
    }

    /** @param situation IN_PROGRESS ou CLOSED; @param disputeId só quando a assessoria pediu a posição do credor */
    record Dispute(LocalDate openedOn, String situation, UUID disputeId) {
    }

    record PaymentReport(String number, Integer installmentNumber, LocalDate dueDate, BigDecimal openBalance,
                         boolean underAgreement) {
    }

    /** @param name nulo quando o titular teve os dados eliminados */
    record DebtorName(String name) {
    }
}
