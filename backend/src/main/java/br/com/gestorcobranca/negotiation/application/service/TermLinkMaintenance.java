package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.port.out.TermLinkRoutes;
import br.com.gestorcobranca.negotiation.domain.model.term.TermReadingLink;
import br.com.gestorcobranca.negotiation.domain.repository.TermReadingLinkRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Manutenção dos links de leitura do termo: situação da mensagem de envio, anonimização do devedor e expurgo dos PDFs
 * e das rotas vencidas. Roda no tenant (consumidores de eventos e tarefa agendada), sem ator humano.
 */
@Component
class TermLinkMaintenance {

    private final TermReadingLinkRepository links;
    private final TermLinkRoutes routes;
    private final TermLinkRevoker revoker;
    private final Clock clock;

    TermLinkMaintenance(TermReadingLinkRepository links, TermLinkRoutes routes, TermLinkRevoker revoker, Clock clock) {
        this.links = links;
        this.routes = routes;
        this.revoker = revoker;
        this.clock = clock;
    }

    /** Situação da mensagem que levou o link (SENT, DELIVERED, READ ou FAILED); falha revoga o link. */
    void messageStatus(UUID messageId, String status) {
        links.findByMessageId(messageId).ifPresent(link -> {
            String dispatch = "FAILED".equals(status) ? "FAILED" : "SENT";
            link.dispatchStatus(dispatch);
            links.save(link);
            if ("FAILED".equals(dispatch)) {
                revoker.revoke(link, TermReadingLink.DISPATCH_FAILED);
            }
        });
    }

    /** Anonimização: revoga os links do devedor e apaga os PDFs (ficam o resumo do termo e a trilha). */
    int anonymize(UUID debtorId) {
        List<TermReadingLink> debtorLinks = links.findByDebtor(debtorId);
        for (TermReadingLink link : debtorLinks) {
            if (link.getRevokedAt() == null) {
                revoker.revoke(link, TermReadingLink.DEBTOR_ANONYMIZED);
            } else {
                revoker.discardFile(link);
            }
        }
        return debtorLinks.size();
    }

    /** Apaga os PDFs dos links vencidos ou revogados da assessoria; @return quantidade */
    int purgeFiles() {
        List<TermReadingLink> expired = links.findFileExpired(Instant.now(clock));
        expired.forEach(revoker::discardFile);
        return expired.size();
    }

    /** Remove as rotas globais vencidas (todas as assessorias). */
    int purgeRoutes() {
        return routes.purgeExpired(Instant.now(clock));
    }
}
