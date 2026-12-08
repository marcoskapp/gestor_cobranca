package br.com.gestorcobranca.creditorportal.domain.service;

/**
 * Situação do título como o credor a vê no portal (Portal 2, ADR 0017; docs/tecnico/desenho/portal-credor.md): uma
 * lista fechada, calculada aqui a partir dos fatos já reduzidos pelos donos (debt, collection, negotiation). Função
 * pura, sem acesso a banco. Precedência (a primeira que vale):
 * <ol>
 *   <li>título encerrado: quitado, cancelado (com o motivo codificado) ou devolvido ao credor;</li>
 *   <li>suspenso porque o credor informou pagamento ou cancelamento na carga;</li>
 *   <li>caso no jurídico;</li>
 *   <li>cobrança suspensa por conformidade (restrição de contato, insolvência, retenção por estorno, titular
 *       anonimizado) — nunca o motivo;</li>
 *   <li>suspenso a pedido do credor (API, portal ou pedido do credor no caso);</li>
 *   <li>contestação do devedor (bloqueio do título ou caso contestado);</li>
 *   <li>suspenso pela assessoria (título ou caso; decisão 1907);</li>
 *   <li>em acordo ativo, com quantas parcelas pagas de quantas;</li>
 *   <li>sem cobrança em andamento: sem caso ativo, carteira inativa ou fora da vigência (decisão 1922);</li>
 *   <li>em cobrança.</li>
 * </ol>
 * A partir do passo 3 a situação depende do caso; do passo 8, do acordo: com a fonte fora do ar a situação é
 * {@link Code#UNAVAILABLE} (nunca um palpite). Vulnerabilidade do devedor não muda a situação (é "Em cobrança"). O
 * pagamento informado em análise não é situação: aparece ao lado (decisão 1908).
 */
public final class TitleSituationRule {

    private TitleSituationRule() {
    }

    public enum Code {
        SETTLED, CANCELLED, RETURNED, REPORTED_BY_YOU, LEGAL, CONFORMITY, SUSPENDED_BY_YOU, DISPUTED,
        SUSPENDED_BY_AGENCY, IN_AGREEMENT, NOT_IN_COLLECTION, IN_COLLECTION, UNAVAILABLE
    }

    /**
     * Fatos do título, já em lista branca.
     *
     * @param status             OPEN, SETTLED, CANCELLED, SUSPENDED ou RETURNED
     * @param cancellationReason motivo codificado do cancelamento (só em CANCELLED)
     * @param suspension         só em SUSPENDED: CREDITOR_IMPORT_PAID, CREDITOR_IMPORT_CANCELLED, CREDITOR ou AGENCY
     * @param disputeBlocked     contestação aberta bloqueando o título
     * @param hold               retenção do caso (NONE, DISPUTED, LEGAL, CONFORMITY, CREDITOR_REQUEST, AGENCY,
     *                           NO_ACTIVE_COLLECTION); nulo com a fonte dos casos fora do ar
     * @param agreement          acordo ativo do título; nulo sem acordo ativo
     * @param agreementsKnown    falso com a fonte dos acordos fora do ar
     */
    public record Facts(String status, String cancellationReason, String suspension, boolean disputeBlocked,
                        String hold, Agreement agreement, boolean agreementsKnown) {
    }

    public record Agreement(int paidInstallments, int installmentCount) {
    }

    /**
     * @param reportedKind     PAID ou CANCELLED, só em {@link Code#REPORTED_BY_YOU}
     * @param paidInstallments só em {@link Code#IN_AGREEMENT}
     */
    public record Situation(Code code, String cancellationReason, String reportedKind, Integer paidInstallments,
                            Integer installmentCount) {

        static Situation of(Code code) {
            return new Situation(code, null, null, null, null);
        }
    }

    public static Situation of(Facts f) {
        String status = f.status();
        if ("SETTLED".equals(status)) {
            return Situation.of(Code.SETTLED);
        }
        if ("CANCELLED".equals(status)) {
            return new Situation(Code.CANCELLED, f.cancellationReason(), null, null, null);
        }
        if ("RETURNED".equals(status)) {
            return Situation.of(Code.RETURNED);
        }
        boolean suspended = "SUSPENDED".equals(status);
        String suspension = suspended ? (f.suspension() == null ? "AGENCY" : f.suspension()) : null;
        if ("CREDITOR_IMPORT_PAID".equals(suspension)) {
            return new Situation(Code.REPORTED_BY_YOU, null, "PAID", null, null);
        }
        if ("CREDITOR_IMPORT_CANCELLED".equals(suspension)) {
            return new Situation(Code.REPORTED_BY_YOU, null, "CANCELLED", null, null);
        }
        String hold = f.hold();
        if (hold == null) {
            return Situation.of(Code.UNAVAILABLE);
        }
        if ("LEGAL".equals(hold)) {
            return Situation.of(Code.LEGAL);
        }
        if ("CONFORMITY".equals(hold)) {
            return Situation.of(Code.CONFORMITY);
        }
        if ("CREDITOR".equals(suspension) || "CREDITOR_REQUEST".equals(hold)) {
            return Situation.of(Code.SUSPENDED_BY_YOU);
        }
        if (f.disputeBlocked() || "DISPUTED".equals(hold)) {
            return Situation.of(Code.DISPUTED);
        }
        if ("AGENCY".equals(suspension) || "AGENCY".equals(hold)) {
            return Situation.of(Code.SUSPENDED_BY_AGENCY);
        }
        if (!f.agreementsKnown()) {
            return Situation.of(Code.UNAVAILABLE);
        }
        if (f.agreement() != null) {
            return new Situation(Code.IN_AGREEMENT, null, null, f.agreement().paidInstallments(),
                    f.agreement().installmentCount());
        }
        if ("NO_ACTIVE_COLLECTION".equals(hold)) {
            return Situation.of(Code.NOT_IN_COLLECTION);
        }
        return Situation.of(Code.IN_COLLECTION);
    }
}
