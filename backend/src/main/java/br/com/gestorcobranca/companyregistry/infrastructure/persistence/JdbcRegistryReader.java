package br.com.gestorcobranca.companyregistry.infrastructure.persistence;

import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Leitura da base ativa pelo pool da aplicação ({@code app_runtime}): só a visão {@code establishment_current} e
 * {@code snapshot}. O parâmetro vai como {@code varchar[]} para a busca usar o índice da tabela ativa
 * ({@code companyregistry.md} §8).
 */
@Component
class JdbcRegistryReader implements RegistryReader {

    private static final String FIND = """
            select cnpj, registration_status, status_date, status_reason, special_status, special_status_date,
                   legal_nature, opened_on, main_cnae, reference_month, load_id
            from companyregistry.establishment_current
            where cnpj = any(cast(? as varchar[]))""";

    private static final String ACTIVE = """
            select id, reference_month, activated_at from companyregistry.snapshot where status = 'ACTIVE'""";

    private static final String DISCARDED = """
            select id, reference_month, discarded_at from companyregistry.snapshot where status = 'DISCARDED'
            order by discarded_at desc""";

    private static final String RECENT = """
            select id, reference_month, target_table, status, stats, loaded_rows, failure_step, failure_code,
                   updated_at, discovered_at, staged_at, validated_at, activated_at, retired_at, discarded_at
            from companyregistry.snapshot order by reference_month desc, created_at desc limit ?""";

    private static final String BY_ID = """
            select id, reference_month, target_table, status, stats, loaded_rows, failure_step, failure_code,
                   updated_at, discovered_at, staged_at, validated_at, activated_at, retired_at, discarded_at
            from companyregistry.snapshot where id = ?""";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Long>> STATS = new TypeReference<>() { };

    private final JdbcTemplate jdbc;

    JdbcRegistryReader(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public List<Row> find(Collection<String> cnpjs) {
        if (cnpjs.isEmpty()) {
            return List.of();
        }
        return jdbc.execute((Connection connection) -> {
            Array array = connection.createArrayOf("varchar", cnpjs.toArray());
            try (PreparedStatement statement = connection.prepareStatement(FIND)) {
                statement.setArray(1, array);
                List<Row> rows = new ArrayList<>();
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new Row(rs.getString("cnpj"), rs.getInt("registration_status"),
                                date(rs, "status_date"), integer(rs, "status_reason"), rs.getString("special_status"),
                                date(rs, "special_status_date"), integer(rs, "legal_nature"), date(rs, "opened_on"),
                                integer(rs, "main_cnae"), YearMonth.from(rs.getDate("reference_month").toLocalDate()),
                                rs.getObject("load_id", UUID.class)));
                    }
                }
                return rows;
            } finally {
                array.free();
            }
        });
    }

    @Override
    public Optional<Active> active() {
        return jdbc.query(ACTIVE, rs -> rs.next()
                ? Optional.of(new Active(YearMonth.from(rs.getDate("reference_month").toLocalDate()),
                        rs.getTimestamp("activated_at").toInstant(), rs.getObject("id", UUID.class)))
                : Optional.empty());
    }

    @Override
    public List<Discarded> discarded() {
        return jdbc.query(DISCARDED, (rs, n) -> new Discarded(rs.getObject("id", UUID.class),
                YearMonth.from(rs.getDate("reference_month").toLocalDate()), instant(rs, "discarded_at")));
    }

    @Override
    public List<SnapshotRow> recent(int limit) {
        return jdbc.query(RECENT, this::snapshotRow, limit);
    }

    @Override
    public Optional<SnapshotRow> snapshot(UUID id) {
        return jdbc.query(BY_ID, this::snapshotRow, id).stream().findFirst();
    }

    private SnapshotRow snapshotRow(ResultSet rs, int n) throws SQLException {
        long loaded = rs.getLong("loaded_rows");
        Long loadedRows = rs.wasNull() ? null : loaded;
        return new SnapshotRow(rs.getObject("id", UUID.class),
                YearMonth.from(rs.getDate("reference_month").toLocalDate()), rs.getString("target_table"),
                rs.getString("status"), JSON.readValue(rs.getString("stats"), STATS), loadedRows,
                rs.getString("failure_step"), rs.getString("failure_code"), instant(rs, "updated_at"),
                instant(rs, "discovered_at"), instant(rs, "staged_at"), instant(rs, "validated_at"), instant(rs, "activated_at"),
                instant(rs, "retired_at"), instant(rs, "discarded_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        Date value = rs.getDate(column);
        return value == null ? null : value.toLocalDate();
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

}
