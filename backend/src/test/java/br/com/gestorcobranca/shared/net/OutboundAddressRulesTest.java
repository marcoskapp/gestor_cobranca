package br.com.gestorcobranca.shared.net;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OutboundAddressRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1", "192.168.1.1", "100.64.0.1",
            "0.0.0.0", "240.0.0.1", "::1", "fd00:ec2::254", "fe80::1", "::ffff:169.254.169.254",
            "64:ff9b::a9fe:a9fe", "64:ff9b::a00:1", "2002:a9fe:a9fe::", "2002:0a00:0001::1",
            "2001:0000:4136:e378:8000:63bf:5601:5601"})
    void internalAddressesAreRefused(String literal) throws Exception {
        assertThat(OutboundAddressRules.isInternal(InetAddress.getByName(literal))).as(literal).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"161.148.164.31", "8.8.8.8", "2001:4860:4860::8888", "64:ff9b::808:808", "2002:0808:0808::1"})
    void publicAddressesAreAllowed(String literal) throws Exception {
        assertThat(OutboundAddressRules.isInternal(InetAddress.getByName(literal))).as(literal).isFalse();
    }

    @Test
    void strictListRefusesWhenEmptyAndNeverMatchesWildcards() {
        assertThat(OutboundAddressRules.hostAllowedStrict("arquivos.receitafederal.gov.br", List.of())).isFalse();
        assertThat(OutboundAddressRules.hostAllowedStrict("arquivos.receitafederal.gov.br", null)).isFalse();
        assertThat(OutboundAddressRules.hostAllowedStrict("ARQUIVOS.receitafederal.gov.br",
                List.of("arquivos.receitafederal.gov.br"))).isTrue();
        assertThat(OutboundAddressRules.hostAllowedStrict("x.receitafederal.gov.br", List.of("*.receitafederal.gov.br")))
                .isFalse();
        assertThat(OutboundAddressRules.hostAllowedStrict("arquivos.receitafederal.gov.br.evil.test",
                List.of("arquivos.receitafederal.gov.br"))).isFalse();
    }
}
