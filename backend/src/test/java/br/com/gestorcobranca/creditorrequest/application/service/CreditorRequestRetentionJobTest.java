package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases;
import br.com.gestorcobranca.compliance.application.port.in.RetentionUseCases.AppliedRetention;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries.ExpiredRequest;
import br.com.gestorcobranca.shared.tenancy.TenantDirectory;
import br.com.gestorcobranca.shared.tenancy.TenantExecution;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A falha de um pedido não prende a retenção dos seguintes (SEG-20261211-05). */
class CreditorRequestRetentionJobTest {

    private static final Instant NOW = Instant.parse("2032-01-10T12:00:00Z");

    @Test
    @SuppressWarnings("unchecked")
    void aFailingRequestIsCountedAndTheNextOnesAreStillErased() {
        UUID tenant = UUID.randomUUID();
        TenantExecution execution = mock(TenantExecution.class);
        when(execution.callInTenant(eq(tenant), anyString(), any(Supplier.class)))
                .thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(2)).get());
        RetentionUseCases retention = mock(RetentionUseCases.class);
        when(retention.retentionFor(CreditorRequestRetentionDefaults.CATEGORY)).thenReturn(Optional.of(
                new AppliedRetention(CreditorRequestRetentionDefaults.CATEGORY, 1825, "DAYS",
                        AppliedRetention.SYSTEM_DEFAULT)));
        UUID broken = UUID.randomUUID();
        UUID fine = UUID.randomUUID();
        CreditorRequestQueries queries = mock(CreditorRequestQueries.class);
        when(queries.expiredRequests(any(), isNull(), anyInt())).thenReturn(List.of(
                new ExpiredRequest(broken, NOW.minusSeconds(10)), new ExpiredRequest(fine, NOW.minusSeconds(5))));
        CreditorRequestReactions reactions = mock(CreditorRequestReactions.class);
        when(reactions.retentionExpired(eq(broken), any())).thenThrow(new IllegalStateException("falha"));
        when(reactions.retentionExpired(eq(fine), any())).thenReturn(true);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        CreditorRequestRetentionJob job = new CreditorRequestRetentionJob(mock(TenantDirectory.class), execution,
                retention, queries, reactions, new CreditorRequestMetrics(registry), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(job.run(tenant, NOW)).isEqualTo(1);

        verify(reactions).retentionExpired(eq(fine), any());
        assertThat(registry.counter("creditor_request.jobs.failures", "job", CreditorRequestRetentionJob.JOB)
                .count()).isEqualTo(1.0);
        assertThat(registry.counter("creditor_requests.retention.erased").count()).isEqualTo(1.0);
    }
}
