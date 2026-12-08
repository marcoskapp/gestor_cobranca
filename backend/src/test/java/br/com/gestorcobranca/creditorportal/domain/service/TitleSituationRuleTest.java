package br.com.gestorcobranca.creditorportal.domain.service;

import br.com.gestorcobranca.creditorportal.domain.service.TitleSituationRule.Agreement;
import br.com.gestorcobranca.creditorportal.domain.service.TitleSituationRule.Code;
import br.com.gestorcobranca.creditorportal.domain.service.TitleSituationRule.Facts;
import br.com.gestorcobranca.creditorportal.domain.service.TitleSituationRule.Situation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Situação do título no portal do credor (Portal 2, ADR 0017): precedência e todas as combinações dos fatos. */
class TitleSituationRuleTest {

    private static final List<String> STATUSES = List.of("OPEN", "SETTLED", "CANCELLED", "SUSPENDED", "RETURNED");
    private static final List<String> SUSPENSIONS = Arrays.asList(null, "CREDITOR_IMPORT_PAID",
            "CREDITOR_IMPORT_CANCELLED", "CREDITOR", "AGENCY");
    private static final List<String> HOLDS = Arrays.asList(null, "NONE", "DISPUTED", "LEGAL", "CONFORMITY",
            "CREDITOR_REQUEST", "AGENCY", "NO_ACTIVE_COLLECTION");
    private static final Agreement AGREEMENT = new Agreement(2, 6);

    private static Code code(String status, String suspension, boolean disputeBlocked, String hold,
                             Agreement agreement, boolean agreementsKnown) {
        return TitleSituationRule.of(new Facts(status, null, suspension, disputeBlocked, hold, agreement,
                agreementsKnown)).code();
    }

    private static Code open(String hold) {
        return code("OPEN", null, false, hold, null, true);
    }

    @Test
    void encerradosVencemTudoMesmoComFonteForaDoAr() {
        for (String hold : HOLDS) {
            assertThat(code("SETTLED", null, true, hold, AGREEMENT, false)).isEqualTo(Code.SETTLED);
            assertThat(code("RETURNED", null, true, hold, AGREEMENT, false)).isEqualTo(Code.RETURNED);
            assertThat(code("CANCELLED", null, true, hold, AGREEMENT, false)).isEqualTo(Code.CANCELLED);
        }
        Situation cancelled = TitleSituationRule.of(new Facts("CANCELLED", "PAID_TO_CREDITOR", null, false, "NONE",
                null, true));
        assertThat(cancelled.cancellationReason()).isEqualTo("PAID_TO_CREDITOR");
        assertThat(cancelled.reportedKind()).isNull();
    }

    @Test
    void informadoNaCargaVemAntesDoCasoEDizOQueFoiInformado() {
        Situation paid = TitleSituationRule.of(new Facts("SUSPENDED", null, "CREDITOR_IMPORT_PAID", true, null, null,
                false));
        assertThat(paid.code()).isEqualTo(Code.REPORTED_BY_YOU);
        assertThat(paid.reportedKind()).isEqualTo("PAID");
        assertThat(TitleSituationRule.of(new Facts("SUSPENDED", null, "CREDITOR_IMPORT_CANCELLED", false, "LEGAL",
                null, true)).reportedKind()).isEqualTo("CANCELLED");
        // origem da suspensão só vale com o título suspenso
        assertThat(code("OPEN", "CREDITOR_IMPORT_PAID", false, "NONE", null, true)).isEqualTo(Code.IN_COLLECTION);
    }

    @Test
    void precedenciaDoCaso() {
        assertThat(code("SUSPENDED", "CREDITOR", true, "LEGAL", AGREEMENT, true)).isEqualTo(Code.LEGAL);
        assertThat(code("SUSPENDED", "CREDITOR", true, "CONFORMITY", AGREEMENT, true)).isEqualTo(Code.CONFORMITY);
        assertThat(code("SUSPENDED", "CREDITOR", true, "DISPUTED", AGREEMENT, true)).isEqualTo(Code.SUSPENDED_BY_YOU);
        assertThat(open("CREDITOR_REQUEST")).isEqualTo(Code.SUSPENDED_BY_YOU);
        assertThat(code("SUSPENDED", "AGENCY", true, "NONE", AGREEMENT, true)).isEqualTo(Code.DISPUTED);
        assertThat(code("OPEN", null, false, "DISPUTED", AGREEMENT, true)).isEqualTo(Code.DISPUTED);
        assertThat(code("SUSPENDED", "AGENCY", false, "NONE", AGREEMENT, true)).isEqualTo(Code.SUSPENDED_BY_AGENCY);
        assertThat(code("OPEN", null, false, "AGENCY", AGREEMENT, true)).isEqualTo(Code.SUSPENDED_BY_AGENCY);
        // suspenso sem origem gravada (anterior à V0329 sem backfill): nunca se afirma que o credor pediu
        assertThat(code("SUSPENDED", null, false, "NONE", null, true)).isEqualTo(Code.SUSPENDED_BY_AGENCY);
    }

