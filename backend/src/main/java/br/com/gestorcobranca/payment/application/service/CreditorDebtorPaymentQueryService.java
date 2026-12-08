package br.com.gestorcobranca.payment.application.service;

import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries;
import br.com.gestorcobranca.payment.application.port.out.CreditorDebtorPaymentReader;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Pagamentos do devedor no credor do ator para a ficha "Devedor" ({@code payment :: creditor}, ADR 0020): só leitura,
 * lista branca montada aqui, só do credor do ator (no SQL).
 */
@Service
@Transactional(readOnly = true)
class CreditorDebtorPaymentQueryService implements CreditorDebtorPaymentQueries {

    private static final String RESOURCE = "payment";

    private final CreditorDebtorPaymentReader reader;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorDebtorPaymentQueryService(CreditorDebtorPaymentReader reader, AccessScope accessScope,
                                      CurrentActor currentActor, CreditorPortalReadTimeout readTimeout) {
        this.reader = reader;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.readTimeout = readTimeout;
    }

    @Override
    public List<PaymentEvent> timeline(UUID debtorId, TimelineQuery query) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        UUID creditorId = actor.creditorScope().creditorIds().iterator().next();
        if (debtorId == null || query == null) {
            return List.of();
        }
        readTimeout.apply();
        return reader.timeline(creditorId, debtorId, query);
    }
}
