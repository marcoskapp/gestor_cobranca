package br.com.gestorcobranca.negotiation.application.port.in;

import br.com.gestorcobranca.shared.paging.ChangePage;
import br.com.gestorcobranca.shared.paging.ChangeQuery;

import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.AcceptanceView;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.TermContent;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Acordos (RB05): consulta ({@code AGREEMENT_VIEW}, escopo por credor), cancelamento
 * ({@code AGREEMENT_CANCEL}) e termo. A baixa de parcelas acontece pelo consumo de
 * {@code PaymentConfirmed}/{@code PaymentReversed}; a quebra, pelo job diário conforme a regra da
 * política fixada na formalização; a renegociação, por uma proposta com {@code replacedAgreementId}.
 */
public interface AgreementUseCases {

    AgreementView get(UUID agreementId);

    /** @param status FORMALIZED, IN_PAYMENT, SETTLED, BROKEN, CANCELLED, RENEGOTIATED */
    PageResponse<AgreementView> search(AgreementFilter filter, PageQuery page);

    /**
     * Acordos em vigor ({@code FORMALIZED}, {@code IN_PAYMENT}) do devedor no credor, na visão mínima — para o portal
     * decidir quem entra e quais títulos valem no desafio do contrato. Sem permissão própria (credor no escopo, senão
     * 403); ator devedor só vê os próprios.
     */
    List<ActiveAgreementRef> activeFor(UUID creditorId, UUID debtorId);

    record ActiveAgreementRef(UUID id, UUID portfolioId, List<UUID> titleIds) {
    }

    /**
     * Sincronização incremental (API pública): acordos do credor alterados na janela, em ordem de atualização e id,
     * paginados por cursor. {@code AGREEMENT_VIEW} e credor no escopo (404 fora dele).
     */
    ChangePage<AgreementView> changes(UUID creditorId, ChangeQuery query);

    /**
     * Resumo dos acordos com os filtros da busca (sem a situação): quantidade por situação, total negociado, total pago
     * e cumprimento (quitados ÷ quitados + quebrados). {@code AGREEMENT_VIEW} e escopo por credor, como na busca.
     */
    AgreementSummaryView summary(AgreementFilter filter);

    List<PaymentView> payments(UUID agreementId);

    AgreementView cancel(UUID agreementId, String reason);

    /**
     * Distribuição de um pagamento aplicado ao acordo entre parcelas, títulos e componentes do razão
     * (insumo da prestação de contas ao credor — módulo {@code settlement}). Vazio se o pagamento não
     * foi registrado no acordo. {@code AGREEMENT_VIEW} e escopo por credor.
     *
     * @param paymentId o {@code paymentId} de {@code PaymentConfirmed} (id da alocação no payment)
     */
    Optional<PaymentDistributionView> paymentDistribution(UUID agreementId, UUID paymentId);

    /** Termo do acordo (PDF aceito pelo devedor). Registra {@code FILE_DOWNLOADED}. */
    TermContent openTerm(UUID agreementId);

    record AgreementFilter(UUID creditorId, UUID debtorId, UUID caseId, String status) {
    }

    /**
     * @param active          formalizados ou em pagamento
     * @param fulfillmentRate quitados ÷ (quitados + quebrados), de 0 a 1; nulo sem acordo quitado nem quebrado
     */
    record AgreementSummaryView(long total, long active, long settled, long broken, long cancelled, long renegotiated,
                                BigDecimal totalAmount, BigDecimal paidAmount, BigDecimal fulfillmentRate) {
    }

    record ParticipantView(String actorType, UUID actorId, String role) {
    }

    record InstallmentView(UUID id, int number, LocalDate dueDate, BigDecimal amount, BigDecimal paidAmount,
                           String status, Instant paidAt) {
    }

