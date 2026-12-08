package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.application.IdentityProperties;
import br.com.gestorcobranca.identity.application.port.out.IdentityMailer;
import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.identity.domain.service.Totp;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.security.StaffStepUp;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Nova verificação do MFA do usuário interno na transação da ação (ADR 0019; SEG-20261207-10), no mesmo contrato da
 * pessoa do credor: o acerto grava o passo usado junto da ação (se a ação desfaz, o código pode ser repetido no mesmo
 * passo); o código inválido é gravado numa transação própria e soma ao bloqueio da conta (no limite, as sessões são
 * revogadas e a pessoa recebe o aviso de segurança); o código certo já usado é recusado sem contar. Sem MFA ativo, a
 * verificação é recusada mesmo que o perfil deixe de exigir MFA no login.
 */
@Service
class StaffStepUpService implements StaffStepUp {

    private final UserRepository users;
    private final StaffStepUpFailures failures;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final Clock clock;

    StaffStepUpService(UserRepository users, StaffStepUpFailures failures, CurrentActor currentActor,
                       AccessLogger accessLogger, Clock clock) {
        this.users = users;
        this.failures = failures;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant verify(String code, StepUpPurpose stepUpPurpose, String subjectRef) {
        Actor actor = currentActor.get();
        if (stepUpPurpose == null || stepUpPurpose.audience() != StepUpPurpose.Audience.STAFF || !actor.isUser()
                || actor.sessionId() == null) {
            throw new ScopeAccessDeniedException();
        }
        String purpose = stepUpPurpose.code();
        String subject = subjectRef == null ? "" : subjectRef;
        Instant now = Instant.now(clock);
        // leitura sem trava: a falha é gravada em outra transação, que trava a mesma linha; a trava só vem no acerto
        User user = users.findById(actor.id()).orElseThrow(ScopeAccessDeniedException::new);
        if (!user.isMfaEnabled() || user.getMfaSecret() == null) {
            accessLogger.log(AccessEvent.of(AccessEventType.MFA_FAILURE, actor,
                    Map.of("purpose", purpose, "stepUp", "true", "reason", "mfa_not_enabled")));
            throw new BusinessRuleException("staff_step_up.mfa_required",
                    "Ative o autenticador no seu perfil para fazer esta ação.");
        }
        OptionalLong step = user.canAuthenticate(now) && code != null && code.matches("\\d{6}")
                ? Totp.verify(user.getMfaSecret(), code, now) : OptionalLong.empty();
        if (step.isEmpty()) {
            boolean locked = failures.record(actor, purpose);
            throw new BusinessRuleException("staff_step_up.invalid", locked
                    ? "Conta bloqueada por tentativas inválidas. Entre de novo mais tarde."
                    : "Código do autenticador inválido. Digite o código atual do aplicativo.");
        }
        user = users.lockAndRefresh(user);
        // sob a trava, de novo: bloqueio, MFA ativo e o código contra o segredo recarregado — uma rajada paralela que
        // leu o usuário antes do bloqueio não ganha tentativas além dele (SEG-20261208-01); sem contar falha (a linha já
        // está travada nesta transação)
        OptionalLong confirmed = user.canAuthenticate(now) && user.isMfaEnabled() && user.getMfaSecret() != null
                ? Totp.verify(user.getMfaSecret(), code, now) : OptionalLong.empty();
        if (confirmed.isEmpty() || confirmed.getAsLong() != step.getAsLong()) {
            accessLogger.log(AccessEvent.of(AccessEventType.MFA_FAILURE, actor,
                    Map.of("purpose", purpose, "stepUp", "true", "reason", "state_changed", "subject", subject)));
            throw new BusinessRuleException("staff_step_up.invalid",
                    "Não foi possível confirmar o código. Entre de novo e tente outra vez.");
        }
        if (!user.acceptMfaStep(step.getAsLong())) {
            accessLogger.log(AccessEvent.of(AccessEventType.MFA_FAILURE, actor,
                    Map.of("purpose", purpose, "stepUp", "true", "reason", "code_reused", "subject", subject)));
            throw new BusinessRuleException("staff_step_up.invalid",
                    "Este código já foi usado. Espere o próximo código do aplicativo.");
        }
        users.save(user);
        accessLogger.log(AccessEvent.of(AccessEventType.MFA_SUCCESS, actor,
                Map.of("purpose", purpose, "stepUp", "true", "subject", subject)));
        return now;
    }

    /** Falhas da nova verificação em transação própria (sobrevivem ao rollback da ação). */
    @Component
    static class StaffStepUpFailures {

        private final UserRepository users;
        private final SessionManager sessions;
        private final IdentityProperties properties;
        private final IdentityMailer mailer;
        private final AccessLogger accessLogger;
        private final Clock clock;

        StaffStepUpFailures(UserRepository users, SessionManager sessions, IdentityProperties properties,
                            IdentityMailer mailer, AccessLogger accessLogger, Clock clock) {
            this.users = users;
            this.sessions = sessions;
            this.properties = properties;
            this.mailer = mailer;
            this.accessLogger = accessLogger;
            this.clock = clock;
        }

        /** @return true se a conta foi bloqueada (e as sessões revogadas) nesta falha */
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        boolean record(Actor actor, String purpose) {
            Instant now = Instant.now(clock);
            User user = users.findById(actor.id()).map(users::lockAndRefresh).orElse(null);
            if (user == null) {
                return false;
            }
            boolean locked = user.registerFailedLogin(now, properties.lockout().toPolicy());
            users.save(user);
            if (locked) {
                sessions.revokeAll(user.getId(), "step_up_lockout");
                mailer.sendSecurityAlert(user.getEmail(), user.getName(), "Conta bloqueada temporariamente",
                        "Sua conta foi bloqueada após códigos do autenticador inválidos numa confirmação. Se não foi "
                                + "você, contate o administrador.");
            }
            accessLogger.log(AccessEvent.of(locked ? AccessEventType.LOGIN_BLOCKED : AccessEventType.MFA_FAILURE, actor,
                    Map.of("purpose", purpose, "stepUp", "true", "reason", "invalid_code")));
            return locked;
        }
    }
}
