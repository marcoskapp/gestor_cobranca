package br.com.gestorcobranca.negotiation.application.port.in.creditor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Acordos dos títulos do credor no portal do credor (Portal 2, ADR 0017). Só o ator {@code CREDITOR} com
 * {@code CREDITOR_PORTAL_OVERVIEW}; cada método na própria transação somente leitura, com o tempo limite das fontes do
 * portal. Acordo de outro credor nunca aparece (filtrado pelo credor do ator).
 */
public interface CreditorAgreementQueries {

    /** Títulos por chamada (uma página da busca). */
    int MAX_TITLES = 50;

    /** Andamento do acordo ativo (FORMALIZED ou IN_PAYMENT) de cada título; título sem acordo ativo fica de fora. */
    Map<UUID, AgreementProgress> progressOf(Set<UUID> titleIds);

    /** Acordos que cobrem ou cobriram o título, do mais recente ao mais antigo (inclusive encerrados). */
    List<CreditorAgreement> agreementsOf(UUID titleId);

    /**
     * @param status       FORMALIZED, IN_PAYMENT, SETTLED, BROKEN, CANCELLED ou RENEGOTIATED
     * @param paidCount    parcelas pagas
     * @param overdueCount parcelas vencidas sem pagamento integral
     */
    record AgreementProgress(String status, int installmentCount, int paidCount, int overdueCount) {
    }

    /**
     * @param total          valor total do acordo
     * @param discountAmount desconto concedido, só pelo valor (sem política nem alçada)
     * @param next           próxima parcela em aberto (só no acordo em vigor)
     * @param createdOn      dia da formalização
     */
    record CreditorAgreement(String status, BigDecimal total, BigDecimal discountAmount, int installmentCount,
                             int paidCount, int overdueCount, NextInstallment next, LocalDate createdOn) {
    }

    record NextInstallment(int number, LocalDate dueDate, BigDecimal amount) {
    }
}
