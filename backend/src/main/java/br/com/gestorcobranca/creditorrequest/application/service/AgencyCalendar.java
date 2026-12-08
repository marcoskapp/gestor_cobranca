package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.compliance.application.port.in.HolidayUseCases;
import br.com.gestorcobranca.creditorrequest.domain.service.AgencyDeadline;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

/** "A assessoria responde até" (e o lembrete ao credor) com os feriados do calendário da assessoria (compliance). */
@Component
class AgencyCalendar {

    private final HolidayUseCases holidays;

    AgencyCalendar(HolidayUseCases holidays) {
        this.holidays = holidays;
    }

    LocalDate agencyDueOn(LocalDate day) {
        return dueOn(day, AgencyDeadline.BUSINESS_DAYS);
    }

    LocalDate dueOn(LocalDate day, int businessDays) {
        Set<LocalDate> dates = holidays.list(day, AgencyDeadline.horizon(day)).stream()
                .map(HolidayUseCases.HolidayView::date).collect(Collectors.toSet());
        return AgencyDeadline.dueOn(day, dates, businessDays);
    }
}
