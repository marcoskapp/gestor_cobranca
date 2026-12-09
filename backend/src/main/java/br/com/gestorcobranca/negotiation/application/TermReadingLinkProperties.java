package br.com.gestorcobranca.negotiation.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Link de leitura do termo enviado ao devedor antes do aceite ({@code app.negotiation.term-link.*}).
 *
 * @param publicBaseUrl     endereço público (https) da aplicação, base do link {@code /termo#<token>}
 * @param validity          validade máxima do link (padrão 72 h; nunca além da validade da proposta)
 * @param maxOpens          aberturas por link (padrão 20)
 * @param requestsPerMinute aberturas por IP e minuto em cada instância (padrão 30; o WAF limita à frente do ALB)
 * @param maxConcurrent     gerações simultâneas do PDF por instância (padrão 4)
 */
@ConfigurationProperties(prefix = "app.negotiation.term-link")
public record TermReadingLinkProperties(String publicBaseUrl, Duration validity, Integer maxOpens,
                                        Integer requestsPerMinute, Integer maxConcurrent) {

    public TermReadingLinkProperties {
        publicBaseUrl = publicBaseUrl == null || publicBaseUrl.isBlank() ? "https://localhost:8443"
                : publicBaseUrl.replaceAll("/+$", "");
        validity = validity == null ? Duration.ofHours(72) : validity;
        maxOpens = maxOpens == null ? 20 : maxOpens;
        requestsPerMinute = requestsPerMinute == null ? 30 : requestsPerMinute;
        maxConcurrent = maxConcurrent == null ? 4 : maxConcurrent;
        if (validity.compareTo(Duration.ofMinutes(10)) < 0 || validity.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException("app.negotiation.term-link.validity deve estar entre 10 minutos e 7 dias");
        }
        if (maxOpens < 1 || requestsPerMinute < 1 || maxConcurrent < 1) {
            throw new IllegalArgumentException("app.negotiation.term-link: limites devem ser positivos");
        }
    }
}
