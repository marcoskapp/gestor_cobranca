package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.port.out.TermLinkRoutes;
import br.com.gestorcobranca.negotiation.domain.model.term.TermReadingLink;
import br.com.gestorcobranca.negotiation.domain.repository.TermReadingLinkRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Revogação dos links de leitura do termo: marca o link, remove a rota pública e apaga o PDF depois do commit. Usada
 * pela emissão (novo link revoga o anterior), pela transferência da proposta, pela abertura (proposta encerrada ou
 * modelo trocado), pela anonimização e pelo expurgo. Cada revogação efetiva (link ainda ativo) fica na auditoria
 * ({@code negotiation.term_link_revoked}) com o motivo.
 */
@Component
class TermLinkRevoker {

    private static final Logger LOG = LoggerFactory.getLogger(TermLinkRevoker.class);

    private final TermReadingLinkRepository links;
    private final TermLinkRoutes routes;
    private final FileStorage fileStorage;
    private final AuditTrail auditTrail;
    private final Clock clock;

    TermLinkRevoker(TermReadingLinkRepository links, TermLinkRoutes routes, FileStorage fileStorage,
                    AuditTrail auditTrail, Clock clock) {
        this.links = links;
        this.routes = routes;
        this.fileStorage = fileStorage;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    /** Revoga os links ainda ativos da proposta; @return quantidade revogada */
    int revokeProposal(UUID proposalId, String reason) {
        int revoked = 0;
        for (TermReadingLink link : links.findByProposal(proposalId)) {
            if (link.getRevokedAt() == null) {
                revoke(link, reason);
                revoked++;
            }
        }
        return revoked;
    }

    void revoke(TermReadingLink link, String reason) {
        boolean active = link.getRevokedAt() == null;
        link.revoke(reason, Instant.now(clock));
        if (active) {
            auditTrail.record(AuditEntry.of("negotiation.term_link_revoked", TermReadingLinkService.RESOURCE,
                            link.getId())
                    .creditor(link.getCreditorId()).meta("proposalId", link.getProposalId()).meta("reason", reason));
        }
        routes.remove(link.getTokenHash());
        discardFile(link);
    }

    /** Apaga o PDF (após o commit) e esquece a chave no link. */
    void discardFile(TermReadingLink link) {
        String key = link.getFileKey();
        link.fileDeleted();
        links.save(link);
        if (key != null) {
            deleteAfterCommit(List.of(key));
        }
    }

    private void deleteAfterCommit(List<String> keys) {
        Runnable delete = () -> keys.forEach(key -> {
            try {
                fileStorage.delete(key);
            } catch (RuntimeException e) {
                LOG.atError().addKeyValue("storageKey", key).setCause(e)
                        .log("PDF do link de leitura do termo não pôde ser removido");
            }
        });
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            delete.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                delete.run();
            }
        });
    }
}
