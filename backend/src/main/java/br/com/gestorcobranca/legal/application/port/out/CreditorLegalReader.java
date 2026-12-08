package br.com.gestorcobranca.legal.application.port.out;

import br.com.gestorcobranca.legal.application.port.in.creditor.CreditorLegalQueries.LegalEvent;
import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.util.List;
import java.util.UUID;

/**
 * Fases do jurídico da ficha "Devedor" do portal do credor (ADR 0020) no schema do legal, sempre com o credor e o
 * devedor na mesma instrução. Lê só ids, dias e a fase — nunca o motivo, o processo, o escritório ou valores.
 */
public interface CreditorLegalReader {

    List<LegalEvent> timeline(UUID creditorId, UUID debtorId, TimelineQuery query);
}
