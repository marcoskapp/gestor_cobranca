package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Devolução de produto alegada pelo devedor, fase A: dados da alegação, reincidência e desfecho comercial do credor. */
class ProductClaimTest {

    static final Instant T0 = Instant.parse("2026-12-05T12:00:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 12, 5);

    static Dispute dispute(DisputeType type) {
        CollectionCase c = new CollectionCase(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new CaseBalance(Money.of("500.00"), Money.of("500.00"), 1, 0, 0, LocalDate.of(2026, 6, 1)), T0);
        return new Dispute(c, Set.of(UUID.randomUUID()), type, DisputeOrigin.DEBTOR, "Produto chegou quebrado", true,
                Money.of("500.00"), TODAY.plusDays(10), TODAY.plusDays(8), DeadlineSource.TYPE, null, T0);
    }

    static ProductClaim claim(ProductRequest request) {
        return ProductClaim.of("NF 123.456/1-A", TODAY.minusDays(20), request, new BigDecimal("320.50"), TODAY);
    }

    @Test
    void claimValidatesEachField() {
        ProductClaim ok = claim(ProductRequest.RETURN);
        assertThat(ok.getInvoiceNumber()).isEqualTo("NF 123.456/1-A");
        assertThat(ok.getAffectedAmount()).isEqualTo(Money.of("320.50"));
        assertThat(ProductClaim.of("  ", null, ProductRequest.REPAIR, null, TODAY).getInvoiceNumber()).isNull();

        assertThatThrownBy(() -> ProductClaim.of("NF<script>", null, ProductRequest.RETURN, null, TODAY))
                .hasMessageContaining("Nota fiscal");
        assertThatThrownBy(() -> ProductClaim.of("1".repeat(61), null, ProductRequest.RETURN, null, TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductClaim.of(null, null, null, null, TODAY))
                .hasMessageContaining("o que o devedor pede");
        assertThatThrownBy(() -> ProductClaim.of(null, TODAY.plusDays(1), ProductRequest.RETURN, null, TODAY))
                .hasMessageContaining("futura");
        assertThatThrownBy(() -> ProductClaim.of(null, TODAY.minusYears(5).minusDays(1), ProductRequest.RETURN, null,
                TODAY)).hasMessageContaining("5 anos");
        assertThatThrownBy(() -> ProductClaim.of(null, null, ProductRequest.RETURN, BigDecimal.ZERO, TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductClaim.of(null, null, ProductRequest.RETURN, new BigDecimal("-1"), TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductClaim.of(null, null, ProductRequest.RETURN, new BigDecimal("10.005"), TODAY))
                .hasMessageContaining("2 casas");
    }

    @Test
    void claimOnlyOnProductDisputeWhileOpen() {
        Dispute product = dispute(DisputeType.PRODUCT_OR_SERVICE);
        assertThat(product.getProductClaim()).isNull();
        assertThat(product.recordProductClaim(claim(ProductRequest.RETURN))).isTrue();
        assertThat(product.recordProductClaim(claim(ProductRequest.RETURN))).isFalse();
        assertThat(product.recordProductClaim(claim(ProductRequest.DISCOUNT))).isTrue();
        assertThat(product.getProductClaim().getRequest()).isEqualTo(ProductRequest.DISCOUNT);

        Dispute other = dispute(DisputeType.ALREADY_PAID);
        assertThatThrownBy(() -> other.recordProductClaim(claim(ProductRequest.RETURN)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("produto ou serviço");

        product.resolve(DisputeOutcome.REJECTED, "Sem defeito", UUID.randomUUID(), T0);
        assertThatThrownBy(() -> product.recordProductClaim(claim(ProductRequest.REPAIR)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void repeatOnlyOnProductDisputeAndOnce() {
        Dispute product = dispute(DisputeType.PRODUCT_OR_SERVICE);
        UUID previous = UUID.randomUUID();
        product.markRepeatOf(previous);
        assertThat(product.getRepeatOfDisputeId()).isEqualTo(previous);
        assertThatThrownBy(() -> product.markRepeatOf(UUID.randomUUID())).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> dispute(DisputeType.WRONG_AMOUNT).markRepeatOf(previous))
                .isInstanceOf(ConflictException.class);
    }

    static DisputeCreditorResponse response(Dispute d, CreditorPosition position) {
        return new DisputeCreditorResponse(d, null, CreditorResponseSource.CREDITOR_PORTAL, position, "Posição do credor",
                T0, UUID.randomUUID());
    }

    @Test
    void commercialOutcomeFitsThePositionAndTheType() {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);

        DisputeCreditorResponse refused = response(d, CreditorPosition.CONFIRMS_DEBT);
        refused.withCommercialOutcome(d, CommercialOutcome.REFUSED, null, null, TODAY);
        assertThat(refused.getCommercialOutcome()).isEqualTo(CommercialOutcome.REFUSED);

        assertThatThrownBy(() -> response(d, CreditorPosition.CONFIRMS_DEBT)
                .withCommercialOutcome(d, CommercialOutcome.CANCELLATION, null, null, TODAY))
                .hasMessageContaining("não combina");

        DisputeCreditorResponse ret = response(d, CreditorPosition.ACCEPTS_CLAIM);
        ret.withCommercialOutcome(d, CommercialOutcome.RETURN_ACCEPTED, null, TODAY.plusDays(15), TODAY);
        assertThat(ret.getReturnDueDate()).isEqualTo(TODAY.plusDays(15));
        assertThatThrownBy(() -> response(d, CreditorPosition.ACCEPTS_CLAIM)
                .withCommercialOutcome(d, CommercialOutcome.RETURN_ACCEPTED, null, TODAY, TODAY))
                .hasMessageContaining("depois de hoje");
        assertThatThrownBy(() -> response(d, CreditorPosition.ACCEPTS_CLAIM)
                .withCommercialOutcome(d, CommercialOutcome.CANCELLATION, null, TODAY.plusDays(5), TODAY))
                .hasMessageContaining("só quando o credor aceita a devolução");

        DisputeCreditorResponse discount = response(d, CreditorPosition.PARTIAL);
        discount.withCommercialOutcome(d, CommercialOutcome.DISCOUNT, new BigDecimal("120.00"), null, TODAY);
        assertThat(discount.getOutcomeAmount()).isEqualTo(Money.of("120.00"));
        assertThatThrownBy(() -> response(d, CreditorPosition.PARTIAL)
                .withCommercialOutcome(d, CommercialOutcome.DISCOUNT, null, null, TODAY))
                .hasMessageContaining("valor do abatimento");
        assertThatThrownBy(() -> response(d, CreditorPosition.PARTIAL)
                .withCommercialOutcome(d, CommercialOutcome.DISCOUNT, new BigDecimal("500.01"), null, TODAY))
                .hasMessageContaining("passa do valor contestado");
        assertThatThrownBy(() -> response(d, CreditorPosition.ACCEPTS_CLAIM)
                .withCommercialOutcome(d, CommercialOutcome.CANCELLATION, new BigDecimal("10"), null, TODAY))
                .hasMessageContaining("Valor só no abatimento");

        Dispute paid = dispute(DisputeType.ALREADY_PAID);
        assertThatThrownBy(() -> response(paid, CreditorPosition.CONFIRMS_DEBT)
                .withCommercialOutcome(paid, CommercialOutcome.REFUSED, null, null, TODAY))
                .hasMessageContaining("só na contestação de produto");
        // sem desfecho, nada muda (as outras naturezas continuam iguais)
        DisputeCreditorResponse plain = response(paid, CreditorPosition.INFORMATION);
        plain.withCommercialOutcome(paid, null, null, null, TODAY);
        assertThat(plain.getCommercialOutcome()).isNull();
        // a resposta nunca resolve a contestação
        assertThat(d.getStatus()).isEqualTo(DisputeStatus.OPEN);
    }

    @Test
    void withoutInvoiceKeepsTheRestOfTheClaim() {
        ProductClaim claim = ProductClaim.of("NF 9/1", LocalDate.of(2026, 11, 1), ProductRequest.EXCHANGE,
                new BigDecimal("10.00"), LocalDate.of(2026, 12, 5));
        ProductClaim erased = claim.withoutInvoice();
        assertThat(erased.getInvoiceNumber()).isNull();
        assertThat(erased.getRequest()).isEqualTo(ProductRequest.EXCHANGE);
        assertThat(erased.getReceivedOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(erased.getAffectedAmount()).isEqualTo(claim.getAffectedAmount());
    }
}
