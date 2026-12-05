package br.com.gestorcobranca.ingestion.domain.service;

import br.com.gestorcobranca.ingestion.domain.model.CanonicalField;
import br.com.gestorcobranca.ingestion.domain.model.LegalTerms;
import br.com.gestorcobranca.ingestion.domain.model.ParsedRow;
import br.com.gestorcobranca.ingestion.domain.model.RowIssue;
import br.com.gestorcobranca.ingestion.domain.model.SourceRow;
import br.com.gestorcobranca.ingestion.domain.model.TitleSituation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;

import static br.com.gestorcobranca.ingestion.domain.model.CanonicalField.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Motivo do cancelamento informado pelo credor na carga ({@code motivo_cancelamento}, devolução B2B fase B3, decisão
 * 1870): termos usuais em português e os próprios códigos; dado complementar, logo problema é aviso e o motivo é
 * ignorado; só vale com a situação CANCELADO.
 */
class RowValidatorCancellationReasonTest {

    private final RowValidator validator = new RowValidator(LocalDate.of(2026, 12, 5));

    private static Map<CanonicalField, String> row(String situation, String reason) {
        Map<CanonicalField, String> values = new EnumMap<>(CanonicalField.class);
        values.put(DEBTOR_DOCUMENT, "529.982.247-25");
        values.put(DEBTOR_NAME, "Maria Fictícia");
        values.put(TITLE_EXTERNAL_ID, "T-1");
        values.put(DUE_DATE, "10/03/2026");
        values.put(PRINCIPAL_AMOUNT, "100,00");
        if (situation != null) {
            values.put(TITLE_SITUATION, situation);
        }
        if (reason != null) {
            values.put(CANCELLATION_REASON, reason);
        }
        return values;
    }

    @ParameterizedTest
    @CsvSource({
            "devolucao, PRODUCT_RETURN", "Devolução do produto, PRODUCT_RETURN", "DEVOLUÇÃO DE MERCADORIA, PRODUCT_RETURN",
            "pago ao credor, PAID_TO_CREDITOR", "Pago direto, PAID_TO_CREDITOR",
            "erro de cadastro, REGISTRATION_ERROR", "Erro cadastral, REGISTRATION_ERROR",
            "acordo, CREDITOR_AGREEMENT", "Acordo com o credor, CREDITOR_AGREEMENT",
            "contestacao procedente, DISPUTE_UPHELD", "Contestação procedente, DISPUTE_UPHELD",
            "outro, OTHER", "Outros, OTHER",
            "PRODUCT_RETURN, PRODUCT_RETURN", "paid_to_creditor, PAID_TO_CREDITOR", "dispute upheld, DISPUTE_UPHELD"})
    void acceptsUsualTermsAndTheCodes(String raw, String code) {
        assertThat(LegalTerms.parse(LegalTerms.CANCELLATION_REASONS, raw)).contains(code);
        RowValidation result = validator.validate(new SourceRow(2, row("CANCELADO", raw)), null);
        ParsedRow parsed = result.valid().orElseThrow();
        assertThat(parsed.situation()).isEqualTo(TitleSituation.CANCELLED);
        assertThat(parsed.cancellationReason()).isEqualTo(code);
        assertThat(result.issues()).isEmpty();
    }

    @Test
    void unknownReasonIsAWarningAndTheTitleIsStillReported() {
        RowValidation result = validator.validate(new SourceRow(2, row("baixado", "não sei")), null);
        ParsedRow parsed = result.valid().orElseThrow();
        assertThat(parsed.situation()).isEqualTo(TitleSituation.CANCELLED);
        assertThat(parsed.cancellationReason()).isNull();
        assertThat(result.issues()).extracting(RowIssue::code, RowIssue::severity)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("row.cancellation_reason_invalid",
                        br.com.gestorcobranca.ingestion.domain.model.IssueSeverity.WARNING));
        assertThat(result.issues().getFirst().valueExcerpt()).isNull();
    }

    @Test
    void reasonOnlyCountsWithTheCancelledSituation() {
        for (String situation : new String[]{"PAGO", "ATIVO", null}) {
            RowValidation result = validator.validate(new SourceRow(2, row(situation, "devolucao")), null);
            assertThat(result.valid().orElseThrow().cancellationReason()).isNull();
            assertThat(result.issues()).extracting(RowIssue::code)
                    .containsExactly("row.cancellation_reason_without_cancelled");
        }
        // situação inválida já é erro da linha: sem aviso a mais sobre o motivo
        RowValidation invalid = validator.validate(new SourceRow(2, row("encerrado", "devolucao")), null);
        assertThat(invalid.valid()).isEmpty();
        assertThat(invalid.issues()).extracting(RowIssue::code).containsExactly("row.situation_invalid");
    }

    @Test
    void emptyReasonIsNotInformed() {
        RowValidation result = validator.validate(new SourceRow(2, row("CANCELADO", null)), null);
        assertThat(result.valid().orElseThrow().cancellationReason()).isNull();
        assertThat(result.issues()).isEmpty();
    }
}
