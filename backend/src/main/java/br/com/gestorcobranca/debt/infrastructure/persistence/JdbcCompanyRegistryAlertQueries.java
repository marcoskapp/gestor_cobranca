package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.application.port.out.CompanyRegistryAlertQueries;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;
import br.com.gestorcobranca.shared.pendingwork.PendingWorkRows;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Alertas da Receita abertos sob RLS da transação e com o escopo por credor no próprio SQL, na lista, no total e na
 * contagem da pendência (SEG-20261204-51): título num credor do escopo ou coobrigação vigente de um.
 */
@Component
class JdbcCompanyRegistryAlertQueries implements CompanyRegistryAlertQueries {

    /**
     * Abertos que ainda pedem revisão: devedor ativo com título em cobrança e insolvência fora do marcador. Critério e
     * escopo ({@link #scope}) repetidos em {@code analytics.src_company_registry_alert} (R__analytics_contract.sql,
     * decisão 1988): mudar aqui exige mudar lá no mesmo commit ({@code CompanyQualificationIndicatorsIT} compara).
     */
    private static final String OPEN = """
              from debt.company_registry_alert a
              join debt.debtor d on d.id = a.debtor_id
             where a.status = 'OPEN'
               and d.status = 'ACTIVE'
               and exists (select 1 from debt.debt_title t
                            where t.debtor_id = a.debtor_id and t.status in ('OPEN', 'SUSPENDED'))
               and not (a.kind = 'INSOLVENCY' and exists (
                        select 1 from debt.insolvency_proceeding p
                          join debt.debtor u on u.id = p.debtor_id
                         where p.status = 'ACTIVE'
                           and (u.id = d.id or (d.document_root_hash is not null
                                                and u.document_root_hash = d.document_root_hash))))
            """;

    private final NamedParameterJdbcTemplate jdbc;

    JdbcCompanyRegistryAlertQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public AlertRows open(Set<UUID> creditorScope, int offset, int limit) {
        if (creditorScope != null && creditorScope.isEmpty()) {
            return new AlertRows(List.of(), 0);
        }
        MapSqlParameterSource params = new MapSqlParameterSource("offset", offset).addValue("limit", limit);
        String where = OPEN + scope(creditorScope, params);
        Long total = jdbc.queryForObject("select count(*) " + where, params, Long.class);
        List<AlertRow> rows = jdbc.query("""
                select a.id, a.debtor_id, d.name, a.kind, a.situation, a.situation_date, a.branch_only,
                       a.source_snapshot, a.created_at
                """ + where + " order by a.branch_only, a.created_at, a.id offset :offset limit :limit", params,
                (rs, i) -> new AlertRow(rs.getObject("id", UUID.class), rs.getObject("debtor_id", UUID.class),
                        rs.getString("name"), rs.getString("kind"), rs.getString("situation"),
                        rs.getObject("situation_date", java.time.LocalDate.class), rs.getBoolean("branch_only"),
                        rs.getObject("source_snapshot", java.time.LocalDate.class),
                        rs.getTimestamp("created_at").toInstant()));
        return new AlertRows(rows, total == null ? 0 : total);
    }

    @Override
    public PendingWorkCount pending(Set<UUID> creditorScope) {
        if (creditorScope != null && creditorScope.isEmpty()) {
            return PendingWorkCount.NONE;
        }
        MapSqlParameterSource params = new MapSqlParameterSource();
        String sql = """
                select count(*) as total, 0 as overdue, 0 as due_today, min(a.created_at) as oldest_at,
                       null::date as next_due, case when count(*) = 1 then (array_agg(a.debtor_id))[1] end as single_id
                """ + OPEN + scope(creditorScope, params);
        return jdbc.queryForObject(sql, params, PendingWorkRows.COUNT);
    }

    private static String scope(Set<UUID> creditorScope, MapSqlParameterSource params) {
        if (creditorScope == null) {
            return "";
        }
        params.addValue("scope", creditorScope);
        return """
                 and (exists (select 1 from debt.debt_title s
                               where s.debtor_id = a.debtor_id and s.creditor_id in (:scope))
                      or exists (select 1 from debt.obligation_party o
                                  where o.debtor_id = a.debtor_id and o.ended_on is null and o.creditor_id in (:scope)))
                """;
    }
}
