package br.com.gestorcobranca.shared.persistence;

import br.com.gestorcobranca.shared.domain.RetryLaterException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.SQLException;
import java.util.function.Supplier;

/**
 * Espera curta por trava ({@code lock_timeout} de {@value #SECONDS} s) só durante uma instrução, na transação corrente
 * (SEG-20261205-77, SEG-20261207-61): quem não consegue a linha ou a trava no prazo recebe
 * {@link RetryLaterException} (429 com {@code Retry-After} de {@value #SECONDS} s e o código do chamador) em vez de
 * prender a conexão do pool. Usada pela trava do envio do credor ({@code creditorrequest}) e pela cota diária do
 * "Mostrar nome" ({@code creditorportal}).
 * <p>
 * Exige transação ativa (fora dela o {@code set_config} local não valeria para a instrução seguinte): sem transação,
 * {@link IllegalStateException}. O valor anterior do {@code lock_timeout} volta depois da instrução, porque a trava do
 * envio roda dentro da transação do envio, que continua com outras instruções (decisão 1930); também volta quando a
 * instrução lança exceção que não vem do banco (o chamador pode capturá-la e seguir na transação). No erro do banco não
 * é preciso restaurar — a transação já está abortada e o rollback descarta o {@code set_config} local. O esgotamento é
 * reconhecido pelo SQLSTATE 55P03 ({@code lock_not_available}) da causa: o tradutor padrão do Spring não o converte em
 * {@code PessimisticLockingFailureException} (SEG-20261207-60).
 */
@Component
public class ShortLockWait {

    /** Espera máxima pela trava e o {@code Retry-After} devolvido, em segundos. */
    public static final int SECONDS = 3;
    static final String LOCK_NOT_AVAILABLE = "55P03";

    private final NamedParameterJdbcTemplate jdbc;

    ShortLockWait(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Roda {@code statement} com a espera curta.
     *
     * @param busyCode código estável do 429 (ex.: {@code creditor_request.busy})
     * @param message  texto para o usuário quando a espera se esgota
     * @throws RetryLaterException   espera esgotada (SQLSTATE 55P03)
     * @throws IllegalStateException sem transação ativa
     */
    public <T> T run(String busyCode, String message, Supplier<T> statement) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("lock_timeout local exige transação ativa");
        }
        String previous = jdbc.queryForObject("select current_setting('lock_timeout')", new MapSqlParameterSource(),
                String.class);
        jdbc.queryForObject("select set_config('lock_timeout', :timeout, true)",
                new MapSqlParameterSource("timeout", SECONDS + "s"), String.class);
        boolean aborted = false;
        try {
            return statement.get();
        } catch (DataAccessException e) {
            // erro do banco: a transação está abortada e o rollback descarta o set_config local
            aborted = true;
            if (e.getMostSpecificCause() instanceof SQLException cause && LOCK_NOT_AVAILABLE.equals(cause.getSQLState())) {
                throw new RetryLaterException(busyCode, message, SECONDS);
            }
            throw e;
        } finally {
            // sucesso ou exceção que não vem do banco (o chamador pode seguir na mesma transação): volta o valor anterior
            if (!aborted) {
                jdbc.queryForObject("select set_config('lock_timeout', :previous, true)",
                        new MapSqlParameterSource("previous", previous), String.class);
            }
        }
    }
}
