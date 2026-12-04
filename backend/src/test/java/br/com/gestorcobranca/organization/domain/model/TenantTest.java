package br.com.gestorcobranca.organization.domain.model;

import br.com.gestorcobranca.shared.domain.DomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cadastro da assessoria: CNPJ só CNPJ, identificador com formato e reservados, plataforma imutável por aqui. */
class TenantTest {

    private static final String CNPJ = "11.222.333/0001-81";

    @Test
    void cnpjIsNormalizedToDigits() {
        assertThat(new Tenant("aurora", "Aurora Ltda", "Aurora", CNPJ, false).getCnpj()).isEqualTo("11222333000181");
    }

    @ParameterizedTest
    @ValueSource(strings = {"529.982.247-25", "52998224725", "11.222.333/0001-80", "11.ABC.333/0001-81", "abc"})
    void rejectsCpfInvalidCnpjAndLetters(String cnpj) {
        assertCode(() -> new Tenant("aurora", "Aurora Ltda", "Aurora", cnpj, false), "document.invalid");
    }

    @Test
    void cnpjIsRequired() {
        assertCode(() -> new Tenant("aurora", "Aurora Ltda", "Aurora", " ", false), "document.required");
    }

    @ParameterizedTest
    @ValueSource(strings = {"plataforma", "credor", "api", "entrar"})
    void reservedSlugsAreRefusedForAgencies(String slug) {
        assertCode(() -> new Tenant(slug, "Aurora Ltda", "Aurora", CNPJ, false), "tenant.slug_reserved");
        Tenant tenant = new Tenant("aurora", "Aurora Ltda", "Aurora", CNPJ, false);
        assertCode(() -> tenant.changeSlug(slug), "tenant.slug_reserved");
    }

    @Test
    void thePlatformKeepsItsSlugAndRegistration() {
        Tenant platform = new Tenant("plataforma", "Plataforma", "Plataforma", CNPJ, true);
        assertCode(() -> platform.changeSlug("outra"), "tenant.platform_immutable");
        assertCode(() -> platform.correctRegistration("Outra", "Outra", CNPJ), "tenant.platform_immutable");
    }

    @Test
    void correctsRegistrationAndSlug() {
        Tenant tenant = new Tenant("aurora", "Aurora Ltda", "Aurora", CNPJ, false);
        tenant.correctRegistration(" Aurora Cobranças Ltda ", " Aurora Cobranças ", "45.997.418/0001-53");
        tenant.changeSlug("aurora-cobrancas");
        assertThat(tenant.getLegalName()).isEqualTo("Aurora Cobranças Ltda");
        assertThat(tenant.getTradeName()).isEqualTo("Aurora Cobranças");
        assertThat(tenant.getCnpj()).isEqualTo("45997418000153");
        assertThat(tenant.getSlug()).isEqualTo("aurora-cobrancas");
        assertCode(() -> tenant.changeSlug("Com Espaço"), "tenant.slug_invalid");
        assertCode(() -> tenant.correctRegistration("Aurora", "Aurora", "529.982.247-25"), "document.invalid");
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String code) {
        assertThatThrownBy(action).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(code));
    }
}
