package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.crypto.EncryptedStringConverter;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Money;
import jakarta.persistence.Convert;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Dados estruturados da alegação de produto ou serviço com problema (decisão 1851): nota fiscal de origem, data do
 * recebimento, o que o devedor pede e o valor afetado. O relato livre fica na descrição da contestação (ou, quando vem
 * do portal, no pedido do portal). Nenhum campo é dado pessoal por natureza; mesmo assim nunca vai para log, evento ou
 * métrica (só o que o devedor pede e se informou valor).
 */
@Embeddable
public class ProductClaim {

    public static final int INVOICE_MAX = 60;
    /** Recebimento até 5 anos antes (prazo geral de cobrança de dívida líquida, CC art. 206 §5º I). */
    public static final int RECEIVED_MAX_YEARS = 5;
    private static final Pattern INVOICE = Pattern.compile("[A-Za-z0-9./ -]{1," + INVOICE_MAX + "}");

    /** Cifrada (identifica a compra; o devedor pode digitar dado pessoal aqui). */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "product_invoice_encrypted", length = 512)
    private String invoiceNumber;

    @Column(name = "product_received_on")
    private LocalDate receivedOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_request", length = 20)
    private ProductRequest request;

    @Column(name = "product_amount", precision = 19, scale = 2)
    private Money affectedAmount;

    protected ProductClaim() {
    }

    private ProductClaim(String invoiceNumber, LocalDate receivedOn, ProductRequest request, Money affectedAmount) {
        this.invoiceNumber = invoiceNumber;
        this.receivedOn = receivedOn;
        this.request = request;
        this.affectedAmount = affectedAmount;
    }

    /**
     * @param invoiceNumber  número da nota fiscal (opcional): letras, números, ponto, barra, hífen e espaço
     * @param receivedOn     data do recebimento (opcional): não futura e até {@value #RECEIVED_MAX_YEARS} anos atrás
     * @param request        o que o devedor pede (obrigatório)
     * @param affectedAmount valor afetado (opcional): positivo, com no máximo 2 casas decimais
     * @param today          hoje, no fuso do negócio
     */
    public static ProductClaim of(String invoiceNumber, LocalDate receivedOn, ProductRequest request,
                                  BigDecimal affectedAmount, LocalDate today) {
        String invoice = invoiceNumber == null || invoiceNumber.isBlank() ? null : invoiceNumber.strip();
        Guard.require(invoice == null || INVOICE.matcher(invoice).matches(), "dispute.product_invoice_invalid",
                "Nota fiscal: até %d caracteres, só letras, números, ponto, barra, hífen e espaço".formatted(INVOICE_MAX));
        Guard.require(request != null, "dispute.product_request_required", "Informe o que o devedor pede");
        Guard.require(receivedOn == null || !receivedOn.isAfter(today), "dispute.product_received_future",
                "A data do recebimento não pode ser futura");
        Guard.require(receivedOn == null || !receivedOn.isBefore(today.minusYears(RECEIVED_MAX_YEARS)),
                "dispute.product_received_too_old",
                "Data do recebimento até %d anos atrás".formatted(RECEIVED_MAX_YEARS));
        Guard.require(affectedAmount == null || affectedAmount.signum() > 0, "dispute.product_amount_invalid",
                "O valor afetado precisa ser maior que zero");
        Guard.require(affectedAmount == null || affectedAmount.stripTrailingZeros().scale() <= Money.SCALE,
                "dispute.product_amount_invalid", "O valor afetado tem no máximo 2 casas decimais");
        return new ProductClaim(invoice, receivedOn, request, affectedAmount == null ? null : Money.of(affectedAmount));
    }

    /** A mesma alegação sem o número da nota fiscal (anonimização do devedor; SEG-20261205-60). */
    public ProductClaim withoutInvoice() {
        return new ProductClaim(null, receivedOn, request, affectedAmount);
    }

    /** Linha vazia do embutido (contestação de outro tipo ou sem os dados). */
    public boolean isEmpty() {
        return request == null;
    }

    public String getInvoiceNumber() {
        return invoiceNumber;
    }

    public LocalDate getReceivedOn() {
        return receivedOn;
    }

    public ProductRequest getRequest() {
        return request;
    }

    public Money getAffectedAmount() {
        return affectedAmount;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ProductClaim p && Objects.equals(invoiceNumber, p.invoiceNumber)
                && Objects.equals(receivedOn, p.receivedOn) && request == p.request
                && Objects.equals(affectedAmount, p.affectedAmount);
    }

    @Override
    public int hashCode() {
        return Objects.hash(invoiceNumber, receivedOn, request, affectedAmount);
    }
}
