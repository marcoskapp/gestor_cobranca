package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorDebtorCaseQueries;
import br.com.gestorcobranca.collection.domain.model.CaseStatus;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorDebtorRequestQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries;
import br.com.gestorcobranca.legal.application.port.in.creditor.CreditorLegalQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tipos de item da linha do tempo da ficha "Devedor" (ADR 0020): um dono por tipo, ordem no dia ({@code kindRank})
 * única entre todos os donos e dentro da faixa de cada um (a junção depende disso para a ordem total), e nenhum tipo que
 * revele motivo sensível — vulnerabilidade, restrição de contato, superendividamento, falecimento, insolvência ou pedido
 * do titular nunca viram fato: no título aparecem só como "Cobrança suspensa por conformidade", sem motivo
 * ({@code CreditorCaseHold}, decisão 8 do responsável).
 */
class DebtorTimelineKindsTest {

    private static final Pattern SENSITIVE = Pattern.compile(
            "VULNERAB|RESTRICT|OVERINDEBT|SUPERENDIV|DECEAS|DEATH|INSOLV|BANKRUPT|ERASURE|DATA_SUBJECT|OPT_OUT|COMPLAINT"
                    + "|CONFORMITY|CONTACT|CHANNEL|NOTE|REASON");

    @Test
    void cadaTipoTemUmDonoEUmaOrdemUnicaNaFaixaDoDono() {
        Map<Integer, List<Integer>> ranges = Map.of(100, ranks(CreditorDebtorQueries.Kind.values()),
                200, ranks(CreditorDebtorCaseQueries.Kind.values()),
                300, ranks(CreditorDebtorAgreementQueries.Kind.values()),
                400, ranks(CreditorDebtorPaymentQueries.Kind.values()),
                500, ranks(CreditorDebtorRequestQueries.Kind.values()),
                600, ranks(CreditorLegalQueries.Kind.values()));
        Set<Integer> all = new HashSet<>();
        ranges.forEach((base, ranks) -> ranks.forEach(r -> {
            assertThat(r).as("faixa do dono %d", base).isBetween(base, base + 99);
            assertThat(all.add(r)).as("kindRank %d repetido", r).isTrue();
        }));
        Set<String> names = new HashSet<>();
        for (Enum<?>[] kinds : List.<Enum<?>[]>of(CreditorDebtorQueries.Kind.values(),
                CreditorDebtorCaseQueries.Kind.values(), CreditorDebtorAgreementQueries.Kind.values(),
                CreditorDebtorPaymentQueries.Kind.values(), CreditorDebtorRequestQueries.Kind.values(),
                CreditorLegalQueries.Kind.values())) {
            for (Enum<?> k : kinds) {
                assertThat(names.add(k.name())).as("tipo %s em dois donos", k.name()).isTrue();
                assertThat(SENSITIVE.matcher(k.name()).find()).as("tipo %s revela motivo", k.name()).isFalse();
            }
        }
    }

    @Test
    void todoTipoDaTelaTemUmaFonte() {
        Set<String> covered = new HashSet<>();
        for (CreditorDebtorAnalysisService.Source s : CreditorDebtorAnalysisService.Source.values()) {
            covered.addAll(s.types);
        }
        assertThat(covered).isEqualTo(br.com.gestorcobranca.creditorportal.application.port.in
                .CreditorDebtorAnalysisUseCases.TYPES);
        // o caso no jurídico continua só "No jurídico" na situação; a linha do tempo traz só as fases
        assertThat(CaseStatus.valueOf("LEGAL")).isNotNull();
    }

    private static List<Integer> ranks(Enum<?>[] kinds) {
        List<Integer> out = new ArrayList<>();
        for (Enum<?> k : kinds) {
            try {
                out.add((Integer) k.getClass().getMethod("rank").invoke(k));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }
}
