package br.com.gestorcobranca.companyregistry.application.port.in;

import br.com.gestorcobranca.shared.domain.Document;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Situação de um estabelecimento na base aberta do CNPJ. Para pessoa natural (empresário individual, MEI, grupo de
 * pessoas físicas ou natureza desconhecida; decisões 1773c e 1834) só vêm situação, data e natureza: os demais campos
 * são sempre nulos.
 *
 * @param legalNature    código de 4 dígitos da natureza jurídica (ex.: 2062), ou nulo se desconhecida
 * @param referenceMonth mês da base da Receita de onde veio a informação
 * @param loadId         carga do mês de onde veio a informação (mesma leitura que o dado)
 */
public record CompanyRegistration(Document cnpj, Status status, LocalDate statusDate, Integer statusReason,
                                  SpecialStatus specialStatus, LocalDate specialStatusDate, Integer legalNature,
                                  boolean naturalPerson, LocalDate openedOn, Integer mainCnae, YearMonth referenceMonth,
                                  UUID loadId) {

    /** Situação cadastral. */
    public enum Status {
        NULL_REGISTRATION, ACTIVE, SUSPENDED, UNFIT, CLOSED
    }

    /** Situação especial, em lista fechada (o texto da Receita não é guardado). */
    public enum SpecialStatus {
        JUDICIAL_RECOVERY, BANKRUPTCY, LIQUIDATION, INTERVENTION, OTHER
    }
}
