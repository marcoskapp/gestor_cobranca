package br.com.gestorcobranca.shared.domain;

import br.com.gestorcobranca.shared.domain.CreditorSuspension.Reason;
import br.com.gestorcobranca.shared.domain.CreditorSuspension.ReleaseReason;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Vocabulário da suspensão pedida pelo credor (Portal 3; SEG-20261207-66 e -67; decisões 1955 e 1956). */
class CreditorSuspensionTest {

    @Test
    void motivoSensivelFicaNeutroNoStatus() {
        assertThat(Reason.DEBTOR_SITUATION.statusReason()).isEqualTo("Suspenso a pedido do credor (portal)");
        assertThat(Reason.DIRECT_NEGOTIATION.statusReason())
                .isEqualTo("Suspenso a pedido do credor (portal): negociação direta do credor com o devedor");
        for (Reason reason : Reason.values()) {
            assertThat(reason.isSensitive()).as(reason.name()).isEqualTo(reason == Reason.DEBTOR_SITUATION);
        }
    }

    @Test
    void motivoSensivelSaiNuloForaDoPedido() {
        assertThat(CreditorSuspension.reasonOutsideRequest(Reason.DEBTOR_SITUATION)).isNull();
        assertThat(CreditorSuspension.reasonOutsideRequest(Reason.OTHER)).isEqualTo("OTHER");
        assertThat(CreditorSuspension.reasonOutsideRequest(null)).isNull();
    }

    @Test
    void motivoSensivelNaoLevaObservacao() {
        assertThatThrownBy(() -> CreditorSuspension.requireNoteAllowed(Reason.DEBTOR_SITUATION, true))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_request.sensitive_note");
        assertThatCode(() -> CreditorSuspension.requireNoteAllowed(Reason.DEBTOR_SITUATION, false))
                .doesNotThrowAnyException();
        assertThatCode(() -> CreditorSuspension.requireNoteAllowed(Reason.OTHER, true)).doesNotThrowAnyException();
    }

    @Test
    void assessoriaNuncaRetomaComOMotivoDaIntegracao() {
        assertThat(CreditorSuspension.agencyReleaseReason("CREDITOR_ASKED")).isEqualTo(ReleaseReason.CREDITOR_ASKED);
        for (String code : new String[] {"CREDITOR_SYSTEM", "QUALQUER", " ", null}) {
            assertThatThrownBy(() -> CreditorSuspension.agencyReleaseReason(code))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasFieldOrPropertyWithValue("code", "creditor_suspension.release_reason_invalid");
        }
        // a lista completa (integração) continua aceitando
        assertThat(CreditorSuspension.releaseReason("CREDITOR_SYSTEM")).isEqualTo(ReleaseReason.CREDITOR_SYSTEM);
    }
}
