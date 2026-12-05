package br.com.gestorcobranca.portal.domain.model;

import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contestação de produto ou serviço pelo portal do devedor (decisão 1851). */
class ServiceRequestProductClaimTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 5);

    static ServiceRequest dispute(String type) {
        ServiceRequest r = new ServiceRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null,
                UUID.randomUUID(), "P-1", ServiceRequestReason.DISPUTE, PortalChannel.EMAIL, "Veio quebrado");
        r.disputeOf(type);
        return r;
    }

    @Test
    void productDisputeRequiresWhatTheDebtorWants() {
        ServiceRequest r = dispute("PRODUCT_OR_SERVICE");
        assertThatThrownBy(() -> r.productClaim("NF 1", null, null, null, TODAY))
                .isInstanceOf(BusinessRuleException.class);
        r.productClaim(" NF 1 ", TODAY.minusDays(3), "return", new BigDecimal("99.90"), TODAY);
        assertThat(r.getProductInvoice()).isEqualTo("NF 1");
        assertThat(r.getProductRequest()).isEqualTo("RETURN");
        assertThat(r.getProductAmount()).isEqualByComparingTo("99.90");
    }

    @Test
    void limitsAreCheckedInTheDomain() {
        assertThatThrownBy(() -> dispute("PRODUCT_OR_SERVICE").productClaim("NF\u0000", null, "RETURN", null, TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> dispute("PRODUCT_OR_SERVICE").productClaim(null, TODAY.plusDays(1), "RETURN", null,
                TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> dispute("PRODUCT_OR_SERVICE").productClaim(null, null, "RETURN",
                new BigDecimal("1.001"), TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> dispute("PRODUCT_OR_SERVICE").productClaim(null, null, "BURN", null, TODAY))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void productDataOnOtherReasonIsRefusedNotIgnored() {
        assertThatThrownBy(() -> dispute("ALREADY_PAID").productClaim(null, null, "RETURN", null, TODAY))
                .hasMessageContaining("produto ou serviço");
        ServiceRequest other = dispute("ALREADY_PAID");
        other.productClaim(null, null, null, null, TODAY);
        assertThat(other.getProductRequest()).isNull();
    }

    @Test
    void anonymizationErasesTheInvoice() {
        ServiceRequest r = dispute("PRODUCT_OR_SERVICE");
        r.productClaim("NF 9", null, "EXCHANGE", null, TODAY);
        r.anonymize();
        assertThat(r.getProductInvoice()).isNull();
        assertThat(r.getNote()).isNull();
    }
}
