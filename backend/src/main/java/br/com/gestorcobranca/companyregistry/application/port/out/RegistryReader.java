package br.com.gestorcobranca.companyregistry.application.port.out;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Leitura da base ativa pelo papel da aplicação ({@code app_runtime}, só a visão e {@code snapshot}). */
public interface RegistryReader {

    List<Row> find(Collection<String> cnpjs);

    Optional<Active> active();

    record Row(String cnpj, int registrationStatus, LocalDate statusDate, Integer statusReason, String specialStatus,
               LocalDate specialStatusDate, Integer legalNature, LocalDate openedOn, Integer mainCnae,
               YearMonth referenceMonth) {
    }

    record Active(YearMonth referenceMonth, Instant activatedAt) {
    }
}
