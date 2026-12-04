package br.com.gestorcobranca.companyregistry.application;

import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties.Provider;
import br.com.gestorcobranca.companyregistry.application.CompanyRegistryProperties.Source;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompanyRegistryPropertiesTest {

    private static Source receita(String base, String token, String path, List<String> hosts) {
        return new Source(Provider.RECEITA, base == null ? null : URI.create(base), token, path, hosts, null, null, null);
    }

    @Test
    void validReceitaConfigurationStartsWithDefaults() {
        Source source = receita(null, "Abc12345Def", null, null);
        assertThat(source.baseUrl()).hasToString("https://arquivos.receitafederal.gov.br");
        assertThat(source.path()).isEqualTo("Dados/Cadastros/CNPJ");
        assertThat(source.allowedHosts()).containsExactly("arquivos.receitafederal.gov.br");
    }

    @Test
    void refusesConfigurationThatCouldRedirectTheDownload() {
        for (String token : new String[]{null, "", "abc", "tok/../x", "tok@host", "a".repeat(65)}) {
            assertThatThrownBy(() -> receita(null, token, null, null)).as(String.valueOf(token))
                    .isInstanceOf(IllegalStateException.class);
        }
        for (String path : new String[]{"Dados/../etc", "Dados//CNPJ", "Dados/CNPJ?x=1", "Dados/%2e%2e"}) {
            assertThatThrownBy(() -> receita(null, "Abc12345Def", path, null)).as(path)
                    .isInstanceOf(IllegalStateException.class);
        }
        for (String base : new String[]{"http://arquivos.receitafederal.gov.br", "https://arquivos.receitafederal.gov.br/x",
                "https://u@arquivos.receitafederal.gov.br", "https://arquivos.receitafederal.gov.br:8443",
                "https://outro.gov.br"}) {
            assertThatThrownBy(() -> receita(base, "Abc12345Def", null, null)).as(base)
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> receita(null, "Abc12345Def", null, List.of("*.receitafederal.gov.br")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void realSourceNeverRunsWithTheFixtureThreshold() {
        Source source = receita(null, "Abc12345Def", null, null);
        assertThatThrownBy(() -> new CompanyRegistryProperties(null, source,
                new CompanyRegistryProperties.Limits(null, null, null, null, 1L), null))
                .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> new CompanyRegistryProperties(null, new Source(Provider.FIXTURE, null, null, null, null,
                null, null, null), new CompanyRegistryProperties.Limits(null, null, null, null, 1L), null))
                .doesNotThrowAnyException();
    }

    @Test
    void loaderPasswordNeverAppearsInToString() {
        var loader = new CompanyRegistryProperties.Loader(null, null, "segredo-do-loader");
        assertThat(loader.toString()).doesNotContain("segredo-do-loader");
        assertThat(loader.configured()).isTrue();
        assertThat(new CompanyRegistryProperties.Loader(null, null, " ").configured()).isFalse();
    }
}
