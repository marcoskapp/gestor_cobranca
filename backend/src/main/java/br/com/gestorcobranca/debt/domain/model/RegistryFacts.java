package br.com.gestorcobranca.debt.domain.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * O que a base aberta do CNPJ diz de uma empresa, já no vocabulário do {@code debt} (qualificação F2; decisões 1769 e
 * 1773c). Para pessoa natural (MEI, empresário individual, natureza desconhecida) só valem situação, data e natureza:
 * abertura, CNAE e situação especial chegam nulos e são recusados se vierem.
 *
 * @param status         situação cadastral (ACTIVE, CLOSED, UNFIT, SUSPENDED ou NULL_REGISTRATION)
 * @param legalNature    código de 4 dígitos da natureza jurídica, ou nulo se desconhecida
 * @param referenceMonth mês da base da Receita
 * @param loadId         carga do mês de onde veio (o mês republicado é outra carga; decisão 1967)
 */
public record RegistryFacts(VerificationResult status, LocalDate statusDate, CompanySpecialStatus specialStatus,
                            LocalDate specialStatusDate, Integer legalNature, boolean naturalPerson, LocalDate openedOn,
                            Integer mainCnae, YearMonth referenceMonth, UUID loadId) {

    /** Data do fato da verificação automática (decisão 1772): o primeiro dia do mês da base. */
    public LocalDate factDate() {
        return referenceMonth.atDay(1);
    }
}
