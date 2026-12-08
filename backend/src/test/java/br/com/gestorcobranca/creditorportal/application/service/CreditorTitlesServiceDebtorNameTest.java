package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries;
import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries.CreditorTitle;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorPaymentUseCases;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases;
import br.com.gestorcobranca.shared.domain.RetryLaterException;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.persistence.ShortLockWait;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * "Mostrar nome" (SEG-20261207-61, decisão 1924, que substituiu a 1921): a cota é consumida numa transação só dela,
 * antes da leitura do nome; o consumo é devolvido quando o titular foi anonimizado entre as leituras ou a leitura falha,
 * e mantido quando o nome é mostrado. Linha da cota presa → 429 {@code creditor_portal.busy}, sem ler o nome. Chamado
 * dentro de transação externa → {@link IllegalStateException} (a cota se juntaria a ela e ficaria travada).
 */
class CreditorTitlesServiceDebtorNameTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);

    private final CreditorTitleQueries titles = mock(CreditorTitleQueries.class);
    private final UsageQuotas quotas = mock(UsageQuotas.class);
    private final CurrentActor currentActor = mock(CurrentActor.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final Actor actor = Actor.creditor(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), CreditorRole.GESTOR.permissions());
    private final UUID titleId = UUID.randomUUID();
    private final CreditorTitlesService service = new CreditorTitlesService(titles, mock(CreditorCaseQueries.class),
            mock(CreditorAgreementQueries.class), mock(CreditorPaymentUseCases.class),
            mock(CreditorSettlementUseCases.class), quotas, mock(AccessScope.class), mock(AccessLogger.class),
            currentActor, new CreditorPortalMetrics(meters),
            Clock.fixed(Instant.parse("2026-12-07T15:00:00Z"), ZoneOffset.UTC), transactions, 100);

    @BeforeEach
    void setUp() {
        when(currentActor.get()).thenReturn(actor);
        when(transactions.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        when(titles.title(titleId)).thenReturn(Optional.of(new CreditorTitle(titleId, "T-1/1", false, null, 1,
                TODAY, BigDecimal.TEN, BigDecimal.TEN, null, "***.982.247-**", "OPEN", null, null, false, null)));
        when(quotas.consume(eq(actor.tenantId()), eq(actor.id()), eq("DEBTOR_NAME"), eq(TODAY), anyInt()))
                .thenReturn(Optional.of(1));
    }

    @Test
    void nomeMostradoMantemOConsumoQueVemAntesDaLeitura() {
        when(titles.debtorName(titleId)).thenReturn(new CreditorTitleQueries.DebtorName(false, "Fulana Ficticia"));

        assertThat(service.debtorName(titleId).name()).isEqualTo("Fulana Ficticia");

        InOrder order = inOrder(quotas, transactions, titles);
        order.verify(quotas).consume(actor.tenantId(), actor.id(), "DEBTOR_NAME", TODAY, 100);
        // a transação da cota termina antes da leitura do nome (e do registro no log de acesso, feito na leitura)
        order.verify(transactions).commit(any());
        order.verify(titles).debtorName(titleId);
        verify(quotas, never()).refund(any(), any(), any(), any());
        assertThat(meters.get("creditor_portal.title_reads").tag("operation", "debtor_name").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void titularAnonimizadoEntreAsLeiturasDevolveOConsumo() {
        when(titles.debtorName(titleId)).thenReturn(new CreditorTitleQueries.DebtorName(true, null));

        assertThat(service.debtorName(titleId).name()).isNull();

        verify(quotas).refund(actor.tenantId(), actor.id(), "DEBTOR_NAME", TODAY);
        verify(transactions, times(2)).commit(any());
        assertThat(meters.find("creditor_portal.title_reads").counter()).isNull();
    }

    @Test
    void falhaNaLeituraDoNomeDevolveOConsumoESobe() {
        when(titles.debtorName(titleId)).thenThrow(new QueryTimeoutException("statement timeout"));

        assertThatThrownBy(() -> service.debtorName(titleId)).isInstanceOf(QueryTimeoutException.class);

        verify(quotas).refund(actor.tenantId(), actor.id(), "DEBTOR_NAME", TODAY);
    }

    @Test
    void falhaNaDevolucaoNaoMudaAResposta() {
        when(titles.debtorName(titleId)).thenReturn(new CreditorTitleQueries.DebtorName(true, null));
        when(quotas.refund(any(), any(), any(), any())).thenThrow(new RetryLaterException("creditor_portal.busy", "x", 3));

        assertThat(service.debtorName(titleId).name()).isNull();
    }

    @Test
    void linhaDaCotaPresaRecusaComBusySemLerONome() {
        when(quotas.consume(any(), any(), any(), any(), anyInt()))
                .thenThrow(new RetryLaterException(UsageQuotas.BUSY_CODE, "Ocupado", ShortLockWait.SECONDS));

        assertThatThrownBy(() -> service.debtorName(titleId)).isInstanceOf(RetryLaterException.class)
                .hasFieldOrPropertyWithValue("code", "creditor_portal.busy");

        verify(titles, never()).debtorName(any());
        verify(quotas, never()).refund(any(), any(), any(), any());
        assertThat(meters.get("creditor_portal.quota.busy").tag("quota", "debtor_name").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void dentroDeTransacaoExternaFalhaAltoSemGastarACota() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatThrownBy(() -> service.debtorName(titleId)).isInstanceOf(IllegalStateException.class);

        verify(quotas, never()).consume(any(), any(), any(), any(), anyInt());
        verify(titles, never()).debtorName(any());
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }
}
