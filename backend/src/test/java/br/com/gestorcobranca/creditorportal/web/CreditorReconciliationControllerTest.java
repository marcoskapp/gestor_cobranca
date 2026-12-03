package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.FileContent;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.ReconciliationFile;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Arquivo de baixas e downloads do demonstrativo na web do portal do credor (RS-135, RS-136, RS-140; SEG-20261202-14):
 * cabeçalhos do anexo, 429 do limitador (6ª no minuto) e da vaga de geração (uma por pessoa, duas por instância), vaga
 * devolvida mesmo quando a geração falha, e o limitador no download dos arquivos do demonstrativo.
 */
class CreditorReconciliationControllerTest {

    private final UUID person = UUID.randomUUID();
    private final CreditorStatementUseCases statements = mock(CreditorStatementUseCases.class);
    private final MutableClock clock = new MutableClock();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private CurrentActor currentActor;
    private CreditorReadLimiter limiter;
    private CreditorExportGate gate;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        clock.set(Instant.parse("2026-12-02T12:00:10Z"));
        currentActor = mock(CurrentActor.class);
        when(currentActor.actorId()).thenReturn(person);
        when(currentActor.get()).thenReturn(Actor.creditor(UUID.randomUUID(), person, UUID.randomUUID(),
                UUID.randomUUID(), Set.of(Permission.CREDITOR_RECONCILIATION_EXPORT)));
        limiter = new CreditorReadLimiter(currentActor, mock(AccessLogger.class), registry, clock);
        gate = new CreditorExportGate(2, currentActor, registry);
        mvc = MockMvcBuilders.standaloneSetup(new CreditorReconciliationController(statements, limiter, gate),
                new CreditorStatementController(statements, limiter)).build();
    }

    private static ReconciliationFile file() {
        byte[] bytes = "id_movimento;tipo_movimento\r\n".getBytes(StandardCharsets.UTF_8);
        return new ReconciliationFile(new FileContent("conciliacao-2026-11-01-a-2026-11-30.csv",
                "text/csv;charset=UTF-8", bytes.length, "a".repeat(64), new ByteArrayInputStream(bytes)), 1);
    }

    @Test
    void attachmentCarriesTheIntegrityAndLayoutHeadersAndTheSixthInTheMinuteIsRefused() throws Exception {
        when(statements.reconciliationFile(any(), any())).thenAnswer(i -> file());
        for (int i = 0; i < CreditorReadLimiter.EXPORT_LIMIT_PER_MINUTE; i++) {
            mvc.perform(get("/api/creditor/v1/reconciliation-file").param("from", "2026-11-01").param("to", "2026-11-30"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Disposition",
                            org.hamcrest.Matchers.containsString("attachment")))
                    .andExpect(header().string("Content-Disposition",
                            org.hamcrest.Matchers.containsString("conciliacao-2026-11-01-a-2026-11-30.csv")))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("X-Content-SHA256", "a".repeat(64)))
                    .andExpect(header().string("X-Layout-Version", "1"));
        }
        mvc.perform(get("/api/creditor/v1/reconciliation-file").param("from", "2026-11-01").param("to", "2026-11-30"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "50"));
        assertThat(registry.counter("creditor_portal.reads.rejected", "operation", "reconciliation_export", "reason",
                "rate_limited").count()).isEqualTo(1);
    }

    @Test
    void theSlotIsReturnedEvenWhenGenerationFails() throws Exception {
        when(statements.reconciliationFile(any(), any())).thenThrow(new IllegalStateException("falhou"))
                .thenAnswer(i -> file());
        assertThatThrownBy(() -> mvc.perform(get("/api/creditor/v1/reconciliation-file")
                .param("from", "2026-11-01").param("to", "2026-11-30"))).hasRootCauseInstanceOf(IllegalStateException.class);
        mvc.perform(get("/api/creditor/v1/reconciliation-file").param("from", "2026-11-01").param("to", "2026-11-30"))
                .andExpect(status().isOk());
    }

    @Test
    void oneGenerationPerPersonAndTwoPerInstance() {
        gate.acquire(new MockHttpServletResponse());
        MockHttpServletResponse busy = new MockHttpServletResponse();
        assertThatThrownBy(() -> gate.acquire(busy)).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("429");
        assertThat(busy.getHeader("Retry-After")).isEqualTo("30");
        gate.release();
        gate.acquire(new MockHttpServletResponse());

        // duas vagas por instância: a terceira pessoa espera
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        when(currentActor.actorId()).thenReturn(second);
        gate.acquire(new MockHttpServletResponse());
        when(currentActor.actorId()).thenReturn(third);
        assertThatThrownBy(() -> gate.acquire(new MockHttpServletResponse())).isInstanceOf(ResponseStatusException.class);
        assertThat(registry.counter("creditor_portal.reads.rejected", "operation", "reconciliation_export", "reason",
                "busy").count()).isEqualTo(2);
    }

    @Test
    void statementFileDownloadIsRateLimited() throws Exception {
        UUID statement = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        when(statements.download(any(), any())).thenAnswer(i -> file().file());
        for (int i = 0; i < CreditorReadLimiter.DOWNLOAD_LIMIT_PER_MINUTE; i++) {
            mvc.perform(get("/api/creditor/v1/statements/{id}/files/{fileId}/content", statement, fileId))
                    .andExpect(status().isOk()).andExpect(header().string("X-Content-SHA256", "a".repeat(64)));
        }
        mvc.perform(get("/api/creditor/v1/statements/{id}/files/{fileId}/content", statement, fileId))
                .andExpect(status().isTooManyRequests());
    }
}
