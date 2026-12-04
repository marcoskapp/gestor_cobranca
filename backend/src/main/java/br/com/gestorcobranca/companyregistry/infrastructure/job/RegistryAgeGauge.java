package br.com.gestorcobranca.companyregistry.infrastructure.job;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.shared.config.TimeConfig;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Métrica {@code companyregistry.snapshot.age_days}: dias desde o primeiro dia do mês da base ativa (−1 sem base). Cada
 * instância publica a sua; o alarme usa o máximo e trata falta de dado como alarme ({@code companyregistry.md} §9).
 */
@Component
class RegistryAgeGauge {

    private final CompanyRegistryLookup lookup;
    private final Clock clock;
    private final AtomicLong ageDays = new AtomicLong(-1);

    RegistryAgeGauge(CompanyRegistryLookup lookup, Clock clock, MeterRegistry meterRegistry) {
        this.lookup = lookup;
        this.clock = clock;
        Gauge.builder("companyregistry.snapshot.age_days", ageDays, AtomicLong::get).register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT1M")
    void refresh() {
        LocalDate today = LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
        ageDays.set(lookup.currentSnapshot()
                .map(s -> ChronoUnit.DAYS.between(s.referenceMonth().atDay(1), today))
                .orElse(-1L));
    }
}
