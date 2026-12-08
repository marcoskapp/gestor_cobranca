package br.com.gestorcobranca.creditorrequest.domain.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/**
 * "A assessoria responde até" (fase C2, premissa D4; Portal 3): {@value #BUSINESS_DAYS} dias úteis depois do dia da
 * mensagem do credor (segunda a sexta, fora os feriados do calendário da assessoria); a Situação do devedor (tema de
 * conformidade) em {@value #CONFORMITY_BUSINESS_DAYS} dia útil (decisão 1938). Só lembrete e sinal de vencido: nunca
 * muda prazo da contestação, do devedor ou da cobrança (decisão 1862). A pergunta da assessoria ao credor ("Aguardando
 * você") usa {@value #CREDITOR_BUSINESS_DAYS} dias úteis, também só lembrete.
 */
public final class AgencyDeadline {

    public static final int BUSINESS_DAYS = 2;
    public static final int CONFORMITY_BUSINESS_DAYS = 1;
    public static final int CREDITOR_BUSINESS_DAYS = 5;

    private AgencyDeadline() {
    }

    /** Janela de calendário que cobre os dias úteis do prazo (para buscar os feriados). */
    public static LocalDate horizon(LocalDate day) {
        return day.plusDays(CREDITOR_BUSINESS_DAYS * 2L + 20);
    }

    /** O {@value #BUSINESS_DAYS}º dia útil depois de {@code day} (o próprio dia não conta). */
    public static LocalDate dueOn(LocalDate day, Set<LocalDate> holidays) {
        return dueOn(day, holidays, BUSINESS_DAYS);
    }

    /** O {@code businessDays}º dia útil depois de {@code day} (o próprio dia não conta). */
    public static LocalDate dueOn(LocalDate day, Set<LocalDate> holidays, int businessDays) {
        LocalDate date = day;
        int counted = 0;
        while (counted < businessDays) {
            date = date.plusDays(1);
            DayOfWeek dow = date.getDayOfWeek();
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY && !holidays.contains(date)) {
                counted++;
            }
        }
        return date;
    }
}
