package br.com.gestorcobranca.shared.net;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;

/**
 * Regras puras para chamadas de saída a serviços externos (SSRF): endereços que nunca podem ser destino e lista
 * estrita de hosts. Cada módulo mantém a própria guarda (métricas, exceção, momento da conferência); aqui ficam só as
 * regras comuns ({@code docs/tecnico/desenho/companyregistry.md} §2; Pix em {@code PixEndpointRules}).
 */
public final class OutboundAddressRules {

    private OutboundAddressRules() {
    }

    /**
     * Endereço que não pode ser destino de chamada externa: qualquer-local, loopback, link-local (inclui metadados
     * 169.254.169.254 e fd00:ec2::254), privado (RFC 1918, ULA fc00::/7), CGNAT 100.64/10, multicast, "este host"
     * 0/8, benchmark 198.18/15, IETF 192.0.0/24, reservado 240/4 e IPv4 embutido em IPv6 — mapeado/compatível,
     * NAT64 ({@code 64:ff9b::/96}), 6to4 ({@code 2002::/16}) e Teredo ({@code 2001::/32}), conferido pelo IPv4 de
     * dentro (SEG-20261204-44).
     */
    public static boolean isInternal(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xFF;
            int second = b[1] & 0xFF;
            return first == 0 || first >= 240
                    || (first == 100 && second >= 64 && second <= 127)
                    || (first == 198 && (second == 18 || second == 19))
                    || (first == 192 && second == 0 && (b[2] & 0xFF) == 0);
        }
        if (address instanceof Inet6Address) {
            int first = b[0] & 0xFF;
            if ((first & 0xFE) == 0xFC) {
                return true; // fc00::/7 (inclui fd00:ec2::254, metadados IPv6 da AWS)
            }
            if (zeros(b, 0, 10) && ((b[10] == 0 && b[11] == 0) || (b[10] == (byte) 0xFF && b[11] == (byte) 0xFF))) {
                return embeddedIsInternal(b[12], b[13], b[14], b[15]);
            }
            // NAT64 bem conhecido 64:ff9b::/96
            if (b[0] == 0x00 && b[1] == 0x64 && b[2] == (byte) 0xFF && b[3] == (byte) 0x9B && zeros(b, 4, 12)) {
                return embeddedIsInternal(b[12], b[13], b[14], b[15]);
            }
            // 6to4 2002:AABB:CCDD::/48 — o IPv4 está nos bytes 2 a 5
            if (b[0] == 0x20 && b[1] == 0x02) {
                return embeddedIsInternal(b[2], b[3], b[4], b[5]);
            }
            // Teredo 2001:0000::/32 — o IPv4 do cliente está invertido nos últimos 4 bytes
            if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0 && b[3] == 0) {
                return embeddedIsInternal((byte) ~b[12], (byte) ~b[13], (byte) ~b[14], (byte) ~b[15]);
            }
        }
        return false;
    }

    /** Lista estrita: host igual (sem curinga, sem diferenciar maiúsculas) a um dos permitidos; lista vazia recusa. */
    public static boolean hostAllowedStrict(String host, List<String> allowedHosts) {
        if (host == null || allowedHosts == null || allowedHosts.isEmpty()) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        for (String allowed : allowedHosts) {
            if (allowed != null && h.equals(allowed.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static boolean zeros(byte[] b, int from, int to) {
        for (int i = from; i < to; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean embeddedIsInternal(byte a, byte b, byte c, byte d) {
        try {
            return isInternal(InetAddress.getByAddress(new byte[]{a, b, c, d}));
        } catch (UnknownHostException e) {
            return true;
        }
    }
}
