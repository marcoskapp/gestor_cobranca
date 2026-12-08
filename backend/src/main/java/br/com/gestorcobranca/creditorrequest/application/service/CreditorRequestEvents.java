package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;

import java.util.Locale;

/**
 * Base dos eventos de negócio {@code creditor_request.*}: credor, a contestação (referência) e o contexto. Nunca o
 * texto, o nome do arquivo, a pessoa do credor nem o devedor.
 */
final class CreditorRequestEvents {

    private CreditorRequestEvents() {
    }

    static BusinessEvent base(String type, CreditorRequest r) {
        if (r.isInstruction()) {
            // instrução (Portal 3): referência ao próprio pedido; tema encaminhado e local, nunca o título ou o devedor
            return BusinessEvent.of(type).creditor(r.getCreditorId()).reference("creditor_request", r.getId())
                    .attr("context", r.getContextType().name().toLowerCase(Locale.ROOT))
                    .attr("theme", r.getRoutedTheme().name().toLowerCase(Locale.ROOT));
        }
        return BusinessEvent.of(type).creditor(r.getCreditorId())
                .reference(r.getContextType().name().toLowerCase(Locale.ROOT), r.getContextId())
                .attr("context", r.getContextType().name().toLowerCase(Locale.ROOT));
    }
}
