package br.com.gestorcobranca.shared;

import br.com.gestorcobranca.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Catálogo do banco migrado (SEG-20261207-62): toda tabela com coluna {@code tenant_id} tem RLS ligada e forçada
 * ({@code shared.enable_tenant_rls}), salvo as exceções abaixo, cada uma com o motivo e com as colunas fixadas (coluna
 * nova numa tabela global quebra o teste e passa pela revisão de segurança: dado de assessoria fora da RLS). Toda view
 * roda com {@code security_invoker = true} (as políticas de quem consulta), salvo as listadas. Tabela nova sem RLS
 * quebra o teste: ligue a RLS na migration ou, se for de fato global, acrescente aqui com o motivo (e passe pela
 * revisão de segurança). As exceções estão também em docs/tecnico/seguranca.md (SEG-OBS-2).
 * <p>
 * Limitação: a tabela é reconhecida pela coluna {@code tenant_id}. Tabela filha sem {@code tenant_id} (isolada só pela
 * chave da tabela mãe) não é vista aqui; o desenho exige {@code tenant_id} em toda tabela de assessoria
 * (convencoes.md), e a revisão da migration confere.
 */
class TenantRlsCatalogIT extends IntegrationTest {

    /** Tabelas com {@code tenant_id} e sem RLS de propósito. */
    private static final Map<String, String> GLOBAL = Map.ofEntries(
            Map.entry("collection.dispute_link_route",
                    "rota do link seguro enviado ao credor: chega sem assessoria (só hash e ids)"),
            Map.entry("collection.dispute_reply_route", "rota da resposta por e-mail do credor: chega sem assessoria"),
            Map.entry("negotiation.term_reading_link_route",
                    "rota do link de leitura do termo: chega sem assessoria (só hash e ids)"),
            Map.entry("communication.webhook_route",
                    "rota de webhook: consultada antes de existir assessoria (chave e ids)"),
            Map.entry("payment.webhook_route", "rota de webhook: consultada antes de existir assessoria (chave e ids)"),
            Map.entry("telephony.webhook_route",
                    "rota de webhook: consultada antes de existir assessoria (chave e ids)"),
            Map.entry("portal.portal_route", "rota pública do portal do devedor: o slug resolve a assessoria"),
            Map.entry("publicapi.token_route",
                    "rota prefixo → token da API pública: consultada antes de haver assessoria"),
            Map.entry("shared.consumed_event",
                    "consumo idempotente de eventos pelos workers, que percorrem as assessorias"),
            Map.entry("shared.processing_job", "fila de jobs: o worker reivindica jobs de todas as assessorias"));

    /**
     * Colunas permitidas de cada tabela global (só rotas e controle; nunca dado pessoal nem de negócio). Valores
     * conferidos no banco migrado.
     */
    private static final Map<String, Set<String>> GLOBAL_COLUMNS = Map.ofEntries(
            Map.entry("collection.dispute_link_route",
                    Set.of("created_at", "expires_at", "request_id", "tenant_id", "token_hash")),
            Map.entry("collection.dispute_reply_route",
                    Set.of("created_at", "expires_at", "request_id", "tenant_id", "token_hash")),
            Map.entry("negotiation.term_reading_link_route", Set.of("created_at", "expires_at", "link_id", "tenant_id",
                    "token_hash")),
            Map.entry("communication.webhook_route",
                    Set.of("active", "channel_account_id", "created_at", "provider", "routing_key",
                    "tenant_id")),
            Map.entry("payment.webhook_route",
                    Set.of("active", "created_at", "pix_account_id", "provider", "routing_key",
                    "tenant_id")),
            Map.entry("telephony.webhook_route",
                    Set.of("active", "created_at", "provider", "provider_account_id", "routing_key",
                    "tenant_id")),
            Map.entry("portal.portal_route", Set.of("active", "configuration_id", "slug", "tenant_id", "updated_at")),
            Map.entry("publicapi.token_route", Set.of("created_at", "prefix", "tenant_id", "token_id")),
            Map.entry("shared.consumed_event",
                    Set.of("consumed_at", "consumer", "event_id", "event_type", "tenant_id")),
            // payload e last_error: ids e a mensagem técnica do job (minimização: sem dado pessoal)
            Map.entry("shared.processing_job",
                    Set.of("attempts", "created_at", "created_by", "dedup_key", "finished_at", "id",
                    "last_error", "locked_by", "locked_until", "payload", "priority", "run_at", "started_at", "status",
                    "tenant_id", "type")));

    /** Views sem {@code security_invoker} de propósito. */
    private static final Map<String, String> DEFINER_VIEWS = Map.of(
            "companyregistry.establishment_current", "base pública do CNPJ (Receita), sem tenant_id nem dado de assessoria");

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void todaTabelaComTenantIdTemRlsForcadaSalvoAsGlobaisListadas() {
        List<String> withoutRls = jdbc.queryForList("""
                select n.nspname || '.' || c.relname
                  from pg_class c
                  join pg_namespace n on n.oid = c.relnamespace
                  join pg_attribute a on a.attrelid = c.oid and a.attname = 'tenant_id' and not a.attisdropped
                 where c.relkind in ('r', 'p')
                   and n.nspname not in ('pg_catalog', 'information_schema')
                   and not (c.relrowsecurity and c.relforcerowsecurity)
                 order by 1""", String.class);

        assertThat(withoutRls).containsExactlyInAnyOrderElementsOf(GLOBAL.keySet());
    }

    @Test
    void tabelasGlobaisSoComAsColunasRevisadas() {
        Map<String, Set<String>> columns = new TreeMap<>();
        for (String table : GLOBAL.keySet()) {
            columns.put(table, new TreeSet<>(jdbc.queryForList("""
                    select a.attname from pg_attribute a
                     where a.attrelid = cast(? as regclass) and a.attnum > 0 and not a.attisdropped""",
                    String.class, table)));
        }

        Map<String, Set<String>> expected = new TreeMap<>();
        GLOBAL_COLUMNS.forEach((table, cols) -> expected.put(table, new TreeSet<>(cols)));
        assertThat(expected.keySet()).isEqualTo(new TreeSet<>(GLOBAL.keySet()));
        assertThat(columns).isEqualTo(expected);
    }

    @Test
    void todaViewRodaComAsPoliticasDeQuemConsulta() {
        List<String> definer = jdbc.queryForList("""
                select n.nspname || '.' || c.relname
                  from pg_class c
                  join pg_namespace n on n.oid = c.relnamespace
                 where c.relkind = 'v'
                   and n.nspname not in ('pg_catalog', 'information_schema')
                   and n.nspname not like 'pg\\_%'
                   and not coalesce(array_to_string(c.reloptions, ',') ~* 'security_invoker=(true|on|1)', false)
                 order by 1""", String.class);

        assertThat(definer).containsExactlyInAnyOrderElementsOf(DEFINER_VIEWS.keySet());
    }
}
