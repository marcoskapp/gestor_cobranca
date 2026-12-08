package br.com.gestorcobranca.organization.application.service;

import br.com.gestorcobranca.organization.domain.model.Tenant;
import br.com.gestorcobranca.organization.domain.repository.TenantRepository;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.PlatformActorGuard;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Guarda das operações da plataforma (ADR 0019): a permissão e o ator do tenant da plataforma, lido do cadastro da
 * assessoria (o {@code organization} é o dono de {@code tenant.platform}).
 */
@Component
class PlatformActorGuardService implements PlatformActorGuard {

    private final TenantRepository tenants;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;

    PlatformActorGuardService(TenantRepository tenants, AccessScope accessScope, CurrentActor currentActor,
                              AccessLogger accessLogger) {
        this.tenants = tenants;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
    }

    @Override
    public Actor requirePlatform(Permission permission) {
        if (permission == null || !permission.isPlatformOnly()) {
            throw new IllegalArgumentException("Permissão que não é exclusiva da plataforma: " + permission);
        }
        accessScope.requirePermission(permission);
        Actor actor = currentActor.get();
        boolean platform = actor.tenantId() != null
                && tenants.findById(actor.tenantId()).map(Tenant::isPlatform).orElse(false);
        if (!platform) {
            accessLogger.log(AccessEvent.of(AccessEventType.ACCESS_DENIED, actor, Map.of(
                    "permission", permission.name(), "reason", "platform_tenant_required")));
            throw new ScopeAccessDeniedException();
        }
        return actor;
    }
}
