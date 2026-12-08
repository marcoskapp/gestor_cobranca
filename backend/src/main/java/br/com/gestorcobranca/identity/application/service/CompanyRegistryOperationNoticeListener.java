package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.domain.model.Role;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.RoleRepository;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.shared.config.AsyncConfig;
import br.com.gestorcobranca.shared.events.TenantEventListener;
import br.com.gestorcobranca.shared.events.companyregistry.CompanyRegistryOperationRequested;
import br.com.gestorcobranca.shared.security.Permission;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Aviso por e-mail aos outros administradores da plataforma quando alguém pede uma operação na base do CNPJ
 * (SEG-20261207-10, ADR 0019): quem não pediu fica sabendo e pode conferir na auditoria. Destinatários: usuários ativos
 * do tenant da plataforma com {@code PLATFORM_COMPANY_REGISTRY_MANAGE}, menos quem pediu. Usa o alerta de segurança do
 * {@link IdentityMailer} (depois do commit; a falha nunca desfaz o pedido). O e-mail não traz a justificativa.
 * Idempotente por evento.
 */
@Component
class CompanyRegistryOperationNoticeListener extends TenantEventListener {

    private static final Logger LOG = LoggerFactory.getLogger(CompanyRegistryOperationNoticeListener.class);

    private final RoleRepository roles;
    private final UserRepository users;
    private final IdentityMailer mailer;
    private final MeterRegistry meterRegistry;

    CompanyRegistryOperationNoticeListener(RoleRepository roles, UserRepository users, IdentityMailer mailer,
                                           MeterRegistry meterRegistry) {
        this.roles = roles;
        this.users = users;
        this.mailer = mailer;
        this.meterRegistry = meterRegistry;
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(CompanyRegistryOperationRequested event) {
        handleOnce(event, "identity.company-registry-operation-notice", () -> deliver(event));
    }

    /** Envia o aviso (sem a idempotência do evento, que fica em {@link #on}). */
    void deliver(CompanyRegistryOperationRequested event) {
        Set<UUID> roleIds = roles.findAll().stream().filter(Role::isActive)
                .filter(r -> r.getPermissions().contains(Permission.PLATFORM_COMPANY_REGISTRY_MANAGE))
                .map(Role::getId).collect(Collectors.toSet());
        List<User> recipients = roleIds.isEmpty() ? List.of() : users.findActiveByRoleIds(roleIds).stream()
                .filter(u -> !u.getId().equals(event.requestedBy())).toList();
        String subject = subject(event.action());
        String message = message(event);
        for (User user : recipients) {
            mailer.sendSecurityAlert(user.getEmail(), user.getName(), subject, message);
        }
        meterRegistry.counter("identity.company_registry_operation_notices",
                "action", event.action().toLowerCase(java.util.Locale.ROOT)).increment(recipients.size());
        if (recipients.isEmpty()) {
            // ninguém mais foi avisado: o controle compensatório de quem age sozinho não vale (SEG-20261208-02)
            LOG.atWarn().addKeyValue("event", "companyregistry.operation.unwitnessed")
                    .addKeyValue("action", event.action()).addKeyValue("requestId", event.requestId())
                    .addKeyValue("securityAlert", true)
                    .log("Pedido na base do CNPJ sem outro administrador da plataforma para avisar");
            return;
        }
        LOG.atInfo().addKeyValue("action", event.action()).addKeyValue("requestId", event.requestId())
                .addKeyValue("recipients", recipients.size())
                .log("Aviso de pedido na base do CNPJ enviado aos administradores da plataforma");
    }

    static String subject(String action) {
        return switch (action) {
            case "RELEASE" -> "Pedido para liberar um mês recusado da base do CNPJ";
            case "ROLLBACK" -> "Pedido para voltar a base do CNPJ ao mês anterior";
            default -> "Pedido para tentar de novo a carga da base do CNPJ";
        };
    }

    static String message(CompanyRegistryOperationRequested event) {
        String what = switch (event.action()) {
            case "RELEASE" -> "liberar o mês " + month(event.referenceMonth()) + ", que a conferência automática recusou";
            case "ROLLBACK" -> "voltar a base ao mês anterior, descartando o mês " + month(event.referenceMonth());
            default -> "tentar de novo a carga do mês " + month(event.referenceMonth());
        };
        return "Uma pessoa da equipe da plataforma pediu para " + what + ". A carga aplica o pedido em até 1 minuto e "
                + "não há como cancelá-lo: confira o resultado na tela Base do CNPJ. Quem pediu e a justificativa estão "
                + "na auditoria da plataforma. Se você não reconhece este pedido, avise a segurança imediatamente.";
    }

    private static String month(String referenceMonth) {
        if (referenceMonth == null || referenceMonth.length() != 7) {
            return "";
        }
        return referenceMonth.substring(5) + "/" + referenceMonth.substring(0, 4);
    }
}
