package br.com.gestorcobranca.companyregistry.infrastructure.persistence;

import br.com.gestorcobranca.companyregistry.application.port.out.OperationRequests;
import br.com.gestorcobranca.companyregistry.domain.model.OperationAction;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Pedidos da plataforma pelo pool da aplicação ({@code app_runtime}: só insert e select). O insert participa da
 * transação de quem pede, junto com a auditoria; a unicidade do pendente fica no índice parcial do banco.
 */
@Component
class JdbcOperationRequests implements OperationRequests {

    private static final String COLUMNS = """
            id, action, snapshot_id, requested_by, requested_at, expires_at, status, result_code, applied_at""";

    private static final RowMapper<Record> MAPPER = (rs, n) -> new Record(rs.getObject("id", UUID.class),
            OperationAction.valueOf(rs.getString("action")), rs.getObject("snapshot_id", UUID.class),
            rs.getObject("requested_by", UUID.class), rs.getTimestamp("requested_at").toInstant(),
            rs.getTimestamp("expires_at").toInstant(), Status.valueOf(rs.getString("status")),
            rs.getString("result_code") == null ? null : OperationResult.valueOf(rs.getString("result_code")),
            rs.getTimestamp("applied_at") == null ? null : rs.getTimestamp("applied_at").toInstant());

    private final JdbcTemplate jdbc;

    JdbcOperationRequests(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public boolean hasPending() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from companyregistry.operation_request where status = 'PENDING')",
                Boolean.class));
    }

    @Override
    public boolean insert(OperationRequest request) {
        try {
            jdbc.update("""
                    insert into companyregistry.operation_request (id, action, snapshot_id, expected_updated_at,
                        requested_by, requested_at, mfa_verified_at, expires_at, status)
                    values (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')""",
                    request.id(), request.action().name(), request.snapshotId(),
                    Timestamp.from(request.expectedUpdatedAt()), request.requestedBy(),
                    Timestamp.from(request.requestedAt()), Timestamp.from(request.mfaVerifiedAt()),
                    Timestamp.from(request.expiresAt()));
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    @Override
    public List<Record> recent(int limit) {
        return jdbc.query("select " + COLUMNS + " from companyregistry.operation_request order by requested_at desc limit ?",
                MAPPER, limit);
    }

    @Override
    public Optional<Record> find(UUID id) {
        return jdbc.query("select " + COLUMNS + " from companyregistry.operation_request where id = ?", MAPPER, id)
                .stream().findFirst();
    }
}
