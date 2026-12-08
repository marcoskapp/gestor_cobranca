package br.com.gestorcobranca.companyregistry.infrastructure.job;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties;
import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceDatabase;
import br.com.gestorcobranca.companyregistry.application.service.RegistryRefreshService;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import io.micrometer.core.instrument.MeterRegistry;
import br.com.gestorcobranca.shared.config.TimeConfig;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.ExtensibleLockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.support.KeepAliveLockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.AllNestedConditions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Agenda o job mensal da base do CNPJ ({@code companyregistry.md} §6; decisão 1831). O método {@code @Scheduled} só
 * entrega o trabalho a um executor próprio de uma thread e volta na hora — a thread do agendador é compartilhada por
 * todos os jobs (AQ-02). O executor roda sob trava ShedLock programática com {@code lockAtMostFor} curto e renovação
 * automática: se a instância cair, outra retoma em minutos, do passo gravado em {@code snapshot}.
 *
 * <p>Pedido da plataforma (liberar, voltar, tentar de novo; {@code companyregistry.md} §7): a cada minuto a instância
 * confere, pelo papel da aplicação, se há pedido pendente e, havendo, entrega uma execução. Dentro da janela livre ela
 * é completa; fora dela é leve (só aplica o pedido da plataforma, sem consultar a Receita; decisão 1968), e os passos
 * pesados ficam para a próxima janela.
 */
@Component
@Conditional(CompanyRegistryRefreshJob.Enabled.class)
class CompanyRegistryRefreshJob {

    /**
     * Ligado com o job da base ({@code app.companyregistry.refresh.enabled=true}) e o agendamento da aplicação
     * ({@code app.scheduling.enabled}, ligado por padrão, que cria o {@link LockProvider}). Condição por propriedades, e
     * não pela existência do bean: num componente escaneado a ordem de registro tornaria a checagem do bean incerta.
     */
    static final class Enabled extends AllNestedConditions {
        Enabled() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnProperty(prefix = "app.companyregistry.refresh", name = "enabled", havingValue = "true")
        static final class RefreshEnabled {
        }

        @ConditionalOnProperty(prefix = "app.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
        static final class SchedulingEnabled {
        }
    }

    static final String LOCK_NAME = "companyregistry.refresh";
    static final Duration LOCK_AT_MOST = Duration.ofMinutes(15);

    private static final Logger LOG = LoggerFactory.getLogger(CompanyRegistryRefreshJob.class);

    private final RegistryRefreshService service;
    private final OperationRequests requests;
    private final CompanyRegistryProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final LockingTaskExecutor locking;
    private final ExecutorService worker;
    private final ScheduledExecutorService keepAlive;
    private Future<?> running;

