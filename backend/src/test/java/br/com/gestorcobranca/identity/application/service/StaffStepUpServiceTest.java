package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.repository.UserRepository;
import br.com.gestorcobranca.identity.domain.service.TotpTestCodes;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Nova verificação do MFA da equipe: o estado é conferido de novo sob a trava da linha (SEG-20261208-01). */
class StaffStepUpServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T13:00:00Z");
    private static final String SECRET = "JBSWY3DPEHPK3PXP";

    private final UserRepository users = mock(UserRepository.class);
    private final StaffStepUpService.StaffStepUpFailures failures = mock(StaffStepUpService.StaffStepUpFailures.class);
    private final CurrentActor currentActor = mock(CurrentActor.class);
    private final Actor actor = new Actor(Actor.ActorType.USER, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "Equipe", Set.of(), null);
    private final StaffStepUpService service = new StaffStepUpService(users, failures, currentActor,
            mock(AccessLogger.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private static User withMfa(boolean canAuthenticate) {
        User user = mock(User.class);
        when(user.isMfaEnabled()).thenReturn(true);
        when(user.getMfaSecret()).thenReturn(SECRET);
        when(user.canAuthenticate(any())).thenReturn(canAuthenticate);
        when(user.acceptMfaStep(anyLong())).thenReturn(true);
        return user;
    }

    @Test
    void aLockThatLandsBetweenTheReadAndTheRowLockRefusesEvenTheRightCode() {
        User read = withMfa(true);
        User refreshed = withMfa(false); // bloqueada por outra requisição entre a leitura e a trava
        when(currentActor.get()).thenReturn(actor);
        when(users.findById(actor.id())).thenReturn(Optional.of(read));
        when(users.lockAndRefresh(read)).thenReturn(refreshed);

        assertThatThrownBy(() -> service.verify(TotpTestCodes.current(SECRET, NOW),
                StepUpPurpose.COMPANY_REGISTRY_RELEASE, "RELEASE:2026-11:x"))
                .isInstanceOf(BusinessRuleException.class);
        verify(refreshed, never()).acceptMfaStep(anyLong());
        verify(users, never()).save(any());
        verify(failures, never()).record(any(), anyString());
    }
}
