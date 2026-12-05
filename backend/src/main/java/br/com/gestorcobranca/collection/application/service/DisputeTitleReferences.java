package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.domain.model.CommercialOutcome;
import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.model.DisputeCreditorResponse;
import br.com.gestorcobranca.collection.domain.repository.DisputeCreditorResponseRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.debt.application.port.spi.TitleDisputeReferences;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Implementa a porta do debt (ADR-0010, {@code debt :: spi}): a contestação citada na correção de valor do título e o
 * que o credor autorizou nela (decisões 1864–1865). Só leitura, sem escopo próprio — o debt já conferiu o título no
 * escopo do ator e confere se a contestação cobre o título e é do mesmo credor. A tradução para os tipos do debt é
 * exaustiva: situação ou desfecho novo no collection quebra a compilação aqui.
 */
@Component
@Transactional(readOnly = true)
class DisputeTitleReferences implements TitleDisputeReferences {

    private final DisputeRepository disputes;
    private final DisputeCreditorResponseRepository responses;

    DisputeTitleReferences(DisputeRepository disputes, DisputeCreditorResponseRepository responses) {
        this.disputes = disputes;
        this.responses = responses;
    }

    @Override
    public Optional<DisputeReference> find(UUID disputeId) {
        if (disputeId == null) {
            return Optional.empty();
        }
        return disputes.findById(disputeId).map(d -> {
            Optional<DisputeCreditorResponse> last = responses.findByDisputeIdOrderByReceivedAtAsc(d.getId()).stream()
                    .filter(r -> r.getCommercialOutcome() != null)
                    .reduce((first, second) -> second);
            var claim = d.getProductClaim();
            return new DisputeReference(d.getId(), d.getCreditorId(), d.getTitleIds(), standing(d),
                    last.map(r -> authorization(r.getCommercialOutcome())).orElse(null),
                    last.map(r -> CollectionViews.amount(r.getOutcomeAmount())).orElse(null),
                    claim == null ? null : CollectionViews.amount(claim.getAffectedAmount()));
        });
    }

    private static Standing standing(Dispute d) {
        return switch (d.getStatus()) {
            case OPEN, UNDER_REVIEW -> Standing.PENDING;
            case WITHDRAWN -> Standing.WITHDRAWN;
            case RESOLVED -> switch (d.getOutcome()) {
                case UPHELD -> Standing.UPHELD;
                case PARTIALLY_UPHELD -> Standing.PARTIALLY_UPHELD;
                case REJECTED -> Standing.REJECTED;
            };
        };
    }

    private static CreditorAuthorization authorization(CommercialOutcome outcome) {
        return switch (outcome) {
            case REFUSED -> CreditorAuthorization.REFUSED;
            case RETURN_ACCEPTED -> CreditorAuthorization.RETURN;
            case EXCHANGE_OR_REPAIR -> CreditorAuthorization.EXCHANGE_OR_REPAIR;
            case DISCOUNT -> CreditorAuthorization.DISCOUNT;
            case CANCELLATION -> CreditorAuthorization.CANCELLATION;
        };
    }
}
