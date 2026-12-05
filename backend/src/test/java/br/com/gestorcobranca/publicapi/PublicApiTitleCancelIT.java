package br.com.gestorcobranca.publicapi;

import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.TitleRecord;
import br.com.gestorcobranca.publicapi.application.port.in.IssueIntegrationToken.IssuedToken;
import br.com.gestorcobranca.shared.domain.Ids;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Motivo padronizado do cancelamento pela API pública (devolução B2B fase B3, decisão 1871): {@code reasonCode}
 * opcional em {@code POST /titles/{id}/cancel}, gravado e auditado como na tela, e {@code cancellationReasonCode} na
 * resposta (nulo sem código). Valor fora da lista é recusado com 400 antes de qualquer gravação.
 */
class PublicApiTitleCancelIT extends PublicApiTestSupport {

    @Autowired
    DebtIngestionPort ingestion;

    @Test
    void cancelAcceptsTheOptionalStandardReasonAndExposesIt() throws Exception {
        IssuedToken token = issue(creditorA, Set.of("titles:read", "titles:write"), null, List.of());
        UUID withCode = titleOfNewDebtor(31);
        UUID withoutCode = titleOfNewDebtor(32);

        HttpResponse<String> invalid = cancel(token, withCode, "{\"reason\":\"Devolução aceita\",\"reasonCode\":\"RETURN\"}");
        assertThat(invalid.statusCode()).as(invalid.body()).isEqualTo(400);
        assertThat(system(() -> jdbc.queryForObject("select status from debt.debt_title where id = ?", String.class,
                withCode))).isEqualTo("OPEN");

        HttpResponse<String> coded = cancel(token, withCode,
                "{\"reason\":\"Devolução do produto aceita\",\"reasonCode\":\"PRODUCT_RETURN\"}");
        assertThat(coded.statusCode()).as(coded.body()).isEqualTo(200);
        Map<String, Object> body = body(coded);
        assertThat(body).containsEntry("status", "CANCELLED").containsEntry("cancellationReasonCode", "PRODUCT_RETURN");
        assertThat(system(() -> jdbc.queryForObject("select cancellation_reason_code from debt.debt_title where id = ?",
                String.class, withCode))).isEqualTo("PRODUCT_RETURN");
        assertThat(system(() -> jdbc.queryForObject("select count(*) from shared.audit_event where entity_id = ? "
                + "and action = 'debt_title.cancelled' and after_state ->> 'cancellationReasonCode' = 'PRODUCT_RETURN'", Long.class,
                withCode))).isEqualTo(1);

        HttpResponse<String> plain = cancel(token, withoutCode, "{\"reason\":\"Título enviado em duplicidade\"}");
        assertThat(plain.statusCode()).as(plain.body()).isEqualTo(200);
        assertThat(body(plain)).containsEntry("status", "CANCELLED").containsEntry("cancellationReasonCode", null);

        HttpResponse<String> read = get("/public-api/v1/titles/" + withCode, token.token());
        assertThat(body(read)).containsEntry("cancellationReasonCode", "PRODUCT_RETURN");
    }

    @Test
    void cancelOfAnotherCreditorsTitleIsNotFoundAndChangesNothing() throws Exception {
        IssuedToken tokenB = issue(creditorB, Set.of("titles:read", "titles:write"), null, List.of());
        UUID titleOfA = titleOfNewDebtor(33);

        HttpResponse<String> response = cancel(tokenB, titleOfA,
                "{\"reason\":\"Devolução do produto aceita\",\"reasonCode\":\"PRODUCT_RETURN\"}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(404);
        assertThat(system(() -> jdbc.queryForObject("select status from debt.debt_title where id = ?", String.class,
                titleOfA))).isEqualTo("OPEN");
    }

    private HttpResponse<String> cancel(IssuedToken token, UUID titleId, String json) throws Exception {
        return call("POST", "/public-api/v1/titles/" + titleId + "/cancel", token.token(), json, Map.of());
    }

    private UUID titleOfNewDebtor(int seed) {
        return system(() -> {
            UUID debtor = ingestion.upsertDebtor(new DebtorRecord(cpf(seed), "Devedora Fictícia " + seed,
                    LocalDate.of(1980, 1, 1), List.of(), null)).id();
            return ingestion.upsertTitle(new TitleRecord(creditorA, portfolioA, debtor, "T-CANCEL-" + seed, null, 1,
                    LocalDate.of(2026, 3, 10), new BigDecimal("1000.00"), null, null), Ids.newId()).id();
        });
    }

    private static String cpf(int seed) {
        String base = "%09d".formatted(300_000_000 + seed * 7);
        int d1 = digit(base, 10);
        int d2 = digit(base + d1, 11);
        return base + d1 + d2;
    }

    private static int digit(String digits, int weight) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            sum += (digits.charAt(i) - '0') * (weight - i);
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