    /**
     * @param breakRule "N parcelas em atraso há mais de D dias" fixada na formalização
     * @param origin    HUMAN, HUMAN_COPILOT, ASSISTANT_HANDOFF_NEGOTIATED, ASSISTANT_HANDOFF_CONFIRMED,
     *                  ASSISTANT_AUTONOMOUS, PORTAL_SELF_SERVICE ou CAMPAIGN
     */
    record AgreementView(UUID id, String status, String statusReason, UUID proposalId, UUID creditorId, UUID debtorId,
                         UUID portfolioId, UUID caseId, UUID policyId, int policyVersion, int concessionLevel,
                         BigDecimal envelopeUsage, String channel, String origin, List<ParticipantView> participants,
                         BigDecimal updatedAmount, BigDecimal discountAmount, BigDecimal negotiatedAmount,
                         BigDecimal financingInterest, BigDecimal totalAmount, BigDecimal downPayment,
                         BigDecimal paidAmount, BigDecimal remainingAmount, List<UUID> titleIds,
                         List<InstallmentView> installments, BreakRuleView breakRule, Instant formalizedAt,
                         Instant inPaymentAt, Instant settledAt, Instant endedAt, UUID replacedAgreementId,
                         UUID replacedByAgreementId, int renegotiationNumber, BigDecimal incrementalAmount,
                         AcceptanceView acceptance, boolean termAvailable, long version) {
    }

    record BreakRuleView(int overdueInstallments, int toleranceDays) {
    }

    record InstallmentShareView(UUID installmentId, int number, BigDecimal amount) {
    }

    /**
     * @param titleReference identificação do título no credor ({@code externalId} ou {@code externalId/parcela})
     * @param component      PRINCIPAL, INTEREST, FINE, FEES ou HONORARIUM
     */
    record ComponentShareView(UUID titleId, String titleReference, String component, BigDecimal amount) {
    }

    /**
     * Concessão dada a um título pelo pagamento (desconto que quitou o título junto com o pagamento), por componente.
     * Só o valor: sem percentual de política, alçada ou quem negociou.
     *
     * @param component PRINCIPAL, INTEREST, FINE, FEES ou HONORARIUM
     * @param type      DISCOUNT (desconto negociado) ou WRITE_OFF (perdão do saldo; não ocorre hoje)
     */
    record ConcessionShareView(UUID titleId, String component, String type, BigDecimal amount) {
    }

    /**
     * @param status           APPLIED, UNAPPLIED ou REVERSED (situação do pagamento no acordo)
     * @param installmentCount número de parcelas do acordo (1 = à vista)
     * @param maxDaysOverdue   maior atraso dos títulos do acordo na formalização
     * @param concessions      descontos concedidos por este pagamento, por título e componente (vazio sem desconto)
     */
    record PaymentDistributionView(UUID agreementId, UUID paymentId, UUID creditorId, UUID debtorId, UUID portfolioId,
                                   String status, BigDecimal amount, BigDecimal appliedAmount, Instant paidAt,
                                   String source, String method, int installmentCount, long maxDaysOverdue,
                                   int renegotiationNumber, UUID replacedAgreementId,
                                   List<InstallmentShareView> installments, List<ComponentShareView> components,
                                   List<ConcessionShareView> concessions) {

        public PaymentDistributionView {
            concessions = concessions == null ? List.of() : List.copyOf(concessions);
        }
    }

    /**
     * @param status       APPLIED, UNAPPLIED (excedente/acordo encerrado) ou REVERSED
     * @param ledgerStatus PENDING, POSTED, REVERSED ou SKIPPED (lançamento no razão do título)
     * @param receivedBy   AGENCY ou CREDITOR (pago diretamente ao credor, H07: "Pago ao credor")
     */
    record PaymentView(UUID paymentId, BigDecimal amount, BigDecimal appliedAmount, BigDecimal unappliedAmount,
                       Instant paidAt, String status, String ledgerStatus, Instant reversedAt, String receivedBy) {
    }
}
