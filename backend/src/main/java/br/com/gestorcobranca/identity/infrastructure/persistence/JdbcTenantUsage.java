package br.com.gestorcobranca.identity.infrastructure.persistence;

import br.com.gestorcobranca.organization.application.port.spi.TenantUsage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Uso da assessoria (porta {@link TenantUsage} do organization): alguém já entrou ou pode entrar com o identificador atual.
 * Uma consulta só, no tenant da assessoria (RLS) e filtrada pelo id também.
 * <ul>
 *   <li>sessão do app interno ou do portal do credor, em qualquer situação (alguém já entrou);</li>
 *   <li>usuário que não esteja só aguardando a ativação (ativo ou desativado depois de ativo);</li>
 *   <li>pessoa ou liberação do portal do credor, ou endereço próprio de credor (links e convites com o identificador).</li>
 * </ul>
 */
@Component
class JdbcTenantUsage implements TenantUsage {

    private static final String SQL = """
            select exists (select 1 from identity.auth_session where tenant_id = ?)
                or exists (select 1 from identity.app_user where tenant_id = ? and status <> 'PENDING_ACTIVATION')
                or exists (select 1 from identity.creditor_session where tenant_id = ?)
                or exists (select 1 from identity.creditor_user where tenant_id = ?)
                or exists (select 1 from identity.creditor_portal_access where tenant_id = ?)
                or exists (select 1 from identity.creditor_portal_site where tenant_id = ?)
            """;

    private final JdbcTemplate jdbc;

    JdbcTenantUsage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean inUse(UUID tenantId) {
        Boolean used = jdbc.queryForObject(SQL, Boolean.class, tenantId, tenantId, tenantId, tenantId, tenantId, tenantId);
        return used == null || used;
    }
}
