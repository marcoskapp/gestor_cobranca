package br.com.gestorcobranca.collection;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorResponseCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeQuery;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ProductClaimInput;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ResolveCommand;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.support.TestCnpj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Devolução de produto alegada pelo devedor, fase A (decisões 1850–1858), contra o PostgreSQL real: dados da alegação na
 * abertura e na correção, reincidência por credor e pela raiz do CNPJ (matriz e filial), janela de 90 dias, visão do
 * supervisor e desfecho comercial do credor (sem resolver a contestação).
 */
class DisputeProductClaimIT extends CollectionTestSupport {

    @BeforeEach
    void setUp() {
        provision("prod");
    }

    private UUID company(String cnpj) {
        return system(() -> ingestion.upsertDebtor(new DebtorRecord(cnpj, "Empresa " + cnpj.substring(0, 4) + " Ltda",
                null, List.of(), "Empresa " + cnpj.substring(0, 4), List.of())).id());
    }

    private DisputeView openProduct(UUID creditorId, UUID portfolioId, UUID debtor, ProductClaimInput product) {
        load(creditorId, portfolioId, debtor, "500.00");
        UUID caseId = activeCase(debtor, portfolioId).id();
        return asManager(() -> disputes.open(caseId, new OpenDisputeCommand(Set.of(), "PRODUCT_OR_SERVICE", "DEBTOR",
                "Produto chegou com defeito", null, null, product)));
    }

    private void reject(DisputeView d) {
        asSupervisor(() -> disputes.resolve(d.id(), new ResolveCommand("REJECTED", "Laudo sem defeito", null)));
    }

    private static ProductClaimInput claim(String request) {
        return new ProductClaimInput("NF 1234/1", LocalDate.now().minusDays(10), request, new BigDecimal("320.00"));
    }

    @Test
    void claimIsStoredAndRepeatIsFlaggedOnlyForTheSameCreditorAndCompany() {
        String matriz = TestCnpj.digits();
        UUID head = company(matriz);
        UUID branch = company(TestCnpj.branch(matriz, 2));

        DisputeView first = openProduct(creditorA, portfolioA, head, claim("RETURN"));
        assertThat(first.product().request()).isEqualTo("RETURN");
        assertThat(first.product().invoiceNumber()).isEqualTo("NF 1234/1");
        assertThat(first.product().affectedAmount()).isEqualByComparingTo("320.00");
        assertThat(first.repeatOfDisputeId()).isNull();
        reject(first);

        // filial da mesma empresa, mesmo credor: reincidente, e entra na visão do supervisor
        DisputeView repeat = openProduct(creditorA, portfolioA, branch, claim("EXCHANGE"));
        assertThat(repeat.repeatOfDisputeId()).isEqualTo(first.id());
        var supervision = asSupervisor(() -> disputes.search(new DisputeQuery(creditorA, Set.of(), Set.of(), Set.of(),
                null, false, false, null, null, null, false, false, true), PageQuery.of(0, 50)));
        assertThat(supervision.content()).extracting(DisputeView::id).contains(repeat.id());
        assertThat(count("select count(*) from shared.business_event where event_type = 'dispute.repeat_flagged' "
                + "and reference_id = ?", repeat.id())).isEqualTo(1);

        // mesma empresa em outro credor: nunca marca (o supervisor de B não fica sabendo de A)
        DisputeView otherCreditor = openProduct(creditorB, portfolioB, head, claim("RETURN"));
        assertThat(otherCreditor.repeatOfDisputeId()).isNull();
    }

    @Test
    void rejectionOlderThanTheWindowDoesNotFlag() {
        UUID debtor = company(TestCnpj.digits());
        DisputeView old = openProduct(creditorA, portfolioA, debtor, claim("REPAIR"));
        reject(old);
        system(() -> jdbcTemplate.update(
                "update collection.dispute set resolved_at = now() - interval '91 days' where id = ?", old.id()));
        DisputeView fresh = openProduct(creditorA, portfolioA, debtor, null);
        assertThat(fresh.repeatOfDisputeId()).isNull();
        assertThat(fresh.product()).isNull();

        // os dados podem vir depois (ex.: aberta pela tabulação)
        DisputeView recorded = asManager(() -> disputes.recordProductClaim(fresh.id(), claim("DISCOUNT")));
        assertThat(recorded.product().request()).isEqualTo("DISCOUNT");
    }

    @Test
    void productDataOnlyOnProductDisputes() {
        UUID debtor = debtor("52998224725");
        load(creditorA, portfolioA, debtor, "300.00");
        UUID caseId = activeCase(debtor, portfolioA).id();
        assertThatThrownBy(() -> asManager(() -> disputes.open(caseId, new OpenDisputeCommand(Set.of(), "ALREADY_PAID",
                "DEBTOR", "Pagou", null, null, claim("RETURN"))))).isInstanceOf(BusinessRuleException.class);
        DisputeView paid = asManager(() -> disputes.open(caseId, new OpenDisputeCommand(Set.of(), "ALREADY_PAID",
                "DEBTOR", "Pagou", null, null)));
        assertThatThrownBy(() -> asManager(() -> disputes.registerCreditorResponse(paid.id(),
                new CreditorResponseCommand("CONFIRMS_DEBT", "Não consta", null, null, "REFUSED", null, null), List.of())))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void creditorOutcomeIsRecordedWithoutResolving() {
        DisputeView d = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("DISCOUNT"));
        var response = asManager(() -> disputes.registerCreditorResponse(d.id(), new CreditorResponseCommand("PARTIAL",
                "Abate o frete", null, null, "DISCOUNT", new BigDecimal("80.00"), null), List.of()));
        assertThat(response.commercialOutcome()).isEqualTo("DISCOUNT");
        assertThat(response.outcomeAmount()).isEqualByComparingTo("80.00");
        assertThat(asManager(() -> disputes.get(d.id())).status()).isIn("OPEN", "UNDER_REVIEW");
        assertThatThrownBy(() -> asManager(() -> disputes.registerCreditorResponse(d.id(), new CreditorResponseCommand(
                "CONFIRMS_DEBT", "Recusa", null, null, "CANCELLATION", null, null), List.of())))
                .isInstanceOf(BusinessRuleException.class);
    }

    /** SEG-20261205-60: a anonimização do devedor apaga a nota fiscal, mesmo com a contestação encerrada; o resto fica. */
    @Test
    void debtorAnonymizationErasesTheInvoiceEvenWhenResolved() {
        UUID debtor = company(TestCnpj.digits());
        DisputeView d = openProduct(creditorA, portfolioA, debtor, claim("RETURN"));
        reject(d);
        assertThat(count("select count(*) from collection.dispute where id = ? and product_invoice_encrypted is not null",
                d.id())).isEqualTo(1);
        // cifrada no banco: o número nunca aparece em claro
        assertThat(count("select count(*) from collection.dispute where id = ? and product_invoice_encrypted like '%1234%'",
                d.id())).isZero();

        publishAndAwait(new br.com.gestorcobranca.shared.events.debt.DebtorAnonymized(
                br.com.gestorcobranca.shared.domain.Ids.newId(), tenant, java.time.Instant.now(), debtor),
                "collection.debtor-anonymized");

        DisputeView after = asSupervisor(() -> disputes.get(d.id()));
        assertThat(after.product().invoiceNumber()).isNull();
        assertThat(after.product().request()).isEqualTo("RETURN");
        assertThat(after.product().affectedAmount()).isEqualByComparingTo("320.00");
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.product_invoice_anonymized' "
                + "and entity_id = ?", debtor)).isEqualTo(1);
    }
}
