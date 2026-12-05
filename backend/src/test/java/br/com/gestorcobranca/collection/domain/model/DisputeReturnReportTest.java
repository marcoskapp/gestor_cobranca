package br.com.gestorcobranca.collection.domain.model;

import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static br.com.gestorcobranca.collection.domain.model.ProductClaimTest.T0;
import static br.com.gestorcobranca.collection.domain.model.ProductClaimTest.TODAY;
import static br.com.gestorcobranca.collection.domain.model.ProductClaimTest.dispute;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Devolução de produto, fase C1: declaração de recebimento do credor, sem efeito até a confirmação (decisões 1876–1882). */
class DisputeReturnReportTest {

    static final UUID CREDITOR_PERSON = UUID.randomUUID();
    static final UUID ANALYST = UUID.randomUUID();

    private static Dispute awaiting(LocalDate due) {
        Dispute d = dispute(DisputeType.PRODUCT_OR_SERVICE);
        d.awaitReturn(due, TODAY);
        return d;
    }

    private static DisputeReturnReport received(Dispute d, LocalDate on, LocalDate today) {
        return DisputeReturnReport.report(d, ReturnReportOutcome.RECEIVED, on, "  Chegou na doca 3  ", CREDITOR_PERSON,
                T0, TODAY, today);
    }

    @Test
    void reportNeedsAnOpenDisputeAwaitingTheReturn() {
        Dispute notAwaiting = dispute(DisputeType.PRODUCT_OR_SERVICE);
        assertThatThrownBy(() -> received(notAwaiting, TODAY, TODAY)).isInstanceOf(ConflictException.class);

        Dispute closed = awaiting(TODAY.plusDays(10));
        closed.closeReturn(false, null, ANALYST, T0, TODAY);
        assertThatThrownBy(() -> received(closed, TODAY, TODAY)).isInstanceOf(ConflictException.class);

        Dispute withdrawn = awaiting(TODAY.plusDays(10));
        withdrawn.withdraw("Devedor desistiu", ANALYST, T0);
        assertThatThrownBy(() -> received(withdrawn, TODAY, TODAY)).isInstanceOf(ConflictException.class);
    }

    @Test
    void receivedDateIsNeitherFutureNorBeforeTheWaitAndTheReportHasNoEffect() {
        Dispute d = awaiting(TODAY.plusDays(10));
        assertThat(d.getProductReturn().getAwaitedOn()).isEqualTo(TODAY);
        assertThatThrownBy(() -> received(d, TODAY.plusDays(1), TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> received(d, TODAY.minusDays(1), TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> received(d, null, TODAY)).isInstanceOf(BusinessRuleException.class);

        DisputeReturnReport r = received(d, TODAY, TODAY);
        assertThat(r.getStatus()).isEqualTo(ReturnReportStatus.OPEN);
        assertThat(r.getNote()).isEqualTo("Chegou na doca 3");
        assertThat(r.getReturnDueDate()).isEqualTo(TODAY.plusDays(10));
        // sem efeito: a espera continua
        assertThat(d.isAwaitingReturn()).isTrue();
        assertThat(d.getProductReturn().getReceivedOn()).isNull();
    }

    @Test
    void notReceivedOnlyAfterTheDueDateAndWithoutDate() {
        Dispute d = awaiting(TODAY.plusDays(5));
        assertThatThrownBy(() -> DisputeReturnReport.report(d, ReturnReportOutcome.NOT_RECEIVED, null, null,
                CREDITOR_PERSON, T0, TODAY, TODAY.plusDays(5))).isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "dispute.return_report_not_due");
        assertThatThrownBy(() -> DisputeReturnReport.report(d, ReturnReportOutcome.NOT_RECEIVED, TODAY, null,
                CREDITOR_PERSON, T0, TODAY, TODAY.plusDays(6))).isInstanceOf(BusinessRuleException.class);
        DisputeReturnReport r = DisputeReturnReport.report(d, ReturnReportOutcome.NOT_RECEIVED, null, null,
                CREDITOR_PERSON, T0, TODAY, TODAY.plusDays(6));
        assertThat(r.getReportedOn()).isNull();
        assertThat(r.getNote()).isNull();
    }

    @Test
    void noteIsLimitedAndWithoutControlCharacters() {
        Dispute d = awaiting(TODAY.plusDays(5));
        assertThatThrownBy(() -> DisputeReturnReport.report(d, ReturnReportOutcome.RECEIVED, TODAY,
                "x".repeat(DisputeReturnReport.NOTE_MAX + 1), CREDITOR_PERSON, T0, TODAY, TODAY))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> DisputeReturnReport.report(d, ReturnReportOutcome.RECEIVED, TODAY, "ok\u0000",
                CREDITOR_PERSON, T0, TODAY, TODAY)).isInstanceOf(BusinessRuleException.class);
        assertThat(DisputeReturnReport.report(d, ReturnReportOutcome.RECEIVED, TODAY, "linha 1\nlinha 2",
                CREDITOR_PERSON, T0, TODAY, TODAY).getNote()).isEqualTo("linha 1\nlinha 2");
    }

