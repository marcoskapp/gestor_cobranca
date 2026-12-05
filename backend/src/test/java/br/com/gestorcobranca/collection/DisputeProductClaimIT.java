package br.com.gestorcobranca.collection;

import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.AwaitReturnCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CloseReturnCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorResponseCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeQuery;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ProductClaimInput;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ResolveCommand;
import br.com.gestorcobranca.collection.application.service.CollectionTestHooks;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.TitleAmountAdjustmentUseCases;
import br.com.gestorcobranca.debt.application.port.in.TitleAmountAdjustmentUseCases.AdjustmentCommand;
import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.support.TestCnpj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

    @Autowired
    TitleAmountAdjustmentUseCases amountAdjustments;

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

    /** Fase B (decisões 1860–1863): aguardar devolução só após o aceite, sinal de vencido e confirmação humana. */
    @Test
    void awaitingReturnFlagsOverdueAndWaitsForTheHumanConfirmation() {
        DisputeView d = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("RETURN"));
        LocalDate due = LocalDate.now().plusDays(10);
        assertThatThrownBy(() -> asManager(() -> disputes.awaitReturn(d.id(), new AwaitReturnCommand(due))))
                .isInstanceOf(ConflictException.class);

        asManager(() -> disputes.registerCreditorResponse(d.id(), new CreditorResponseCommand("ACCEPTS_CLAIM",
                "Aceita a devolução", null, null, "RETURN_ACCEPTED", null, due), List.of()));
        DisputeView awaiting = asManager(() -> disputes.awaitReturn(d.id(), new AwaitReturnCommand(due)));
        assertThat(awaiting.productReturn().status()).isEqualTo("AWAITING");
        assertThat(awaiting.productReturn().dueDate()).isEqualTo(due);
        assertThat(awaiting.blocksCollection()).isTrue();

        // prazo vencido: a tarefa sinaliza uma vez e a contestação entra na visão do supervisor
        system(() -> jdbcTemplate.update("update collection.dispute set return_due_date = ? where id = ?",
                LocalDate.now().minusDays(1), d.id()));
        assertThat(system(() -> CollectionTestHooks.flagOverdueReturns(applicationContext))).isEqualTo(1);
        assertThat(system(() -> CollectionTestHooks.flagOverdueReturns(applicationContext))).isZero();
        assertThat(asManager(() -> disputes.get(d.id())).productReturn().overdue()).isTrue();
        assertThat(asSupervisor(() -> disputes.search(new DisputeQuery(creditorA, Set.of(), Set.of(), Set.of(),
                null, false, false, null, null, null, false, false, true), PageQuery.of(0, 50))).content())
                .extracting(DisputeView::id).contains(d.id());
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_overdue' "
                + "and entity_id = ?", d.id())).isEqualTo(1);

        // a resolução espera a confirmação de uma pessoa
        assertThatThrownBy(() -> reject(d)).isInstanceOf(ConflictException.class);
        DisputeView closed = asManager(() -> disputes.closeReturn(d.id(), new CloseReturnCommand(false, null)));
        assertThat(closed.productReturn().status()).isEqualTo("NOT_RETURNED");
        reject(d);
        assertThat(asManager(() -> disputes.get(d.id())).blocksCollection()).isTrue();
        assertThat(asManager(() -> disputes.get(d.id())).status()).isEqualTo("RESOLVED");
    }

    /** Fase B (decisões 1861 e 1866): recebido com a data e auditoria; desistência encerra a espera. */
    @Test
    void receivedReturnAndWithdrawalWhileAwaiting() {
        LocalDate due = LocalDate.now().plusDays(10);
        DisputeView received = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("RETURN"));
        asManager(() -> disputes.registerCreditorResponse(received.id(), new CreditorResponseCommand("ACCEPTS_CLAIM",
                "Aceita", null, null, "RETURN_ACCEPTED", null, due), List.of()));
        asManager(() -> disputes.awaitReturn(received.id(), new AwaitReturnCommand(due)));
        DisputeView closed = asManager(() -> disputes.closeReturn(received.id(),
                new CloseReturnCommand(true, LocalDate.now().minusDays(1))));
        assertThat(closed.productReturn().status()).isEqualTo("RECEIVED");
        assertThat(closed.productReturn().receivedOn()).isEqualTo(LocalDate.now().minusDays(1));
        assertThat(count("select count(*) from shared.audit_event where action = 'dispute.return_closed' "
                + "and entity_id = ?", received.id())).isEqualTo(1);

        DisputeView withdrawn = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("RETURN"));
        asManager(() -> disputes.registerCreditorResponse(withdrawn.id(), new CreditorResponseCommand("ACCEPTS_CLAIM",
                "Aceita", null, null, "RETURN_ACCEPTED", null, due), List.of()));
        asManager(() -> disputes.awaitReturn(withdrawn.id(), new AwaitReturnCommand(due)));
        asManager(() -> disputes.withdraw(withdrawn.id(), "Devedor desistiu"));
        assertThat(asManager(() -> disputes.get(withdrawn.id())).productReturn().status()).isEqualTo("CANCELLED");
        system(() -> jdbcTemplate.update("update collection.dispute set return_due_date = ? where id = ?",
                LocalDate.now().minusDays(1), withdrawn.id()));
        assertThat(system(() -> CollectionTestHooks.flagOverdueReturns(applicationContext))).isZero();
    }

    /** Fase B (decisão 1864): a contestação citada na correção de valor é conferida e o que o credor autorizou aparece. */
    @Test
    void amountAdjustmentChecksTheCitedDispute() {
        DisputeView d = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("DISCOUNT"));
        UUID title = d.titleIds().iterator().next();
        AdjustmentCommand reduction = new AdjustmentCommand(Map.of("PRINCIPAL", new BigDecimal("200.00")),
                "DISPUTE_UPHELD", "Abatimento autorizado pelo credor", d.id());
        AdjustmentCommand fake = new AdjustmentCommand(Map.of("PRINCIPAL", new BigDecimal("200.00")),
                "DISPUTE_UPHELD", "Abatimento", UUID.randomUUID());
        assertThatThrownBy(() -> asManager(() -> amountAdjustments.request(title, fake, null)))
                .isInstanceOf(BusinessRuleException.class);

        asManager(() -> disputes.registerCreditorResponse(d.id(), new CreditorResponseCommand("PARTIAL",
                "Abate parte da compra", null, null, "DISCOUNT", new BigDecimal("300.00"), null), List.of()));
        asSupervisor(() -> disputes.resolve(d.id(), new ResolveCommand("PARTIALLY_UPHELD", "Credor abateu 300", null)));
        UUID requester = UUID.randomUUID();
        var requested = as(requester, DefaultRoles.GESTOR, CreditorScope.ALL,
                () -> amountAdjustments.request(title, reduction, null));
        assertThat(requested.status()).isEqualTo("PENDING_APPROVAL");
        var approval = asManager(() -> amountAdjustments.approval(requested.id()));
        assertThat(approval.dispute().authorization()).isEqualTo("DISCOUNT");
        assertThat(approval.dispute().creditorAmount()).isEqualByComparingTo("300.00");
        assertThat(approval.dispute().standing()).isEqualTo("PARTIALLY_UPHELD");
        assertThat(approval.dispute().valid()).isTrue();
        var support = asManager(() -> amountAdjustments.disputeSupport(title, d.id()));
        assertThat(support.creditorAmount()).isEqualByComparingTo("300.00");
        assertThat(support.titleCount()).isEqualTo(1);
        as(requester, DefaultRoles.GESTOR, CreditorScope.ALL,
                () -> amountAdjustments.cancel(requested.id(), "Refeito depois"));

        // contestação de outro credor: recusada no pedido e sem dados na consulta
        DisputeView ofB = openProduct(creditorB, portfolioB, company(TestCnpj.digits()), claim("DISCOUNT"));
        assertThatThrownBy(() -> asManager(() -> amountAdjustments.request(title, new AdjustmentCommand(
                Map.of("PRINCIPAL", new BigDecimal("200.00")), "DISPUTE_UPHELD", "Abatimento", ofB.id()), null)))
                .isInstanceOf(BusinessRuleException.class);
        var foreign = asManager(() -> amountAdjustments.disputeSupport(title, ofB.id()));
        assertThat(foreign.valid()).isFalse();
        assertThat(foreign.standing()).isNull();
        assertThat(foreign.creditorAmount()).isNull();

        // a contestação cai entre o pedido e a aprovação: a aprovação recusa (decisão 1865)
        DisputeView open = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("DISCOUNT"));
        UUID openTitle = open.titleIds().iterator().next();
        var pending = as(requester, DefaultRoles.GESTOR, CreditorScope.ALL, () -> amountAdjustments.request(openTitle,
                new AdjustmentCommand(Map.of("PRINCIPAL", new BigDecimal("200.00")), "DISPUTE_UPHELD", "Abatimento",
                        open.id()), null));
        asManager(() -> disputes.withdraw(open.id(), "Devedor desistiu"));
        assertThat(asManager(() -> amountAdjustments.approval(pending.id())).dispute().valid()).isFalse();
        assertThat(asManager(() -> amountAdjustments.approval(pending.id())).dispute().standing()).isEqualTo("WITHDRAWN");
        assertThatThrownBy(() -> asManager(() -> amountAdjustments.approve(pending.id(), "Conferido")))
                .isInstanceOf(ConflictException.class);

        // improcedente não serve de justificativa
        DisputeView rejected = openProduct(creditorA, portfolioA, company(TestCnpj.digits()), claim("RETURN"));
        reject(rejected);
        UUID other = rejected.titleIds().iterator().next();
        assertThatThrownBy(() -> asManager(() -> amountAdjustments.request(other, new AdjustmentCommand(
                Map.of("PRINCIPAL", new BigDecimal("200.00")), "DISPUTE_UPHELD", "Abatimento", rejected.id()), null)))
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
