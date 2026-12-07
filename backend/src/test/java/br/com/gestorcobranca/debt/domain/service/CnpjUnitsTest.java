package br.com.gestorcobranca.debt.domain.service;

import br.com.gestorcobranca.shared.domain.Document;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Matriz pela ordem 0001 (decisão 1847), também no CNPJ alfanumérico. */
class CnpjUnitsTest {

    @Test
    void branchPointsToTheHeadquartersWithValidCheckDigits() {
        // 11.222.333/0002-62 (filial fictícia) → 11.222.333/0001-81
        assertThat(CnpjUnits.headquartersOf(Document.parse("11222333000262")))
                .hasValue(Document.parse("11222333000181"));
    }

    @Test
    void headquartersAndCpfHaveNoOtherUnit() {
        assertThat(CnpjUnits.headquartersOf(Document.parse("11222333000181"))).isEmpty();
        assertThat(CnpjUnits.headquartersOf(Document.parse("52998224725"))).isEmpty();
    }

    @Test
    void alphanumericBranchKeepsAValidHeadquarters() {
        Document hq = CnpjUnits.headquartersOf(Document.parse("12ABC34501DE35")).orElseThrow();
        assertThat(hq.number()).startsWith("12ABC3450001");
        assertThat(Document.isValid(Document.DocumentType.CNPJ, hq.number())).isTrue();
    }
}
