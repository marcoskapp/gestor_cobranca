package br.com.gestorcobranca.identity.application.service;

import br.com.gestorcobranca.shared.events.organization.TenantRegistrationCorrected;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Texto do aviso da correção do cadastro: só os campos alterados e, se mudou, o identificador novo (decisão 1802). */
class TenantRegistrationNoticeListenerTest {

    private static TenantRegistrationCorrected event(List<String> fields, String newSlug) {
        return new TenantRegistrationCorrected(UUID.randomUUID(), UUID.randomUUID(), Instant.now(), fields, newSlug);
    }

    @Test
    void listsOnlyTheChangedFieldsWithoutValues() {
        String text = TenantRegistrationNoticeListener.message(event(
                List.of(TenantRegistrationCorrected.LEGAL_NAME, TenantRegistrationCorrected.CNPJ), null));
        assertThat(text).contains("razão social e CNPJ.")
                .doesNotContain("identificador")
                .doesNotContain("nome fantasia novo")
                .contains("Governança → Trilha de auditoria");
    }

    @Test
    void newSlugIsTheOnlyValueInTheNotice() {
        String text = TenantRegistrationNoticeListener.message(event(
                List.of(TenantRegistrationCorrected.TRADE_NAME, TenantRegistrationCorrected.SLUG), "aurora-nova"));
        assertThat(text).contains("nome fantasia e identificador de acesso.")
                .contains("use agora o identificador aurora-nova")
                .contains("O nome fantasia novo passa a aparecer");
    }

    @Test
    void threeFieldsAreJoinedWithCommaAndE() {
        assertThat(TenantRegistrationNoticeListener.message(event(List.of(TenantRegistrationCorrected.LEGAL_NAME,
                TenantRegistrationCorrected.TRADE_NAME, TenantRegistrationCorrected.CNPJ), null)))
                .contains("razão social, nome fantasia e CNPJ.");
    }
}
