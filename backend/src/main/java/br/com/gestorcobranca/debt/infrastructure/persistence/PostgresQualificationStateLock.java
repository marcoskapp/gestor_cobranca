package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.application.port.out.QualificationStateLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** {@code pg_advisory_xact_lock} com chave no namespace do módulo (o id do devedor é único entre assessorias). */
@Component
class PostgresQualificationStateLock implements QualificationStateLock {

    private final JdbcTemplate jdbc;

    PostgresQualificationStateLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID debtorId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "debt.qualification_state:" + debtorId);
    }
}
