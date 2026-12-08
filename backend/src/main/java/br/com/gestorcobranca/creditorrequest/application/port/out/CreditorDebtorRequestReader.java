package br.com.gestorcobranca.creditorrequest.application.port.out;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Instruções da ficha "Devedor" do portal do credor (ADR 0020) no schema do creditorrequest, sempre com o credor e o
 * devedor na mesma instrução e a regra da "Situação do devedor" (só quem enviou) no SQL. Nunca o texto.
 */
public interface CreditorDebtorRequestReader {

    List<Row> timeline(UUID creditorId, UUID debtorId, UUID personId, TimelineQuery query);

    record Row(LocalDate occurredOn, int kindRank, UUID itemId, String kind, String protocol, String theme,
               String contextType, String effect, String status, String stage, String closedReason, UUID titleId,
               UUID openedBy) {
    }
}
