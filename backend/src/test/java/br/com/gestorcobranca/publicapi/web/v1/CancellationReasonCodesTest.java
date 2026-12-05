package br.com.gestorcobranca.publicapi.web.v1;

import br.com.gestorcobranca.debt.domain.model.CancellationReason;
import br.com.gestorcobranca.ingestion.domain.model.LegalTerms;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Os códigos do motivo do cancelamento pertencem ao debt (decisão 1856) e são repetidos na API pública e no vocabulário
 * da carga do credor (decisões 1870 e 1871). Este teste amarra as cópias: um código novo, renomeado ou removido no debt
 * quebra aqui, e não em produção.
 */
class CancellationReasonCodesTest {

    private static final Set<String> DEBT = Arrays.stream(CancellationReason.values()).map(Enum::name)
            .collect(Collectors.toSet());

    @Test
    void publicApiAcceptsExactlyTheDebtCodes() {
        assertThat(TitleController.CANCELLATION_REASONS.replaceAll("[\\^$()]", "").split("\\|"))
                .containsExactlyInAnyOrderElementsOf(DEBT);
    }

    @Test
    void publishedContractListsExactlyTheDebtCodes() throws NoSuchFieldException {
        Schema schema = TitleController.TitleCancelRequest.class.getDeclaredField("reasonCode").getAnnotation(Schema.class);
        assertThat(schema.allowableValues()).containsExactlyInAnyOrderElementsOf(DEBT);
    }

    @Test
    void importVocabularyCoversExactlyTheDebtCodes() {
        assertThat(Set.copyOf(LegalTerms.CANCELLATION_REASONS.values())).isEqualTo(DEBT);
    }
}
