package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.compliance.application.port.spi.RetentionDefaults;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Prazo padrão do sistema da retenção das conversas e instruções do credor ({@code CREDITOR_REQUESTS}; decisão 1892
 * revista, SEG-20261205-75), informado ao compliance: 1.825 dias (5 anos, prescrição do CDC art. 27) contados do
 * encerramento, até o jurídico confirmar. A assessoria ajusta na tela de Retenção, dentro dos limites da categoria.
 */
@Component
class CreditorRequestRetentionDefaults implements RetentionDefaults {

    static final String CATEGORY = "CREDITOR_REQUESTS";
    static final int DEFAULT_DAYS = 1_825;

    @Override
    public List<RetentionDefault> retentionDefaults() {
        return List.of(new RetentionDefault(CATEGORY, DEFAULT_DAYS));
    }
}
