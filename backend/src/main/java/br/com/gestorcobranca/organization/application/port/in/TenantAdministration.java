package br.com.gestorcobranca.organization.application.port.in;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Gestão de assessorias (tenants) e de suas configurações gerais. */
public interface TenantAdministration {

    /**
     * Cria uma assessoria. Chamado pelo provisionamento orquestrado no módulo identity, que na
     * mesma transação cria perfis padrão e o administrador. Requer TENANT_MANAGE.
     */
    TenantView createTenant(CreateTenantCommand command);

    /**
     * Cria o tenant da plataforma se ainda não existir (bootstrap da primeira inicialização).
     * Uso interno: não é exposto via API.
     *
     * @return tenant da plataforma e indicação se foi criado agora
     */
    PlatformTenant ensurePlatformTenant(String cnpj);

    record PlatformTenant(TenantView tenant, boolean created) {
    }

    /** Resolução do tenant no login (antes da autenticação). Não exige ator. */
    Optional<TenantView> findBySlug(String slug);

    Optional<TenantView> findById(UUID tenantId);

    /** Assessoria do usuário autenticado. */
    TenantView currentTenant();

    /** Configurações da própria assessoria ({@code ORG_SETTINGS_MANAGE}), com a versão lida (outra → 409). */
    TenantView updateCurrentTenant(UpdateTenantSettingsCommand command);

    /** Plataforma: lista todas as assessorias. Requer TENANT_MANAGE. */
    List<TenantView> listTenants();

    /**
     * Plataforma: suspende ou reativa uma assessoria. Requer TENANT_MANAGE e ator do tenant da plataforma; registra na
     * trilha da plataforma e na da assessoria.
     */
    TenantView changeTenantStatus(UUID tenantId, boolean active, String reason);

    /**
     * Plataforma: cadastro de uma assessoria para edição, com a indicação de se o identificador ainda pode ser trocado
     * (só antes do primeiro uso). Requer TENANT_MANAGE e ator do tenant da plataforma; a assessoria alvo não pode ser
     * a da plataforma (404). Registra o acesso da plataforma ({@code PLATFORM_TENANT_DATA_VIEWED}).
     */
    TenantRegistration registration(UUID tenantId);

    /**
     * Plataforma: corrige o cadastro de uma assessoria — razão social, nome fantasia, CNPJ (correção, não troca de
     * titular; único entre as assessorias) e, só antes do primeiro uso, o identificador de acesso. Motivo obrigatório e
     * versão lida (outra → 409). Sem diferença, nada é gravado. Registra na trilha da plataforma e na da assessoria e
     * avisa a assessoria por evento ({@code TenantRegistrationCorrected}).
     */
    TenantView correctRegistration(UUID tenantId, CorrectRegistrationCommand command);

    /**
     * @param slugEditable o identificador ainda pode ser trocado (a assessoria não tem uso: ninguém entrou, nenhum
     *                     usuário ativo ou desativado, portal do credor nunca configurado)
     */
    record TenantRegistration(TenantView tenant, boolean slugEditable) {
    }

    record CorrectRegistrationCommand(long expectedVersion, String slug, String legalName, String tradeName,
                                      String cnpj, String reason) {
    }

    record CreateTenantCommand(String slug, String legalName, String tradeName, String cnpj) {
    }

    record UpdateTenantSettingsCommand(long expectedVersion, String legalName, String tradeName,
                                       LocalTime contactWindowStart, LocalTime contactWindowEnd,
                                       boolean contactOnSaturday, boolean contactOnSunday) {
    }
}
