package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorDebtorCaseQueries;
import br.com.gestorcobranca.collection.application.port.out.CreditorDebtorCaseReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cobrança do devedor no credor do ator para a ficha "Devedor" (ADR 0020): atendimentos por dia e contestações, só do
 * credor do ator (no SQL), em lista branca. A ficha da contestação só existe para o credor quando a assessoria pediu a
 * posição dele (decisão 1423): fora disso, o item leva só o título.
 */
@Service
@Transactional(readOnly = true)
class CreditorDebtorCaseQueryService implements CreditorDebtorCaseQueries {

    private final CreditorDebtorCaseReader reader;
    private final CreditorDisputeAccess creditorAccess;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorDebtorCaseQueryService(CreditorDebtorCaseReader reader, CreditorDisputeAccess creditorAccess,
                                   CreditorPortalReadTimeout readTimeout) {
        this.reader = reader;
        this.creditorAccess = creditorAccess;
        this.readTimeout = readTimeout;
    }

    @Override
    public Optional<LocalDate> lastAttendedOn(UUID debtorId, LocalDate until) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        if (debtorId == null) {
            return Optional.empty();
        }
        readTimeout.apply();
        return reader.lastAttendedOn(creditorId, debtorId, until);
    }

    @Override
    public List<CaseEvent> timeline(UUID debtorId, TimelineQuery query) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        if (debtorId == null || query == null) {
            return List.of();
        }
        readTimeout.apply();
        return reader.timeline(creditorId, debtorId, query).stream()
                .map(r -> new CaseEvent(r.occurredOn(), r.kindRank(), r.itemId(), r.kind(),
                        r.withRequest() ? r.disputeId() : null, r.titleId()))
                .toList();
    }
}
