package br.com.gestorcobranca.portal.domain.model;

import br.com.gestorcobranca.portal.domain.model.PortalSession.RefreshOutcome;
import br.com.gestorcobranca.portal.domain.service.AccessSecrets;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Renovação da sessão do portal pelo cookie (decisão 1683): rotação, reuso, sessão inutilizável e encerramento. */
class PortalSessionRefreshTest {

    private static final Instant T0 = Instant.parse("2026-11-30T12:00:00Z");
    private static final Duration IDLE = Duration.ofMinutes(15);
    private static final Duration ABSOLUTE = Duration.ofMinutes(60);
    private static final String A = AccessSecrets.sha256("a");
    private static final String B = AccessSecrets.sha256("b");
    private static final String C = AccessSecrets.sha256("c");

    private static PortalSession session() {
        PortalSession s = new PortalSession(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), AccessMethod.OTP, T0,
                ABSOLUTE, "10.0.0.1", "agente");
        s.issueRefresh(A);
        return s;
    }

    @Test
    void currentTokenRotatesAndCountsAsUseWithoutExtendingTheAbsoluteDeadline() {
        PortalSession s = session();
        Instant later = T0.plus(Duration.ofMinutes(10));

        assertThat(s.rotateRefresh(A, B, later, IDLE)).isEqualTo(RefreshOutcome.ROTATED);

        assertThat(s.getLastSeenAt()).isEqualTo(later);
        assertThat(s.getRefreshedAt()).isEqualTo(later);
        assertThat(s.getExpiresAt()).isEqualTo(T0.plus(ABSOLUTE));
        // o token novo é o atual; o que acabou de ser usado passa a ser o anterior
        assertThat(s.rotateRefresh(B, C, later.plusSeconds(1), IDLE)).isEqualTo(RefreshOutcome.ROTATED);
    }

    @Test
    void previousTokenPresentedAgainIsReuseAndOlderTokensAreUnknown() {
        PortalSession s = session();
        s.rotateRefresh(A, B, T0.plusSeconds(60), IDLE);

        assertThat(s.rotateRefresh(A, C, T0.plusSeconds(61), IDLE)).isEqualTo(RefreshOutcome.REUSED);
        // reuso não gira nada: o atual continua valendo até quem chamou revogar a sessão
        assertThat(s.hasRefresh()).isTrue();

        s.rotateRefresh(B, C, T0.plusSeconds(62), IDLE);
        // dois giros atrás: não é mais o anterior (registrado como limitação, SEG-20261130-03)
        assertThat(s.rotateRefresh(A, AccessSecrets.sha256("d"), T0.plusSeconds(63), IDLE)).isEqualTo(RefreshOutcome.UNKNOWN);
        assertThat(s.rotateRefresh(null, AccessSecrets.sha256("d"), T0.plusSeconds(63), IDLE)).isEqualTo(RefreshOutcome.UNKNOWN);
    }

    @Test
    void idleOrPastTheAbsoluteDeadlineIsUnusable() {
        PortalSession idle = session();
        assertThat(idle.rotateRefresh(A, B, T0.plus(IDLE), IDLE)).isEqualTo(RefreshOutcome.UNUSABLE);

        PortalSession old = session();
        Instant step = T0;
        for (int i = 0; i < 5; i++) {
            step = step.plus(Duration.ofMinutes(12));
            String next = AccessSecrets.sha256("t" + i);
            assertThat(old.rotateRefresh(i == 0 ? A : AccessSecrets.sha256("t" + (i - 1)), next, step, IDLE))
                    .isEqualTo(i < 4 ? RefreshOutcome.ROTATED : RefreshOutcome.UNUSABLE);
        }
    }

    @Test
    void endingTheSessionErasesBothHashesSoTheCookieBecomesUnknown() {
        PortalSession s = session();
        s.rotateRefresh(A, B, T0.plusSeconds(60), IDLE);

        assertThat(s.end(SessionStatus.ENDED, "logout", T0.plusSeconds(120))).isTrue();

        assertThat(s.hasRefresh()).isFalse();
        assertThat(s.rotateRefresh(B, C, T0.plusSeconds(121), IDLE)).isEqualTo(RefreshOutcome.UNKNOWN);
        assertThat(s.rotateRefresh(A, C, T0.plusSeconds(121), IDLE)).isEqualTo(RefreshOutcome.UNKNOWN);
    }

    @Test
    void theFirstTokenIsIssuedOnlyOnceAndOnlyOnAnActiveSession() {
        PortalSession s = session();
        assertThatThrownBy(() -> s.issueRefresh(B)).isInstanceOf(BusinessRuleException.class);

        PortalSession ended = new PortalSession(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), AccessMethod.LINK,
                T0, ABSOLUTE, null, null);
        ended.end(SessionStatus.REVOKED, "management", T0);
        assertThatThrownBy(() -> ended.issueRefresh(A)).isInstanceOf(BusinessRuleException.class);
    }
}