    @Test
    void acordoAtivoComParcelasPagasSenaoEmCobranca() {
        Situation s = TitleSituationRule.of(new Facts("OPEN", null, null, false, "NONE", AGREEMENT, true));
        assertThat(s.code()).isEqualTo(Code.IN_AGREEMENT);
        assertThat(s.paidInstallments()).isEqualTo(2);
        assertThat(s.installmentCount()).isEqualTo(6);
        assertThat(open("NONE")).isEqualTo(Code.IN_COLLECTION);
    }

    @Test
    void semCasoAtivoNaoAfirmaCobranca() {
        assertThat(open("NO_ACTIVE_COLLECTION")).isEqualTo(Code.NOT_IN_COLLECTION);
        // o acordo ativo diz mais; a fonte dos acordos fora do ar não vira palpite
        assertThat(code("OPEN", null, false, "NO_ACTIVE_COLLECTION", AGREEMENT, true)).isEqualTo(Code.IN_AGREEMENT);
        assertThat(code("OPEN", null, false, "NO_ACTIVE_COLLECTION", null, false)).isEqualTo(Code.UNAVAILABLE);
        // suspensão e contestação do título continuam valendo sem caso
        assertThat(code("SUSPENDED", "AGENCY", false, "NO_ACTIVE_COLLECTION", null, true))
                .isEqualTo(Code.SUSPENDED_BY_AGENCY);
        assertThat(code("OPEN", null, true, "NO_ACTIVE_COLLECTION", null, true)).isEqualTo(Code.DISPUTED);
    }

    @Test
    void fonteForaDoArDaIndisponivelNuncaUmPalpite() {
        assertThat(open(null)).isEqualTo(Code.UNAVAILABLE);
        assertThat(code("OPEN", null, true, null, null, true)).isEqualTo(Code.UNAVAILABLE);
        assertThat(code("OPEN", null, false, "NONE", null, false)).isEqualTo(Code.UNAVAILABLE);
        // a retenção do caso decide antes do acordo: o acordo fora do ar não importa
        assertThat(code("OPEN", null, false, "LEGAL", null, false)).isEqualTo(Code.LEGAL);
    }

    /** Todas as combinações: propriedades que valem sempre, e toda situação é alcançável. */
    @Test
    void todasAsCombinacoes() {
        Set<Code> reached = EnumSet.noneOf(Code.class);
        List<String> seen = new ArrayList<>();
        for (String status : STATUSES) {
            for (String suspension : SUSPENSIONS) {
                for (boolean blocked : new boolean[]{false, true}) {
                    for (String hold : HOLDS) {
                        for (Agreement agreement : Arrays.asList(null, AGREEMENT)) {
                            for (boolean known : new boolean[]{false, true}) {
                                Situation s = TitleSituationRule.of(new Facts(status, null, suspension, blocked, hold,
                                        agreement, known));
                                reached.add(s.code());
                                seen.add(status);
                                assertThat(s.code()).isNotNull();
                                switch (status) {
                                    case "SETTLED" -> assertThat(s.code()).isEqualTo(Code.SETTLED);
                                    case "CANCELLED" -> assertThat(s.code()).isEqualTo(Code.CANCELLED);
                                    case "RETURNED" -> assertThat(s.code()).isEqualTo(Code.RETURNED);
                                    default -> assertThat(s.code()).isNotIn(Code.SETTLED, Code.CANCELLED,
                                            Code.RETURNED);
                                }
                                if (s.code() == Code.IN_AGREEMENT) {
                                    assertThat(agreement).isNotNull();
                                    assertThat(known).isTrue();
                                }
                                if (s.code() == Code.REPORTED_BY_YOU) {
                                    assertThat(status).isEqualTo("SUSPENDED");
                                    assertThat(s.reportedKind()).isIn("PAID", "CANCELLED");
                                } else {
                                    assertThat(s.reportedKind()).isNull();
                                }
                                if (s.code() == Code.NOT_IN_COLLECTION) {
                                    assertThat(hold).isEqualTo("NO_ACTIVE_COLLECTION");
                                }
                                if (s.code() == Code.IN_COLLECTION) {
                                    assertThat(hold).isEqualTo("NONE");
                                }
                                if (s.code() == Code.SUSPENDED_BY_YOU) {
                                    assertThat("CREDITOR".equals(suspension) && "SUSPENDED".equals(status)
                                            || "CREDITOR_REQUEST".equals(hold)).isTrue();
                                }
                                if (hold == null && !List.of("SETTLED", "CANCELLED", "RETURNED").contains(status)
                                        && s.code() != Code.REPORTED_BY_YOU) {
                                    assertThat(s.code()).isEqualTo(Code.UNAVAILABLE);
                                }
                            }
                        }
                    }
                }
            }
        }
        assertThat(reached).containsExactlyInAnyOrder(Code.values());
        assertThat(seen).hasSize(STATUSES.size() * SUSPENSIONS.size() * 2 * HOLDS.size() * 2 * 2);
    }
}