    CompanyRegistryRefreshJob(RegistryRefreshService service, OperationRequests requests,
                              CompanyRegistryProperties properties, Clock clock, LockProvider lockProvider,
                              MeterRegistry meterRegistry) {
        this.service = service;
        this.requests = requests;
        this.meterRegistry = meterRegistry;
        this.properties = properties;
        this.clock = clock;
        this.keepAlive = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "companyregistry-lock-keepalive"));
        if (!(lockProvider instanceof ExtensibleLockProvider extensible)) {
            throw new IllegalStateException("o job da base do CNPJ exige trava renovável (JdbcTemplateLockProvider)");
        }
        this.locking = new DefaultLockingTaskExecutor(new KeepAliveLockProvider(extensible, keepAlive));
        this.worker = Executors.newSingleThreadExecutor(r -> daemon(r, "companyregistry-refresh"));
    }

    @Scheduled(cron = "${app.companyregistry.refresh.cron:0 30 20 * * *}", zone = TimeConfig.BUSINESS_ZONE_ID)
    void dispatch() {
        submit(RegistryRefreshService.Mode.FULL);
    }

    /**
     * Conferência de pedido da plataforma pendente (decisão 1970). Só lê; quem aplica é a execução, sob a trava. Falha
     * de leitura fica no log técnico e a próxima conferência tenta de novo.
     */
    @Scheduled(fixedDelayString = "${app.companyregistry.refresh.request-poll:PT1M}",
            initialDelayString = "${app.companyregistry.refresh.request-poll:PT1M}")
    void pollRequests() {
        boolean pending;
        try {
            pending = requests.hasPending();
        } catch (RuntimeException e) {
            LOG.atWarn().addKeyValue("event", "companyregistry.operation.poll_failed")
                    .addKeyValue("exception", e.getClass().getSimpleName())
                    .log("Base do CNPJ: conferência de pedido da plataforma falhou; tenta de novo no próximo minuto");
            return;
        }
        if (pending) {
            submit(modeAt(clock.instant(), properties.refresh()));
        }
    }

    /** Entrega uma execução completa ao executor próprio, se não houver uma em andamento nesta instância. */
    boolean submit() {
        return submit(RegistryRefreshService.Mode.FULL);
    }

    synchronized boolean submit(RegistryRefreshService.Mode mode) {
        if (running != null && !running.isDone()) {
            return false;
        }
        running = worker.submit(() -> runLocked(mode));
        return true;
    }

    private void runLocked(RegistryRefreshService.Mode requested) {
        RegistryRefreshService.Mode mode = requested;
        runLockedOnce(mode);
        // a execução leve pode ter atravessado o início da janela (a conferência das 20:30 achou esta em andamento):
        // completa a noite em seguida
        if (mode == RegistryRefreshService.Mode.LIGHT
                && modeAt(clock.instant(), properties.refresh()) == RegistryRefreshService.Mode.FULL) {
            runLockedOnce(RegistryRefreshService.Mode.FULL);
        }
    }

    private void runLockedOnce(RegistryRefreshService.Mode mode) {
        Instant deadline = deadline(clock.instant(), properties.refresh());
        try {
            LockingTaskExecutor.TaskResult<RegistryRefreshService.Outcome> result = locking.executeWithLock(
                    () -> service.runOnce(deadline, mode),
                    new LockConfiguration(clock.instant(), LOCK_NAME, LOCK_AT_MOST, Duration.ofMinutes(1)));
            LOG.atInfo().addKeyValue("event", "companyregistry.refresh.run")
                    .addKeyValue("mode", mode.name())
                    .addKeyValue("executed", result.wasExecuted())
                    .addKeyValue("outcome", result.wasExecuted() ? String.valueOf(result.getResult()) : "LOCKED")
                    .log("Base do CNPJ: execução do job encerrada");
        } catch (Throwable e) {
            // falha fora dos passos (credencial do loader, papel ausente, banco fora): conta no mesmo alarme dos passos
            String code = e instanceof ReferenceDatabase.DatabaseException db ? db.failure().name()
                    : RefreshFailure.UNEXPECTED.name();
            meterRegistry.counter("companyregistry.refresh.failures", "step", "run", "code", code).increment();
            LOG.atError().addKeyValue("event", "companyregistry.refresh.failed").addKeyValue("step", "run")
                    .addKeyValue("code", code)
                    .addKeyValue("sqlState", e instanceof ReferenceDatabase.DatabaseException db ? db.sqlState() : null)
                    .addKeyValue("exception", e.getClass().getSimpleName())
                    .log("Base do CNPJ: execução do job interrompida");
        }
    }

    /**
     * Prazo da execução: o menor entre o início mais {@code runDeadline} e o fim da janela livre ({@code windowEnd}, padrão
     * 00:05 de Brasília, antes dos jobs noturnos e do backup do RDS; AQ-03). A carga é retomável por faixa: o que
     * faltar continua na noite seguinte.
     */
    static Instant deadline(Instant start, CompanyRegistryProperties.Refresh refresh) {
        Instant byDuration = start.plus(refresh.runDeadline());
        java.time.ZonedDateTime local = start.atZone(TimeConfig.BUSINESS_ZONE);
        java.time.ZonedDateTime windowEnd = local.with(refresh.windowEnd());
        if (!windowEnd.isAfter(local)) {
            windowEnd = windowEnd.plusDays(1);
        }
        Instant byWindow = windowEnd.toInstant();
        return byDuration.isBefore(byWindow) ? byDuration : byWindow;
    }

    /**
     * Modo da execução pedida fora do horário agendado: completa dentro da janela livre ({@code windowStart} até
     * {@code windowEnd}, padrão 20:30–00:05 de Brasília), leve fora dela.
     */
    static RegistryRefreshService.Mode modeAt(Instant now, CompanyRegistryProperties.Refresh refresh) {
        LocalTime local = now.atZone(TimeConfig.BUSINESS_ZONE).toLocalTime();
        LocalTime start = refresh.windowStart();
        LocalTime end = refresh.windowEnd();
        boolean inside = start.isBefore(end)
                ? !local.isBefore(start) && local.isBefore(end)
                : !local.isBefore(start) || local.isBefore(end);
        return inside ? RegistryRefreshService.Mode.FULL : RegistryRefreshService.Mode.LIGHT;
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
        keepAlive.shutdownNow();
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }
}
