package br.com.gestorcobranca.shared.events.payment;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Pagamento confirmado e alocado (RB06). Somente pagamentos confirmados contam como
 * recuperação financeira efetiva (RB08). Dispara: pausa de réguas, recálculo de elegibilidade,
 * apuração de comissão e atualização de score.
 *
 * @param source       PROVIDER (integrado) ou EXTERNAL (informado e revisado)
 * @param method       PIX, BOLETO, CARD, TRANSFER, CASH, OTHER
 * @param allocations  alocação por título/parcela
 * @param receivedBy   quem recebeu o dinheiro: AGENCY ou CREDITOR (pago diretamente ao credor, H07); nulo = não
 *                     informado (evento no formato anterior ao campo): o consumidor que deduzia o receptor por outra
 *                     fonte mantém essa dedução (ADR-0004, evolução de eventos; decisão 1630)
 */
public record PaymentConfirmed(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        UUID paymentId,
        UUID debtorId,
        UUID creditorId,
        UUID portfolioId,
        UUID agreementId,
        BigDecimal amount,
        Instant paidAt,
        String source,
        String method,
        List<Allocation> allocations,
        String receivedBy) implements IntegrationEvent {

    public static final String RECEIVED_BY_AGENCY = "AGENCY";
    public static final String RECEIVED_BY_CREDITOR = "CREDITOR";

    public PaymentConfirmed {
        allocations = allocations == null ? List.of() : List.copyOf(allocations);
        if (receivedBy != null && !RECEIVED_BY_AGENCY.equals(receivedBy) && !RECEIVED_BY_CREDITOR.equals(receivedBy)) {
            throw new IllegalArgumentException("receivedBy inválido: " + receivedBy);
        }
    }

    /** Assinatura anterior ao H07: quem recebeu não é informado ({@code receivedBy} nulo). */
    public PaymentConfirmed(UUID eventId, UUID tenantId, Instant occurredAt, UUID paymentId, UUID debtorId,
                            UUID creditorId, UUID portfolioId, UUID agreementId, BigDecimal amount, Instant paidAt,
                            String source, String method, List<Allocation> allocations) {
        this(eventId, tenantId, occurredAt, paymentId, debtorId, creditorId, portfolioId, agreementId, amount, paidAt,
                source, method, allocations, null);
    }

    /** Dinheiro recebido diretamente pelo credor (falso quando não informado). */
    public boolean receivedByCreditor() {
        return RECEIVED_BY_CREDITOR.equals(receivedBy);
    }

    /** O evento diz quem recebeu (formato do H07 em diante). */
    public boolean receivedByInformed() {
        return receivedBy != null;
    }

    /**
     * Pagamento de parcela de acordo: o módulo {@code negotiation} é quem distribui o valor entre
     * os títulos e componentes do acordo e o lança no razão do título ({@code DebtLedgerPort});
     * o módulo {@code payment} não lança no razão as alocações com {@code agreementInstallmentId}
     * (ver {@code docs/tecnico/desenho/negociacao-e-alcadas.md} §10).
     *
     * @param titleId                título afetado; obrigatório em pagamento sem acordo. Em alocação a
     *                               parcela de acordo é opcional (informativo — a distribuição por
     *                               título é do negotiation)
     * @param agreementInstallmentId parcela de acordo, quando aplicável
     * @param amount                 valor alocado
     * @param titleReference         identificação do título no credor ({@code externalId}, com
     *                               {@code /parcela} quando houver), para a prestação de contas
     *                               ({@code settlement}); preenchida só em alocação a título avulso
     * @param daysPastDue            dias de atraso do título na data do pagamento (título avulso)
     * @param honorariumAmount       parte do valor distribuída ao componente de honorários do razão do
     *                               título (título avulso); nulo quando não se aplica
     * @param components             decomposição do valor pelos componentes do razão do título (título avulso), a
     *                               mesma lançada no razão; nulo = não informada (alocação a acordo, ou evento no
     *                               formato anterior ao campo: o consumidor trata como "componentes não disponíveis")
     * @param titleStatusAfter       situação do título depois do lançamento (OPEN, SETTLED...; título avulso); nulo =
     *                               não informada
     */
    public record Allocation(UUID titleId, UUID agreementInstallmentId, BigDecimal amount, String titleReference,
                             Integer daysPastDue, BigDecimal honorariumAmount, Components components,
                             String titleStatusAfter) {

        /** Assinatura original (alocação sem o detalhe do título). */
        public Allocation(UUID titleId, UUID agreementInstallmentId, BigDecimal amount) {
            this(titleId, agreementInstallmentId, amount, null, null, null, null, null);
        }

        /** Assinatura anterior à decomposição por componente (transparência da prestação de contas, 02/12/2026). */
        public Allocation(UUID titleId, UUID agreementInstallmentId, BigDecimal amount, String titleReference,
                          Integer daysPastDue, BigDecimal honorariumAmount) {
            this(titleId, agreementInstallmentId, amount, titleReference, daysPastDue, honorariumAmount, null, null);
        }
    }

    /**
     * Valor da alocação por componente do razão do título (nulos valem zero). A soma é o valor da alocação.
     */
    public record Components(BigDecimal principal, BigDecimal interest, BigDecimal fine, BigDecimal fees,
                             BigDecimal honorarium) {

        public BigDecimal total() {
            return zero(principal).add(zero(interest)).add(zero(fine)).add(zero(fees)).add(zero(honorarium));
        }

        private static BigDecimal zero(BigDecimal value) {
            return value == null ? BigDecimal.ZERO : value;
        }
    }
}
