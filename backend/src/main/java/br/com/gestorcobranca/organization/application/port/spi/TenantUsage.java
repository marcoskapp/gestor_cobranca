package br.com.gestorcobranca.organization.application.port.spi;

/**
 * Uso da assessoria pelas pessoas, implementado pelo identity (dono dos usuários, sessões e do portal do credor).
 * Chamado <strong>no tenant da assessoria</strong> (RLS), dentro da transação do caso de uso.
 * <p>
 * Em uso = alguém já entrou ou pode entrar com o identificador atual: há sessão (interna ou do portal do credor), usuário
 * que não esteja só aguardando a ativação, pessoa ou liberação do portal do credor, ou endereço do credor configurado.
 * Sem uso, trocar o identificador não quebra acesso, link ou favorito de ninguém (o link de ativação não o contém).
 */
public interface TenantUsage {

    /** @param tenantId a assessoria (a mesma do tenant corrente; filtrada também na consulta, além do RLS) */
    boolean inUse(java.util.UUID tenantId);
}
