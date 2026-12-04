package br.com.gestorcobranca.companyregistry.infrastructure.provider.receita;

import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource.SourceException;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.shared.net.OutboundAddressRules;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;

/**
 * Guarda de saída da fonte da Receita (ADR 0014 §9; SEG-20261204-44), conferida a cada requisição: só HTTPS, host na
 * lista estrita (vazia recusa) e todos os endereços resolvidos públicos. A troca de DNS entre a conferência e a
 * conexão é neutralizada pela validação do nome no TLS (cadeia pública da JVM; nenhum {@code TrustManager} próprio).
 */
final class ReceitaEgressGuard {

    private static final Logger LOG = LoggerFactory.getLogger(ReceitaEgressGuard.class);

    /** Resolução de nomes (substituível em testes). */
    interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final List<String> allowedHosts;
    private final Resolver resolver;
    private final MeterRegistry meterRegistry;

    ReceitaEgressGuard(List<String> allowedHosts, Resolver resolver, MeterRegistry meterRegistry) {
        this.allowedHosts = List.copyOf(allowedHosts);
        this.resolver = resolver;
        this.meterRegistry = meterRegistry;
    }

    void requireAllowed(URI uri) {
        String host = uri.getHost();
        if (host == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null) {
            throw refused("invalid");
        }
        if (!OutboundAddressRules.hostAllowedStrict(host, allowedHosts)) {
            throw refused("host_not_allowed");
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "Host da Receita não resolvido", null);
        }
        if (addresses.length == 0) {
            throw new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "Host da Receita não resolvido", null);
        }
        for (InetAddress address : addresses) {
            if (OutboundAddressRules.isInternal(address)) {
                throw refused("internal_address");
            }
        }
    }

    private SourceException refused(String reason) {
        meterRegistry.counter("companyregistry.source.refused", "reason", reason).increment();
        LOG.atWarn().addKeyValue("event", "companyregistry.source.refused").addKeyValue("reason", reason)
                .addKeyValue("securityAlert", true).log("Base do CNPJ: chamada à fonte recusada pela guarda de saída");
        return new SourceException(RefreshFailure.SOURCE_REFUSED.name(), "Chamada à fonte recusada", null);
    }
}
