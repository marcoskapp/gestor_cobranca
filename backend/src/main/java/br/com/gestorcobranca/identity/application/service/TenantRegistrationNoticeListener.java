package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.domain.model.Role;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.model.UserStatus;
import br.com.gestorcobranca.identity.domain.repository.RoleRepository;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.shared.config.AsyncConfig;
import br.com.gestorcobranca.shared.events.TenantEventListener;
import br.com.gestorcobranca.shared.events.organization.TenantRegistrationCorrected;
import br.com.gestorcobranca.shared.security.Permission;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Aviso por e-mail à assessoria quando a plataforma corrige o cadastro dela (decisão 1802). Destinatários: usuários ativos
 * com {@code ORG_SETTINGS_MANAGE} (quem cuida das configurações da assessoria) e, quando o identificador de acesso muda
 * (só antes do primeiro uso), também quem com essa permissão ainda aguarda a ativação — é o identificador que vai digitar
 * para entrar. Usa o alerta de segurança do {@link IdentityMailer} (depois do commit; a falha nunca desfaz a correção).
 * O e-mail cita só os campos alterados e o identificador novo: os valores e o motivo ficam na auditoria da assessoria.
 * Idempotente por evento.
 */
@Component
class TenantRegistrationNoticeListener extends TenantEventListener {

    private static final Logger LOG = LoggerFactory.getLogger(TenantRegistrationNoticeListener.class);

    private final RoleRepository roles;
    private final UserRepository users;
    private final IdentityMailer mailer;
    private final MeterRegistry meterRegistry;

    TenantRegistrationNoticeListener(RoleRepository roles, UserRepository users, IdentityMailer mailer,
                                     MeterRegistry meterRegistry) {
        this.roles = roles;
        this.users = users;
        this.mailer = mailer;
        this.meterRegistry = meterRegistry;
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(TenantRegistrationCorrected event) {
        handleOnce(event, "identity.tenant-registration-notice", () -> notify(event));
    }

    private void notify(TenantRegistrationCorrected event) {
        Set<UUID> roleIds = roles.findAll().stream().filter(Role::isActive)
                .filter(r -> r.getPermissions().contains(Permission.ORG_SETTINGS_MANAGE))
                .map(Role::getId).collect(Collectors.toSet());
        boolean slugChanged = event.fields().contains(TenantRegistrationCorrected.SLUG);
        Set<UserStatus> statuses = slugChanged ? Set.of(UserStatus.ACTIVE, UserStatus.PENDING_ACTIVATION)
                : Set.of(UserStatus.ACTIVE);
        List<User> recipients = roleIds.isEmpty() ? List.of() : users.findByRoleIdsAndStatusIn(roleIds, statuses);
        String subject = slugChanged ? "Identificador de acesso da assessoria alterado pela plataforma"
                : "Cadastro da assessoria corrigido pela plataforma";
        String message = message(event);
        for (User user : recipients) {
            mailer.sendSecurityAlert(user.getEmail(), user.getName(), subject, message);
        }
        meterRegistry.counter("identity.tenant_registration_notices").increment(recipients.size());
        LOG.atInfo().addKeyValue("fields", String.join(",", event.fields()))
                .addKeyValue("recipients", recipients.size())
                .log("Aviso de correção do cadastro pela plataforma enviado à assessoria");
    }

    static String message(TenantRegistrationCorrected event) {
        List<String> labels = new ArrayList<>();
        for (String field : event.fields()) {
            labels.add(switch (field) {
                case TenantRegistrationCorrected.LEGAL_NAME -> "razão social";
                case TenantRegistrationCorrected.TRADE_NAME -> "nome fantasia";
                case TenantRegistrationCorrected.CNPJ -> "CNPJ";
                case TenantRegistrationCorrected.SLUG -> "identificador de acesso";
                default -> "cadastro";
            });
        }
        String listed = labels.size() == 1 ? labels.getFirst()
                : String.join(", ", labels.subList(0, labels.size() - 1)) + " e " + labels.getLast();
        StringBuilder text = new StringBuilder("A equipe da plataforma corrigiu o cadastro da sua assessoria: ")
                .append(listed).append('.');
        if (event.newSlug() != null) {
            text.append(" Para entrar no Gestor de Cobrança, use agora o identificador ").append(event.newSlug())
                    .append(" no campo Assessoria da tela de login.");
        }
        if (event.fields().contains(TenantRegistrationCorrected.TRADE_NAME)) {
            text.append(" O nome fantasia novo passa a aparecer nas próximas mensagens enviadas pela assessoria.");
        }
        return text.append(" Os valores e o motivo estão em Governança → Trilha de auditoria; o cadastro fica em "
                + "Organização → Configurações.").toString();
    }
}
