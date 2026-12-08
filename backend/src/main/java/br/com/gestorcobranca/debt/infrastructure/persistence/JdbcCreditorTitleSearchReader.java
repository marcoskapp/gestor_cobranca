package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.application.port.out.CreditorTitleSearchReader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Busca exata do portal do credor (Portal 2): o número do título ({@code uk_debt_title_external}) ou do contrato de
 * origem ({@code uk_origin_contract_external}, depois {@code ix_debt_title_contract}), sempre com o credor; a RLS limita
 * ao tenant corrente. Devedor anonimizado fica de fora (a referência dele já foi trocada, decisão 1476, mas o filtro
 * cobre a janela até a troca). Paginação por chave ({@code due_date}, {@code id}).
 */
@Component
class JdbcCreditorTitleSearchReader implements CreditorTitleSearchReader {

    private static final String SQL = """
            select t.id
              from debt.debt_title t
              join debt.debtor d on d.id = t.debtor_id
             where t.creditor_id = :creditorId
               and d.status <> 'ANONYMIZED'
               and t.id in (select x.id from debt.debt_title x
                             where x.creditor_id = :creditorId and x.external_id = :term
                            union
                            select x.id from debt.origin_contract c
                              join debt.debt_title x on x.origin_contract_id = c.id
                             where c.creditor_id = :creditorId and c.external_id = :term)
               and (cast(:portfolioId as uuid) is null or t.portfolio_id = cast(:portfolioId as uuid))
               and (cast(:afterDue as date) is null
                    or (t.due_date, t.id) > (cast(:afterDue as date), cast(:afterId as uuid)))
             order by t.due_date, t.id
             limit :limit
            """;

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCreditorTitleSearchReader(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> find(UUID creditorId, String externalId, UUID portfolioId, LocalDate afterDue, UUID afterId,
                           int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("creditorId", creditorId)
                .addValue("term", externalId)
                .addValue("portfolioId", portfolioId, Types.OTHER)
                .addValue("afterDue", afterDue, Types.DATE)
                .addValue("afterId", afterId, Types.OTHER)
                .addValue("limit", limit);
        return jdbc.query(SQL, params, (rs, i) -> rs.getObject(1, UUID.class));
    }
}
