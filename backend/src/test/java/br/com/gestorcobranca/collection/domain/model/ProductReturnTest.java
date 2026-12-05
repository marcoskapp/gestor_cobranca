package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static br.com.gestorcobranca.collection.domain.model.ProductClaimTest.T0;
import static br.com.gestorcobranca.collection.domain.model.ProductClaimTest.TODAY;
import static br.com.gestorcobranca.collection.domain.model.ProductClaimTest.dispute;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Devolução de produto, fase B: etapa "aguardando devolução" (decisões 1860–1862). */
class ProductReturnTest {

    static final UUID ANALYST = UUID.randomUUID();

    @Test
    void awaitsOnlyOnOpenProductDisputeWithinNinetyDays() {
        assertThatThrownBy(() -> dispute(DisputeType.ALREADY_PAID).awaitReturn(TODAY.plusDays(10), TODAY))
                .isInstanceOf(BusinessRuleException.class);
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        assertThatThrownBy(() -> d.awaitReturn(TODAY, TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> d.awaitReturn(TODAY.plusDays(ProductReturn.MAX_DAYS + 1), TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> d.awaitReturn(null, TODAY)).isInstanceOf(BusinessRuleException.class);

        assertThat(d.awaitReturn(TODAY.plusDays(ProductReturn.MAX_DAYS), TODAY)).isTrue();
        assertThat(d.isAwaitingReturn()).isTrue();
        assertThat(d.isBlocking()).isTrue();
    }

    @Test
    void extendsAndIgnoresTheSameDate() {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        d.awaitReturn(TODAY.plusDays(10), TODAY);
        assertThat(d.awaitReturn(TODAY.plusDays(10), TODAY)).isFalse();
        assertThat(d.awaitReturn(TODAY.plusDays(20), TODAY)).isTrue();
        assertThat(d.getProductReturn().getDueDate()).isEqualTo(TODAY.plusDays(20));
    }

    @Test
    void overdueIsFlaggedOnceAndExtensionClearsIt() {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        d.awaitReturn(TODAY.plusDays(5), TODAY);
        assertThat(d.flagReturnOverdue(TODAY.plusDays(5))).isFalse();
        assertThat(d.flagReturnOverdue(TODAY.plusDays(6))).isTrue();
        assertThat(d.flagReturnOverdue(TODAY.plusDays(7))).isFalse();
        assertThat(d.getProductReturn().isOverdue()).isTrue();

        d.awaitReturn(TODAY.plusDays(30), TODAY.plusDays(7));
        assertThat(d.getProductReturn().isOverdue()).isFalse();
    }

    @Test
    void resolutionWaitsForTheHumanConfirmation() {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        d.awaitReturn(TODAY.plusDays(5), TODAY);
        d.flagReturnOverdue(TODAY.plusDays(6));
        assertThatThrownBy(() -> d.resolve(DisputeOutcome.REJECTED, "Não devolveu", ANALYST, T0))
                .isInstanceOf(ConflictException.class);

        d.closeReturn(false, null, ANALYST, T0, TODAY.plusDays(6));
        assertThat(d.getProductReturn().getStatus()).isEqualTo(ProductReturnStatus.NOT_RETURNED);
        assertThat(d.getProductReturn().isOverdue()).isTrue();
        assertThat(d.isBlocking()).isTrue();
        assertThatThrownBy(() -> d.awaitReturn(TODAY.plusDays(20), TODAY.plusDays(6)))
                .isInstanceOf(ConflictException.class);

        d.resolve(DisputeOutcome.REJECTED, "Produto não devolvido no prazo", ANALYST, T0);
        assertThat(d.isBlocking()).isFalse();
    }

    @Test
    void receivedNeedsThePastDate() {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        assertThatThrownBy(() -> d.closeReturn(true, TODAY, ANALYST, T0, TODAY)).isInstanceOf(ConflictException.class);
        d.awaitReturn(TODAY.plusDays(5), TODAY);
        assertThatThrownBy(() -> d.closeReturn(true, null, ANALYST, T0, TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> d.closeReturn(true, TODAY.plusDays(1), ANALYST, T0, TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> d.closeReturn(false, TODAY, ANALYST, T0, TODAY)).isInstanceOf(BusinessRuleException.class);

        d.closeReturn(true, TODAY.minusDays(1), ANALYST, T0, TODAY);
        assertThat(d.getProductReturn().getStatus()).isEqualTo(ProductReturnStatus.RECEIVED);
        assertThat(d.getProductReturn().getReceivedOn()).isEqualTo(TODAY.minusDays(1));
        assertThat(d.getProductReturn().getClosedBy()).isEqualTo(ANALYST);
    }

    @Test
    void withdrawalCancelsTheWaitAndTheSameOverdueDateIsRejected() {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        d.awaitReturn(TODAY.plusDays(5), TODAY);
        assertThatThrownBy(() -> d.awaitReturn(TODAY.plusDays(5), TODAY.plusDays(6)))
                .isInstanceOf(BusinessRuleException.class);

        d.withdraw("Devedor desistiu", ANALYST, T0);
        assertThat(d.getProductReturn().getStatus()).isEqualTo(ProductReturnStatus.CANCELLED);
        assertThat(d.getProductReturn().getClosedBy()).isEqualTo(ANALYST);
        assertThat(d.isAwaitingReturn()).isFalse();
        assertThat(d.flagReturnOverdue(TODAY.plusDays(10))).isFalse();
    }
}
