package br.com.gestorcobranca.debt.application.port.spi;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Contestação citada na correção de valor do título (fase B da devolução de produto, decisões 1864–1865; implementada
 * pelo collection, ADR-0010). Antes, a contestação informada no pedido era só uma referência sem conferência e bastava
 * para pedir uma correção acima do limite; agora ela precisa existir, cobrir o título, ser do mesmo credor e não ter sido
 * julgada improcedente nem retirada — no pedido e de novo na aprovação. O que o credor autorizou aparece para quem
 * aprova e sugere o abatimento na tela. Contrato em termos do debt: o collection traduz o seu ciclo de vida para
 * {@link Standing} e {@link CreditorAuthorization} com {@code switch} exaustivo. Só leitura, sem escopo próprio — o debt
 * já conferiu o título no escopo do ator.
 */
public interface TitleDisputeReferences {

    Optional<DisputeReference> find(UUID disputeId);

    /** Situação da contestação vista pelo debt. */
    enum Standing { PENDING, UPHELD, PARTIALLY_UPHELD, REJECTED, WITHDRAWN }

    /** Último desfecho comercial informado pelo credor. */
    enum CreditorAuthorization { REFUSED, RETURN, EXCHANGE_OR_REPAIR, DISCOUNT, CANCELLATION }

    /**
     * @param authorization  último desfecho comercial do credor (nulo = nenhum)
     * @param creditorAmount valor do abatimento autorizado pelo credor (só com {@link CreditorAuthorization#DISCOUNT})
     * @param affectedAmount valor afetado informado na alegação de produto (cancelamento parcial; nulo = não informado)
     */
    record DisputeReference(UUID id, UUID creditorId, Set<UUID> titleIds, Standing standing,
                            CreditorAuthorization authorization, BigDecimal creditorAmount, BigDecimal affectedAmount) {

        public DisputeReference {
            titleIds = titleIds == null ? Set.of() : Set.copyOf(titleIds);
        }

        /** Cobre o título e é do mesmo credor (só então os dados podem ser mostrados a quem trabalha o título). */
        public boolean covers(UUID titleId, UUID titleCreditorId) {
            return titleIds.contains(titleId) && creditorId.equals(titleCreditorId);
        }

        /** Serve de justificativa: cobre o título, é do mesmo credor e não foi improcedente nem retirada. */
        public boolean supports(UUID titleId, UUID titleCreditorId) {
            return covers(titleId, titleCreditorId) && standing != Standing.REJECTED && standing != Standing.WITHDRAWN;
        }
    }
}