    @Test
    void confirmationClosesTheWaitWithTheReportedDateAndRecordsTheOrigin() {
        Dispute d = awaiting(TODAY.plusDays(10));
        DisputeReturnReport r = received(d, TODAY, TODAY);
        // sem confirmação, a contestação não aceita a declaração
        assertThatThrownBy(() -> d.closeReturnFromReport(r, ANALYST, T0, TODAY)).isInstanceOf(ConflictException.class);

        r.confirm(d, ANALYST, T0);
        d.closeReturnFromReport(r, ANALYST, T0, TODAY.plusDays(1));
        assertThat(r.getStatus()).isEqualTo(ReturnReportStatus.CONFIRMED);
        assertThat(r.getDecidedBy()).isEqualTo(ANALYST);
        assertThat(d.getProductReturn().getStatus()).isEqualTo(ProductReturnStatus.RECEIVED);
        assertThat(d.getProductReturn().getReceivedOn()).isEqualTo(TODAY);
        assertThat(d.getProductReturn().getClosedReportId()).isEqualTo(r.getId());
        assertThat(d.getProductReturn().getClosedBy()).isEqualTo(ANALYST);
        // já tratada
        assertThatThrownBy(() -> r.confirm(d, ANALYST, T0)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> r.decline("Motivo", ANALYST, T0)).isInstanceOf(ConflictException.class);
    }

    @Test
    void reportOfAPreviousWaitCannotBeConfirmed() {
        Dispute d = awaiting(TODAY.plusDays(10));
        DisputeReturnReport r = received(d, TODAY, TODAY);
        d.awaitReturn(TODAY.plusDays(20), TODAY);
        // a prorrogação mantém o início da espera
        assertThat(d.getProductReturn().getAwaitedOn()).isEqualTo(TODAY);
        assertThat(r.isCurrentFor(d)).isFalse();
        assertThatThrownBy(() -> r.confirm(d, ANALYST, T0)).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "dispute.return_report_stale");
        assertThat(r.getStatus()).isEqualTo(ReturnReportStatus.OPEN);
    }

    @Test
    void declineNeedsAReasonAndSupersedeOnlyTouchesTheOpenOne() {
        Dispute d = awaiting(TODAY.plusDays(10));
        DisputeReturnReport r = received(d, TODAY, TODAY);
        assertThatThrownBy(() -> r.decline("  ", ANALYST, T0)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> r.decline("x".repeat(DisputeReturnReport.DECLINE_REASON_MAX + 1), ANALYST, T0))
                .isInstanceOf(BusinessRuleException.class);
        r.decline(" Produto chegou de outra empresa ", ANALYST, T0);
        assertThat(r.getStatus()).isEqualTo(ReturnReportStatus.DECLINED);
        assertThat(r.getDeclineReason()).isEqualTo("Produto chegou de outra empresa");
        assertThat(r.supersede(CREDITOR_PERSON, T0)).isFalse();
        assertThat(d.isAwaitingReturn()).isTrue();

        DisputeReturnReport second = received(d, TODAY, TODAY);
        assertThat(second.supersede(CREDITOR_PERSON, T0)).isTrue();
        assertThat(second.getStatus()).isEqualTo(ReturnReportStatus.SUPERSEDED);
    }
}
