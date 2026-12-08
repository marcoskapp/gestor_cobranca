package br.com.gestorcobranca.negotiation.application.port.out;

import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries.ActiveAgreement;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries.AgreementEvent;
import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Leituras da ficha "Devedor" do portal do credor (ADR 0020) no schema do negotiation, sempre com o credor e o devedor
 * na mesma instrução. Lê só situação, dias, total, número e contagem de parcelas.
 */
public interface CreditorDebtorAgreementReader {

    Optional<ActiveAgreement> activeOf(UUID creditorId, UUID debtorId, java.time.LocalDate until);

    List<AgreementEvent> timeline(UUID creditorId, UUID debtorId, TimelineQuery query);
}
