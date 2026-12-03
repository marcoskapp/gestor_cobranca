package br.com.gestorcobranca.identity.domain.service;

import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Endereço do credor no portal do credor (RS-151). */
class CreditorSiteRulesTest {

    /** Fonte única dos segmentos reservados, lida também pelo spec Angular ({@code creditor-site.spec.ts}). */
    private static final Path RESERVED_JSON = Path.of("..", "frontend", "src", "app", "creditor",
            "creditor-site-reserved.json");

    @Test
    void routeSegmentsMatchTheSharedReservedList() throws IOException {
        String[] fromFile = JsonMapper.builder().build().readValue(Files.readString(RESERVED_JSON), String[].class);
        assertThat(Arrays.stream(fromFile).collect(Collectors.toSet())).isEqualTo(CreditorSiteRules.ROUTE_SEGMENTS);
        assertThat(CreditorSiteRules.RESERVED).containsAll(BrandingRules.RESERVED).containsAll(CreditorSiteRules.ROUTE_SEGMENTS);
    }

    @Test
    void reservedRespondsTheSameGenericConflictAndFormatIsUnprocessable() {
        for (String reserved : Set.of("entrar", "inicio", "sites", "logo", "api", "admin")) {
            assertThatThrownBy(() -> CreditorSiteRules.slug(reserved)).isInstanceOf(ConflictException.class)
                    .hasFieldOrPropertyWithValue("code", "creditor_portal.site_unavailable")
                    .hasMessage("Endereço indisponível. Escolha outro.");
        }
        assertThat(CreditorSiteRules.slug(" Banco-Horizonte-7k2p ")).isEqualTo("banco-horizonte-7k2p");
        assertThatThrownBy(() -> CreditorSiteRules.slug("ab")).isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "portal.slug_invalid");
        assertThatThrownBy(() -> CreditorSiteRules.slug("banco_a")).hasFieldOrPropertyWithValue("code", "portal.slug_invalid");
        assertThatThrownBy(() -> CreditorSiteRules.slug("x".repeat(61))).hasFieldOrPropertyWithValue("code", "portal.slug_invalid");
    }

    @Test
    void suggestionIsTheNormalizedNamePlusARandomSuffix() {
        String suggestion = CreditorSiteRules.suggest("Banco Horizonte S.A. (fictício)");
        assertThat(suggestion).matches("banco-horizonte-[a-z2-9]{4}");
        assertThat(CreditorSiteRules.slug(suggestion)).isEqualTo(suggestion);
        assertThat(CreditorSiteRules.suggest("Crédito & Cia")).matches("credito-cia-[a-z2-9]{4}");
        assertThat(CreditorSiteRules.suggest("!!!")).matches("credor-[a-z2-9]{4}");
        assertThat(CreditorSiteRules.suggest("a".repeat(200))).hasSizeLessThanOrEqualTo(60);
        // sufixos diferentes: o nome sozinho não revela o endereço
        assertThat(Set.of(CreditorSiteRules.suggest("Banco"), CreditorSiteRules.suggest("Banco"),
                CreditorSiteRules.suggest("Banco"))).hasSizeGreaterThan(1);
    }
}
