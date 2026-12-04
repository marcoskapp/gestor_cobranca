package br.com.gestorcobranca.companyregistry.domain.model;

import java.time.LocalDate;

/**
 * Colunas mínimas de um estabelecimento lidas do arquivo da Receita (decisão 1769), antes de juntar a natureza
 * jurídica da empresa. Razão social, nome fantasia, endereço, contatos e CNAEs secundários nunca entram aqui.
 *
 * @param cnpj forma canônica de 14 caracteres
 */
public record EstablishmentRecord(String cnpj, RegistrationStatus status, LocalDate statusDate, Integer statusReason,
                                  LocalDate openedOn, Integer mainCnae, SpecialStatus specialStatus,
                                  LocalDate specialStatusDate) {

    /** CNPJ básico (8 primeiros caracteres), chave da empresa no arquivo de Empresas. */
    public String cnpjBase() {
        return cnpj.substring(0, 8);
    }
}
