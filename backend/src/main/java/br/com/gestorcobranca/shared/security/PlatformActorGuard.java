package br.com.gestorcobranca.shared.security;

/**
 * Operação da equipe da plataforma (ADR 0019): exige a permissão <strong>e</strong> o ator do tenant da plataforma —
 * defesa em profundidade, porque as permissões {@link Permission#PLATFORM_ONLY} só existem no perfil
 * {@code PLATFORM_ADMIN} desse tenant. Fora dele → {@link ScopeAccessDeniedException} (403) e {@code ACCESS_DENIED
 * reason=platform_tenant_required} no log de acesso. Só o {@code organization}, dono do tenant, implementa
 * ({@code ArchitectureTest}).
 */
public interface PlatformActorGuard {

    /** @return o ator da plataforma */
    Actor requirePlatform(Permission permission);
}
