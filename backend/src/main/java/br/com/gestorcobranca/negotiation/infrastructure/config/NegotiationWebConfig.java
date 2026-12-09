package br.com.gestorcobranca.negotiation.infrastructure.config;

import br.com.gestorcobranca.shared.security.PublicEndpoint;
import br.com.gestorcobranca.shared.web.ApiPaths;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

/** Endpoints públicos do módulo negotiation. */
@Configuration
class NegotiationWebConfig {

    @Bean
    PublicEndpoint termReadingLinkEndpoint() {
        return new PublicEndpoint(HttpMethod.POST, ApiPaths.V1 + "/term-links/open",
                "Leitura do termo de acordo pelo devedor antes do aceite (token de 256 bits no corpo, validade, limite"
                        + " de aberturas e de acessos por IP)");
    }
}
