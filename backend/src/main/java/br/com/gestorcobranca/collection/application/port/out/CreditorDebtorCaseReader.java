package br.com.gestorcobranca.collection.application.port.out;

import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Leituras da ficha "Devedor" do portal do credor (ADR 0020) no schema do collection, sempre com o credor e o devedor
 * na mesma instrução. Lê só dias, ids e situação — nunca canal, operador, resultado, texto ou tipo da contestação.
 */
public interface CreditorDebtorCaseReader {

    Optional<LocalDate> lastAttendedOn(UUID creditorId, UUID debtorId, LocalDate until);

    List<EventRow> timeline(UUID creditorId, UUID debtorId, TimelineQuery query);

    /** @param withRequest a assessoria pediu a posição do credor nesta contestação */
    record EventRow(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID disputeId, UUID titleId,
                    boolean withRequest) {
    }
}
