package br.com.gestorcobranca.collection.domain.service;

import br.com.gestorcobranca.collection.domain.model.CaseBalance;
import br.com.gestorcobranca.collection.domain.model.CaseStatus;
import br.com.gestorcobranca.collection.domain.model.CloseReason;
import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.model.Eligibility;
import br.com.gestorcobranca.collection.domain.model.EligibilityReason;
import br.com.gestorcobranca.collection.domain.service.CreditorCaseHold.Hold;
import br.com.gestorcobranca.shared.domain.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Retenção do caso vista pelo credor (Portal 2): lista fechada, sem motivo interno; vulnerável continua em cobrança. */
class CreditorCaseHoldTest {

    private static final Instant T0 = Instant.parse("2026-12-07T12:00:00Z");

    private static CollectionCase newCase(EligibilityReason... reasons) {
        CollectionCase c = new CollectionCase(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new CaseBalance(Money.of("100.00"), Money.of("100.00"), 1, 0, 0, LocalDate.of(2026, 6, 1)), T0);
        c.applyEligibility(Eligibility.of(List.of(reasons), List.of()), T0);
        return c;
    }

    @Test
    void semCasoAtivoNaoEstaEmCobranca() {
        assertThat(CreditorCaseHold.of(null)).isEqualTo(Hold.NO_ACTIVE_COLLECTION);
        CollectionCase closed = newCase();
        closed.close(CloseReason.values()[0], "encerrado", T0);
        assertThat(CreditorCaseHold.of(closed)).isEqualTo(Hold.NO_ACTIVE_COLLECTION);
        assertThat(CreditorCaseHold.of(newCase())).isEqualTo(Hold.NONE);
    }

    @Test
    void juridicoVenceConformidadeQueVenceContestacaoQueVenceSuspensao() {
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.CASE_LEGAL, EligibilityReason.CONTACT_RESTRICTED,
                EligibilityReason.DISPUTE_OPEN))).isEqualTo(Hold.LEGAL);
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.DEBTOR_INSOLVENCY, EligibilityReason.DISPUTE_OPEN)))
                .isEqualTo(Hold.CONFORMITY);
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.DISPUTE_OPEN, EligibilityReason.CASE_SUSPENDED)))
                .isEqualTo(Hold.DISPUTED);
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.CASE_SUSPENDED))).isEqualTo(Hold.AGENCY);
    }

    @Test
    void todosOsMotivosDeConformidadeViramSoConformidade() {
        for (EligibilityReason r : List.of(EligibilityReason.CONTACT_RESTRICTED, EligibilityReason.DEBTOR_INSOLVENCY,
                EligibilityReason.PAYMENT_REVERSAL_HOLD, EligibilityReason.DEBTOR_ANONYMIZED)) {
            assertThat(CreditorCaseHold.of(newCase(r))).as(r.name()).isEqualTo(Hold.CONFORMITY);
        }
        // carteira fora da vigência ou sem título em aberto: sem cobrança em andamento, sem o motivo (decisão 1922)
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.PORTFOLIO_NOT_OPERABLE)))
                .isEqualTo(Hold.NO_ACTIVE_COLLECTION);
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.NO_OPEN_TITLES))).isEqualTo(Hold.NO_ACTIVE_COLLECTION);
        // conformidade vence
        assertThat(CreditorCaseHold.of(newCase(EligibilityReason.PORTFOLIO_NOT_OPERABLE,
                EligibilityReason.CONTACT_RESTRICTED))).isEqualTo(Hold.CONFORMITY);
    }

    @Test
    void statusDoCasoTambemContaSemOMotivo() {
        CollectionCase legal = newCase();
        legal.enterHold(CaseStatus.LEGAL, "jurídico");
        assertThat(CreditorCaseHold.of(legal)).isEqualTo(Hold.LEGAL);
        CollectionCase disputed = newCase();
        disputed.enterHold(CaseStatus.DISPUTED, "contestação");
        assertThat(CreditorCaseHold.of(disputed)).isEqualTo(Hold.DISPUTED);
        CollectionCase suspended = newCase();
        suspended.enterHold(CaseStatus.SUSPENDED, "suspensão");
        assertThat(CreditorCaseHold.of(suspended)).isEqualTo(Hold.AGENCY);
    }

    @Test
    void suspensaoPeloCredorVemDepoisDoJuridicoEDaConformidadeEAntesDaContestacao() {
        CollectionCase held = newCase(EligibilityReason.CREDITOR_SUSPENDED, EligibilityReason.DISPUTE_OPEN);
        held.placeCreditorHold(UUID.randomUUID(), br.com.gestorcobranca.shared.domain.CreditorSuspension.Reason.OTHER,
                UUID.randomUUID(), T0);
        assertThat(CreditorCaseHold.of(held)).isEqualTo(Hold.CREDITOR_REQUEST);
        held.enterHold(CaseStatus.SUSPENDED, "suspensão da assessoria");
        assertThat(CreditorCaseHold.of(held)).isEqualTo(Hold.CREDITOR_REQUEST);
        held.enterHold(CaseStatus.LEGAL, "jurídico");
        assertThat(CreditorCaseHold.of(held)).isEqualTo(Hold.LEGAL);
        CollectionCase conformity = newCase(EligibilityReason.CONTACT_RESTRICTED, EligibilityReason.CREDITOR_SUSPENDED);
        conformity.placeCreditorHold(UUID.randomUUID(),
                br.com.gestorcobranca.shared.domain.CreditorSuspension.Reason.OTHER, UUID.randomUUID(), T0);
        assertThat(CreditorCaseHold.of(conformity)).isEqualTo(Hold.CONFORMITY);
    }
}
