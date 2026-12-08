package br.com.gestorcobranca.companyregistry.infrastructure.job;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import net.javacrumbs.shedlock.core.ExtensibleLockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** O método agendado entrega o trabalho ao executor próprio e volta na hora (AQ-02; decisão 1831). */
class CompanyRegistryRefreshJobTest {

    @Test
    void schedulerThreadReturnsImmediatelyAndOnlyOneRunPerInstance() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        RegistryRefreshService service = mock(RegistryRefreshService.class);
        when(service.runOnce(any(), any())).thenAnswer(invocation -> {
            running.countDown();
            release.await(10, TimeUnit.SECONDS);
            return RegistryRefreshService.Outcome.UP_TO_DATE;
        });
        ExtensibleLockProvider lockProvider = mock(ExtensibleLockProvider.class);
        SimpleLock lock = mock(SimpleLock.class);
        when(lockProvider.lock(any())).thenReturn(Optional.of(lock));
        CompanyRegistryRefreshJob job = new CompanyRegistryRefreshJob(service, requests(false), new CompanyRegistryProperties(null, null,
                null, null), Clock.systemUTC(), lockProvider, new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        try {
            long started = System.nanoTime();
            job.dispatch();
            assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).isLessThan(500);
            assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
            // em andamento nesta instância: a próxima conferência não empilha outra execução
            assertThat(job.submit()).isFalse();
        } finally {
            release.countDown();
            job.shutdown();
        }
    }

    @Test
    void neverRunsPastTheFreeWindowBeforeTheNightlyJobs() {
        CompanyRegistryProperties.Refresh refresh = new CompanyRegistryProperties.Refresh(true, null, null, null, null);
        // 20:30 em Brasília (23:30 UTC): para às 00:05, não às 03:30
        java.time.Instant start = java.time.Instant.parse("2026-12-04T23:30:00Z");
        assertThat(CompanyRegistryRefreshJob.deadline(start, refresh)).isEqualTo(java.time.Instant.parse("2026-12-05T03:05:00Z"));
        // sandbox às 14:00: vale o prazo de 7 h (antes da janela)
        java.time.Instant afternoon = java.time.Instant.parse("2026-12-04T17:00:00Z");
        assertThat(CompanyRegistryRefreshJob.deadline(afternoon, refresh)).isEqualTo(afternoon.plusSeconds(7 * 3600));
    }

    @Test
    void requestOutsideTheWindowRunsLightAndInsideRunsFull() throws Exception {
        CompanyRegistryProperties.Refresh refresh = new CompanyRegistryProperties.Refresh(true, null, null, null, null);
        // 14:00, 20:29, 20:30, 23:59, 00:04 e 00:05 em Brasília
        assertThat(CompanyRegistryRefreshJob.modeAt(Instant.parse("2026-12-04T17:00:00Z"), refresh))
                .isEqualTo(RegistryRefreshService.Mode.LIGHT);
        assertThat(CompanyRegistryRefreshJob.modeAt(Instant.parse("2026-12-04T23:29:00Z"), refresh))
                .isEqualTo(RegistryRefreshService.Mode.LIGHT);
        assertThat(CompanyRegistryRefreshJob.modeAt(Instant.parse("2026-12-04T23:30:00Z"), refresh))
                .isEqualTo(RegistryRefreshService.Mode.FULL);
        assertThat(CompanyRegistryRefreshJob.modeAt(Instant.parse("2026-12-05T02:59:00Z"), refresh))
                .isEqualTo(RegistryRefreshService.Mode.FULL);
        assertThat(CompanyRegistryRefreshJob.modeAt(Instant.parse("2026-12-05T03:04:00Z"), refresh))
                .isEqualTo(RegistryRefreshService.Mode.FULL);
        assertThat(CompanyRegistryRefreshJob.modeAt(Instant.parse("2026-12-05T03:05:00Z"), refresh))
                .isEqualTo(RegistryRefreshService.Mode.LIGHT);

        RegistryRefreshService service = mock(RegistryRefreshService.class);
        CountDownLatch ran = new CountDownLatch(1);
        when(service.runOnce(any(), any())).thenAnswer(invocation -> {
            ran.countDown();
            return RegistryRefreshService.Outcome.PAUSED;
        });
        ExtensibleLockProvider lockProvider = mock(ExtensibleLockProvider.class);
        when(lockProvider.lock(any())).thenReturn(Optional.of(mock(SimpleLock.class)));
        Clock afternoon = Clock.fixed(Instant.parse("2026-12-04T17:00:00Z"), java.time.ZoneOffset.UTC);
        CompanyRegistryRefreshJob idle = new CompanyRegistryRefreshJob(service, requests(false),
                new CompanyRegistryProperties(null, null, null, null), afternoon, lockProvider,
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        CompanyRegistryRefreshJob job = new CompanyRegistryRefreshJob(service, requests(true),
                new CompanyRegistryProperties(null, null, null, null), afternoon, lockProvider,
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        try {
            idle.pollRequests();
            job.pollRequests();
            assertThat(ran.await(5, TimeUnit.SECONDS)).isTrue();
            verify(service, timeout(5_000).times(1)).runOnce(any(), eq(RegistryRefreshService.Mode.LIGHT));
            verify(service, never()).runOnce(any(), eq(RegistryRefreshService.Mode.FULL));
        } finally {
            idle.shutdown();
            job.shutdown();
        }
    }

    private static OperationRequests requests(boolean pending) {
        OperationRequests requests = mock(OperationRequests.class);
        when(requests.hasPending()).thenReturn(pending);
        return requests;
    }

    @Test
    void jobIsRegisteredOnlyWithRefreshAndSchedulingEnabled() {
        org.springframework.boot.test.context.runner.ApplicationContextRunner runner =
                new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                        .withUserConfiguration(CompanyRegistryRefreshJob.class)
                        .withBean(RegistryRefreshService.class, () -> mock(RegistryRefreshService.class))
                        .withBean(OperationRequests.class, () -> mock(OperationRequests.class))
                        .withBean(CompanyRegistryProperties.class, () -> new CompanyRegistryProperties(null, null, null, null))
                        .withBean(Clock.class, Clock::systemUTC)
                        .withBean(io.micrometer.core.instrument.MeterRegistry.class,
                                io.micrometer.core.instrument.simple.SimpleMeterRegistry::new)
                        .withBean(net.javacrumbs.shedlock.core.LockProvider.class, () -> mock(ExtensibleLockProvider.class));
        runner.withPropertyValues("app.companyregistry.refresh.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(CompanyRegistryRefreshJob.class));
        runner.withPropertyValues("app.companyregistry.refresh.enabled=true", "app.scheduling.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(CompanyRegistryRefreshJob.class));
        runner.run(context -> assertThat(context).doesNotHaveBean(CompanyRegistryRefreshJob.class));
    }

    @Test
    void failureOutsideTheStepsIsCountedForTheAlarm() throws Exception {
        RegistryRefreshService service = mock(RegistryRefreshService.class);
        when(service.runOnce(any(), any())).thenThrow(new br.com.gestorcobranca.companyregistry.application.port.out
                .ReferenceDatabase.DatabaseException(br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure
                .DATABASE_ERROR, "28P01", null));
        ExtensibleLockProvider lockProvider = mock(ExtensibleLockProvider.class);
        when(lockProvider.lock(any())).thenReturn(Optional.of(mock(SimpleLock.class)));
        io.micrometer.core.instrument.simple.SimpleMeterRegistry meters = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        CompanyRegistryRefreshJob job = new CompanyRegistryRefreshJob(service, requests(false), new CompanyRegistryProperties(null, null,
                null, null), Clock.systemUTC(), lockProvider, meters);
        try {
            job.dispatch();
            for (int i = 0; i < 50 && meters.find("companyregistry.refresh.failures").counter() == null; i++) {
                Thread.sleep(20);
            }
            assertThat(meters.counter("companyregistry.refresh.failures", "step", "run", "code", "DATABASE_ERROR").count())
                    .isEqualTo(1);
        } finally {
            job.shutdown();
        }
    }
}
