package br.com.gestorcobranca.negotiation.application.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Rotas dos links de leitura do termo (tabela global {@code negotiation.term_reading_link_route}, sem RLS: o link
 * chega sem assessoria). Guarda só o hash SHA-256 do token, ids e a validade — o link é lido depois, no tenant, sob
 * RLS.
 */
public interface TermLinkRoutes {

    void register(String tokenHash, UUID tenantId, UUID linkId, Instant expiresAt);

    Optional<Route> find(String tokenHash);

    /** Remove a rota (link revogado). */
    void remove(String tokenHash);

    /** Remove as rotas vencidas antes do instante; @return quantidade removida */
    int purgeExpired(Instant before);

    record Route(UUID tenantId, UUID linkId, Instant expiresAt) {
    }
}
