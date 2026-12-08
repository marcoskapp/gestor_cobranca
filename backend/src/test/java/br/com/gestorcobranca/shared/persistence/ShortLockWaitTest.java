package br.com.gestorcobranca.shared.persistence;

import br.com.gestorcobranca.shared.domain.RetryLaterException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** {@link ShortLockWait}: exige transação, aplica e restaura o {@code lock_timeout}, e traduz o 55P03 em 429. */
class ShortLockWaitTest {

    private static final String SET = "select set_config('lock_timeout', :timeout, true)";
    private static final String RESTORE = "select set_config('lock_timeout', :previous, true)";

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ShortLockWait wait = new ShortLockWait(jdbc);

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void semTransacaoFalhaAltoSemTocarNoBanco() {
        assertThatThrownBy(() -> wait.run("x.busy", "Ocupado", () -> 1))
                .isInstanceOf(IllegalStateException.class);
        verify(jdbc, never()).queryForObject(any(String.class), any(MapSqlParameterSource.class), eq(String.class));
    }

    @Test
    void aplicaTresSegundosRodaAInstrucaoERestauraOValorAnterior() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.queryForObject(eq("select current_setting('lock_timeout')"), any(MapSqlParameterSource.class),
                eq(String.class))).thenReturn("0");

        assertThat(wait.run("x.busy", "Ocupado", () -> 42)).isEqualTo(42);

        InOrder order = inOrder(jdbc);
        order.verify(jdbc).queryForObject(eq("select current_setting('lock_timeout')"), any(MapSqlParameterSource.class),
                eq(String.class));
        order.verify(jdbc).queryForObject(eq(SET), argThat((MapSqlParameterSource p) -> "3s".equals(p.getValue("timeout"))),
                eq(String.class));
        order.verify(jdbc).queryForObject(eq(RESTORE), argThat((MapSqlParameterSource p) -> "0".equals(p.getValue("previous"))),
                eq(String.class));
    }

    @Test
    void travaEsgotadaVira429ComOCodigoDoChamadorSemRestaurar() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        PessimisticLockingFailureException timeout = new PessimisticLockingFailureException("lock",
                new SQLException("canceling statement due to lock timeout", "55P03"));

        assertThatThrownBy(() -> wait.run("creditor_request.busy", "Muitos envios", () -> {
            throw timeout;
        })).isInstanceOfSatisfying(RetryLaterException.class, e -> {
            assertThat(e.code()).isEqualTo("creditor_request.busy");
            assertThat(e.getMessage()).isEqualTo("Muitos envios");
            assertThat(e.retryAfterSeconds()).isEqualTo(ShortLockWait.SECONDS);
        });
        // a transação abortada descarta o set_config local no rollback
        verify(jdbc, never()).queryForObject(eq(RESTORE), any(MapSqlParameterSource.class), eq(String.class));
    }

    @Test
    void excecaoQueNaoVemDoBancoRestauraOValorAnterior() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.queryForObject(eq("select current_setting('lock_timeout')"), any(MapSqlParameterSource.class),
                eq(String.class))).thenReturn("0");
        IllegalArgumentException mapping = new IllegalArgumentException("valor inesperado");

        assertThatThrownBy(() -> wait.run("x.busy", "Ocupado", () -> {
            throw mapping;
        })).isSameAs(mapping);
        // o chamador pode capturar e seguir na mesma transação: ela não fica com a espera curta
        verify(jdbc).queryForObject(eq(RESTORE), argThat((MapSqlParameterSource p) -> "0".equals(p.getValue("previous"))),
                eq(String.class));
    }

    @Test
    void outroErroDoBancoSegueComoEra() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        DataIntegrityViolationException other = new DataIntegrityViolationException("x",
                new SQLException("duplicate", "23505"));

        assertThatThrownBy(() -> wait.run("x.busy", "Ocupado", () -> {
            throw other;
        })).isSameAs(other);
    }
}
