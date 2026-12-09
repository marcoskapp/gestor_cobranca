package br.com.gestorcobranca.negotiation.infrastructure.persistence;

import br.com.gestorcobranca.negotiation.application.port.out.TermLinkRoutes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Rotas dos links de leitura do termo em {@code negotiation.term_reading_link_route} (tabela global, sem RLS:
 * consultada antes de haver assessoria). Só o hash do token, ids e a validade.
 */
@Component
class JdbcTermLinkRoutes implements TermLinkRoutes {

    private final JdbcTemplate jdbc;

    JdbcTermLinkRoutes(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void register(String tokenHash, UUID tenantId, UUID linkId, Instant expiresAt) {
        jdbc.update("""
                insert into negotiation.term_reading_link_route (token_hash, tenant_id, link_id, expires_at, created_at)
                values (?, ?, ?, ?, now())
                """, tokenHash, tenantId, linkId, Timestamp.from(expiresAt));
    }

    @Override
    public Optional<Route> find(String tokenHash) {
        return jdbc.query("""
                        select tenant_id, link_id, expires_at from negotiation.term_reading_link_route
                        where token_hash = ?
                        """,
                (rs, n) -> new Route(rs.getObject("tenant_id", UUID.class), rs.getObject("link_id", UUID.class),
                        rs.getTimestamp("expires_at").toInstant()), tokenHash).stream().findFirst();
    }

    @Override
    public void remove(String tokenHash) {
        jdbc.update("delete from negotiation.term_reading_link_route where token_hash = ?", tokenHash);
    }

    @Override
    public int purgeExpired(Instant before) {
        return jdbc.update("delete from negotiation.term_reading_link_route where expires_at < ?",
                Timestamp.from(before));
    }
}
