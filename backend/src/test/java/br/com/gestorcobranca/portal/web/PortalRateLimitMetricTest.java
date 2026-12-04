package br.com.gestorcobranca.portal.web;

import br.com.gestorcobranca.portal.application.port.in.PortalAccessUseCases;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.web.OriginPolicy;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code portal.access.rate_limited} é contrato com o alarme {@code debtor-rate-limited} (decisão 1715,
 * infra/terraform/modules/observability/alarms_debtor_portal.tf): só a tag {@code route} (portal ou refresh), nunca
 * IP ou slug (RS-93); o alarme soma as rotas. Mudou aqui → mude o alarme e o seu teste na mesma mudança.
 */
class PortalRateLimitMetricTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PortalAccessUseCases access = mock(PortalAccessUseCases.class);
    private final PortalRateLimiter limiter = mock(PortalRateLimiter.class);
    private final PortalAccessController controller = new PortalAccessController(access, limiter,
            mock(PortalRefreshCookie.class), mock(OriginPolicy.class), mock(AccessLogger.class), registry);

    @Test
    void refusedRequestsAreCountedByRouteOnly() {
        when(limiter.tryAcquire(anyString())).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");

        assertThatThrownBy(() -> controller.site("portal-ficticio", request))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> controller.resume("portal-ficticio", null, request))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));

        List<List<String>> keys = registry.find("portal.access.rate_limited").meters().stream()
                .map(m -> m.getId().getTags().stream().map(Tag::getKey).toList())
                .distinct().toList();
        assertThat(keys).containsExactly(List.of("route"));
        assertThat(registry.get("portal.access.rate_limited").tag("route", "portal").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("portal.access.rate_limited").tag("route", "refresh").counter().count()).isEqualTo(1.0);
        verifyNoInteractions(access);
    }
}
