package br.com.gestorcobranca.portal.application.service;

import br.com.gestorcobranca.portal.application.PortalProperties;
import br.com.gestorcobranca.portal.application.port.in.PortalAccessUseCases.ClientInfo;
import br.com.gestorcobranca.portal.application.port.in.PortalAccessUseCases.OpenedSession;
import br.com.gestorcobranca.portal.application.port.in.PortalAccessUseCases.SessionGrant;
import br.com.gestorcobranca.portal.application.port.out.PortalTokenIssuer;
import br.com.gestorcobranca.portal.application.port.out.PortalTokenIssuer.IssuedToken;
import br.com.gestorcobranca.portal.application.service.PortalSites.Site;
import br.com.gestorcobranca.portal.domain.model.PortalConfiguration;
import br.com.gestorcobranca.portal.domain.model.PortalSession;
import br.com.gestorcobranca.portal.domain.model.SessionStatus;
import br.com.gestorcobranca.portal.domain.repository.PortalSessionRepository;
import br.com.gestorcobranca.portal.domain.service.AccessSecrets;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AuthenticationFailedException;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * Retomada da sessão do portal pelo token de renovação do cookie {@code HttpOnly}, depois de recarregar a página
 * (decisão 1683). O portal vem do endereço ({@code slug} → assessoria → RLS), e a sessão precisa ser <strong>desse</strong>
 * portal: o caminho do cookie só decide para onde o navegador o envia, não autoriza nada. A busca pelo hash trava a
 * linha, então renovações concorrentes com o mesmo cookie são serializadas e só uma gira o token. Sem tolerância a
 * reuso: o token anterior apresentado de novo revoga a sessão. Toda recusa é o mesmo 401 (sem dizer o motivo).
 */
@Component
class SessionResumer {

    private final PortalSites sites;
    private final TenantExecution tenantExecution;
    private final PortalSessionRepository sessions;
    private final PortalTokenIssuer tokens;
    private final PortalProperties properties;
    private final AccessLogger accessLogger;
    private final PortalMetrics metrics;
    private final Clock clock;

    SessionResumer(PortalSites sites, TenantExecution tenantExecution, PortalSessionRepository sessions,
                   PortalTokenIssuer tokens, PortalProperties properties, AccessLogger accessLogger, PortalMetrics metrics,
                   Clock clock) {
        this.sites = sites;
        this.tenantExecution = tenantExecution;
        this.sessions = sessions;
        this.tokens = tokens;
        this.properties = properties;
        this.accessLogger = accessLogger;
        this.metrics = metrics;
        this.clock = clock;
    }

    OpenedSession resume(String slug, String presented, ClientInfo client) {
        if (presented == null || presented.isEmpty()) {
            // primeiro acesso de todo devedor: só a métrica, sem log de acesso (ruído)
            return refused("NO_COOKIE");
        }
        if (!AccessSecrets.isWellFormedRefreshToken(presented)) {
            return refused("REFUSED");
        }
        Site site;
        try {
            site = sites.resolve(slug);
        } catch (ResourceNotFoundException e) {
            return refused("REFUSED");
        }
        OpenedSession opened = tenantExecution.callInTenant(site.tenantId(), "portal.session_resume",
                () -> attempt(site, presented));
        if (opened == null) {
            return refused("REFUSED");
        }
        metrics.session("RESUMED");
        return opened;
    }

    /** @return a sessão retomada, ou nulo se recusada (a transação confirma o que foi registrado: revogação, logs) */
    private OpenedSession attempt(Site site, String presented) {
        PortalConfiguration config;
        try {
            config = sites.enabled(site);
        } catch (ResourceNotFoundException e) {
            return null;
        }
        Instant now = Instant.now(clock);
        String hash = AccessSecrets.sha256(presented);
        PortalSession session = sessions.findByRefreshHashForUpdate(hash).orElse(null);
        if (session == null) {
            accessLogger.log(AccessEvent.anonymous(AccessEventType.SESSION_EXPIRED, site.tenantId(), null,
                    Map.of("portal", site.slug(), "reason", "refresh_unknown")));
            return null;
        }
        if (!session.getConfigurationId().equals(config.getId())) {
            // cookie de outro portal da mesma assessoria: recusa sem revogar (não é reuso)
            denied(session, "portal_mismatch", site.slug());
            return null;
        }
        String fresh = AccessSecrets.newRefreshToken();
        return switch (session.rotateRefresh(hash, AccessSecrets.sha256(fresh), now, properties.session().idleTimeout())) {
            case ROTATED -> {
                sessions.save(session);
                IssuedToken token = tokens.issue(config.getTenantId(), session.getId(), session.getDebtorId(),
                        session.getCreditorId());
                accessLogger.log(AccessEvent.forDebtor(AccessEventType.PORTAL_SESSION_RESUMED, config.getTenantId(),
                        session.getDebtorId(), session.getId(), Map.of("portal", site.slug())));
                yield new OpenedSession(new SessionGrant(token.value(), token.expiresAt(), session.getId()), fresh,
                        config.getSlug());
            }
            case REUSED -> {
                if (session.end(SessionStatus.REVOKED, "refresh_reuse", now)) {
                    sessions.save(session);
                    accessLogger.log(AccessEvent.forDebtor(AccessEventType.TOKEN_REUSE_DETECTED, config.getTenantId(),
                            session.getDebtorId(), session.getId(), Map.of("portal", site.slug())));
                    accessLogger.log(AccessEvent.forDebtor(AccessEventType.PORTAL_SESSION_REVOKED, config.getTenantId(),
                            session.getDebtorId(), session.getId(), Map.of("reason", "refresh_reuse")));
                    metrics.session("REVOKED_REUSE");
                }
                yield null;
            }
            case UNUSABLE -> {
                String reason = session.getExpiresAt().isAfter(now) ? "idle" : "absolute";
                if (session.end(SessionStatus.EXPIRED, reason, now)) {
                    sessions.save(session);
                    metrics.session("EXPIRED");
                }
                denied(session, reason, site.slug());
                yield null;
            }
            case UNKNOWN -> null;
        };
    }

    private void denied(PortalSession session, String reason, String slug) {
        accessLogger.log(AccessEvent.forDebtor(AccessEventType.SESSION_EXPIRED, session.getTenantId(),
                session.getDebtorId(), session.getId(), Map.of("portal", slug, "reason", reason)));
    }

    private OpenedSession refused(String event) {
        metrics.session("RESUME_" + event);
        throw AuthenticationFailedException.invalidToken();
    }
}
