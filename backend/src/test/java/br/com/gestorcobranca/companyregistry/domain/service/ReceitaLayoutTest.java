package br.com.gestorcobranca.companyregistry.domain.service;

import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.LegalNatures;
import br.com.gestorcobranca.companyregistry.domain.model.RegistrationStatus;
import br.com.gestorcobranca.companyregistry.domain.model.RejectionReason;
import br.com.gestorcobranca.companyregistry.domain.model.SpecialStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReceitaLayoutTest {

    /** Linha fictícia de Estabelecimentos no layout da Receita (30 colunas, todas entre aspas). */
    private static String establishment(String base, String order, String dv, String status, String statusDate,
                                        String reason, String opened, String cnae, String special, String specialDate) {
        List<String> f = new ArrayList<>(Arrays.asList(new String[30]));
        for (int i = 0; i < 30; i++) {
            f.set(i, "");
        }
        f.set(0, base);
        f.set(1, order);
        f.set(2, dv);
        f.set(3, "1");
        f.set(4, "LOJA \"FICTICIA\" DO BAIRRO");
        f.set(5, status);
        f.set(6, statusDate);
        f.set(7, reason);
        f.set(10, opened);
        f.set(11, cnae);
        f.set(12, "4711302,4712100");
        f.set(14, "RUA FICTICIA");
        f.set(27, "contato@exemplo.test");
        f.set(28, special);
        f.set(29, specialDate);
        return "\"" + String.join("\";\"", f) + "\"";
    }

    @Test
    void readsOnlyTheMinimalColumnsOfAnEstablishment() {
        var parsed = ReceitaLayout.establishment(establishment("11222333", "0001", "81", "02", "20050103", "00",
                "20050103", "4711302", "", ""));
        assertThat(parsed.accepted()).isTrue();
        EstablishmentRecord r = parsed.record();
        assertThat(r.cnpj()).isEqualTo("11222333000181");
        assertThat(r.cnpjBase()).isEqualTo("11222333");
        assertThat(r.status()).isEqualTo(RegistrationStatus.ACTIVE);
        assertThat(r.statusDate()).isEqualTo(LocalDate.of(2005, 1, 3));
        assertThat(r.statusReason()).isZero();
        assertThat(r.mainCnae()).isEqualTo(4711302);
        assertThat(r.specialStatus()).isNull();
        // nada de nome, endereço ou e-mail no registro
        assertThat(r.toString()).doesNotContain("FICTICIA").doesNotContain("exemplo.test");
    }

    @Test
    void acceptsTheAlphanumericCnpj() {
        var parsed = ReceitaLayout.establishment(establishment("12ABC345", "0001", "88", "02", "20260801", "00",
                "20260801", "6201501", "", ""));
        assertThat(parsed.record().cnpj()).isEqualTo("12ABC345000188");
        assertThat(ReceitaLayout.establishment(establishment("12abc345", "0001", "88", "02", "20260801", "00",
                "20260801", "6201501", "", "")).rejection()).isEqualTo(RejectionReason.CNPJ);
    }

    @Test
    void specialStatusTextBecomesAClosedCategoryWithItsDate() {
        var recovery = ReceitaLayout.establishment(establishment("11222333", "0001", "81", "02", "20050103", "00",
                "20050103", "4711302", "RECUPERACAO JUDICIAL", "20240510")).record();
        assertThat(recovery.specialStatus()).isEqualTo(SpecialStatus.JUDICIAL_RECOVERY);
        assertThat(recovery.specialStatusDate()).isEqualTo(LocalDate.of(2024, 5, 10));
        assertThat(SpecialStatus.classify("FALIDO")).contains(SpecialStatus.BANKRUPTCY);
        assertThat(SpecialStatus.classify("LIQUIDACAO EXTRA-JUDICIAL")).contains(SpecialStatus.LIQUIDATION);
        assertThat(SpecialStatus.classify("EM LIQUIDACAO")).contains(SpecialStatus.LIQUIDATION);
        assertThat(SpecialStatus.classify("INTERVENCAO")).contains(SpecialStatus.INTERVENTION);
        assertThat(SpecialStatus.classify("ESPOLIO EV 407")).contains(SpecialStatus.OTHER);
        assertThat(SpecialStatus.classify(" ")).isEmpty();
    }

    @Test
    void emptyOrZeroDatesAreAbsentAndImpossibleDatesRejectTheLine() {
        var noDate = ReceitaLayout.establishment(establishment("11222333", "0001", "81", "08", "0", "01",
                "00000000", "", "", "")).record();
        assertThat(noDate.statusDate()).isNull();
        assertThat(noDate.openedOn()).isNull();
        assertThat(noDate.mainCnae()).isNull();
        assertThat(ReceitaLayout.establishment(establishment("11222333", "0001", "81", "02", "20050230", "00",
                "", "", "", "")).rejection()).isEqualTo(RejectionReason.DATE);
        assertThat(ReceitaLayout.establishment(establishment("11222333", "0001", "81", "02", "17990101", "00",
                "", "", "", "")).rejection()).isEqualTo(RejectionReason.DATE);
    }

    @Test
    void rejectsWithoutKeepingTheLine() {
        String good = establishment("11222333", "0001", "81", "02", "20050103", "00", "20050103", "4711302", "", "");
        assertThat(ReceitaLayout.establishment(good.replace("\"81\"", "\"82\"")).rejection())
                .isEqualTo(RejectionReason.CNPJ);
        assertThat(ReceitaLayout.establishment(good.replace("\"02\"", "\"05\"")).rejection())
                .isEqualTo(RejectionReason.STATUS);
        assertThat(ReceitaLayout.establishment(good.substring(0, good.lastIndexOf(";"))).rejection())
                .isEqualTo(RejectionReason.COLUMN_COUNT);
        assertThat(ReceitaLayout.establishment(good + ";\"\"").rejection()).isEqualTo(RejectionReason.COLUMN_COUNT);
        assertThat(ReceitaLayout.establishment("11222333;0001;81").rejection()).isEqualTo(RejectionReason.QUOTING);
        assertThat(ReceitaLayout.establishment(good.replace("\"4711302\"", "\"47A1302\"")).rejection())
                .isEqualTo(RejectionReason.NUMBER);
        // nome com o separador dentro (";") desalinha as colunas: recusado, nunca lido fora do lugar
        assertThat(ReceitaLayout.establishment(good.replace("DO BAIRRO", "\";\"X")).rejection())
                .isEqualTo(RejectionReason.COLUMN_COUNT);
    }

    @Test
    void readsCompanyNature() {
        var parsed = ReceitaLayout.company("\"11222333\";\"EMPRESA FICTICIA LTDA\";\"2062\";\"49\";\"5000,00\";\"01\";\"\"");
        assertThat(parsed.record().cnpjBase()).isEqualTo("11222333");
        assertThat(parsed.record().legalNature()).isEqualTo(2062);
        assertThat(parsed.record().toString()).doesNotContain("FICTICIA");
        assertThat(ReceitaLayout.company("\"11222333\";\"X\";\"206-2\";\"49\";\"0,00\";\"01\";\"\"").rejection())
                .isEqualTo(RejectionReason.LEGAL_NATURE);
        // natureza "0000" (não informada): recusada no leitor, a empresa fica sem natureza (não derruba a carga)
        assertThat(ReceitaLayout.company("\"11222333\";\"X\";\"0000\";\"49\";\"0,00\";\"01\";\"\"").rejection())
                .isEqualTo(RejectionReason.LEGAL_NATURE);
        assertThat(ReceitaLayout.company("\"11222333\";\"X\";\"2062\"").rejection())
                .isEqualTo(RejectionReason.COLUMN_COUNT);
    }

    @Test
    void naturalPersonNaturesAreTheIndividualEntrepreneurAndTheWholeGroupFour() {
        for (int nature : new int[]{2135, 4014, 4022, 4081, 4090, 4111, 4120, 4999}) {
            assertThat(LegalNatures.isNaturalPerson(nature)).as("%d", nature).isTrue();
        }
        for (int nature : new int[]{2062, 2232, 2305, 3999, 5002, 1031}) {
            assertThat(LegalNatures.isNaturalPerson(nature)).as("%d", nature).isFalse();
        }
    }
}
