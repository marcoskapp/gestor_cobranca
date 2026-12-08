package br.com.gestorcobranca.payment.application.port.out;

import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries.PaymentEvent;
import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.util.List;
import java.util.UUID;

/**
 * Pagamentos da ficha "Devedor" do portal do credor (ADR 0020) no schema do payment, sempre com o credor e o devedor na
 * mesma instrução. Lê só dias, situação, valor e a origem do recebimento.
 */
public interface CreditorDebtorPaymentReader {

    List<PaymentEvent> timeline(UUID creditorId, UUID debtorId, TimelineQuery query);
}
