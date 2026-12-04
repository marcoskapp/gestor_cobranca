package br.com.gestorcobranca.payment.domain.service;

import br.com.gestorcobranca.shared.net.OutboundAddressRules;

import java.net.InetAddress;
import java.util.List;
import java.util.Locale;

/**
 * Regras para os endereços de PSP informados pela assessoria (URL da API Pix e do token OAuth2). Evitam
 * que a aplicação seja usada para alcançar serviços internos (SSRF) — a VPC, o próprio host ou o serviço
 * de metadados da instância — e permitem restringir os PSPs a uma lista de hosts conhecidos.
 */
public final class PixEndpointRules {

    private PixEndpointRules() {
    }

    /**
     * Endereço que não pode ser destino de chamada a PSP: a regra comum de {@link OutboundAddressRules#isInternal}
     * (privado, loopback, link-local, metadados, CGNAT, reservado e IPv4 embutido em IPv6).
     */
    public static boolean isInternal(InetAddress address) {
        return OutboundAddressRules.isInternal(address);
    }

    /**
     * @param patterns hosts exatos ou curingas de subdomínio ({@code *.psp.com.br}); vazio = qualquer host
     */
    public static boolean hostAllowed(String host, List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return true;
        }
        String h = host.toLowerCase(Locale.ROOT);
        for (String pattern : patterns) {
            String p = pattern.toLowerCase(Locale.ROOT);
            if (p.startsWith("*.") ? h.endsWith(p.substring(1)) && h.length() > p.length() - 1 : h.equals(p)) {
                return true;
            }
        }
        return false;
    }

    /** Host escrito como IP literal (v4 ou v6 entre colchetes). */
    public static boolean isIpLiteral(String host) {
        return host.startsWith("[") || host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
    }
}
