package br.com.gestorcobranca.companyregistry.infrastructure.persistence;

import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Leitura da base ativa pelo pool da aplicação ({@code app_runtime}): só a visão {@code establishment_current} e
 * {@code snapshot}. O parâmetro vai como {@code varchar[]} para a busca usar o índice da tabela ativa
 * ({@code companyregistry.md} §8).
 */
@Component
class JdbcRegistryReader implements RegistryReader {

    private static final String FIND = """
            select cnpj, registration_status, status_date, status_reason, special_status, special_status_date,
                   legal_nature, opened_on, main_cnae, reference_month
            from companyregistry.establishment_current
            where cnpj = any(cast(? as varchar[]))""";

    private static final String ACTIVE = """
            select reference_month, activated_at from companyregistry.snapshot where status = 'ACTIVE'""";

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
                                integer(rs, "main_cnae"), YearMonth.from(rs.getDate("reference_month").toLocalDate())));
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
                        rs.getTimestamp("activated_at").toInstant()))
                : Optional.empty());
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
