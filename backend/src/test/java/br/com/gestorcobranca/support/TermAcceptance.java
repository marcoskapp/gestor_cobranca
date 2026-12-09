package br.com.gestorcobranca.support;

import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermPreviewUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.AcceptCommand;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.TermDelivery;

import java.util.UUID;

/**
 * Aceite em testes como o atendente faz: abre a prévia do termo (que devolve a versão do conteúdo) e registra o aceite
 * informando que apresentou o termo ao devedor. Chamar dentro do contexto do ator que aceita.
 */
public final class TermAcceptance {

    private TermAcceptance() {
    }

    public static AcceptCommand presented(AgreementTermPreviewUseCases previews, UUID proposalId, String channel,
                                          String reference) {
        String version = previews.previewProposal(proposalId, null).termVersion();
        return new AcceptCommand(channel, reference, null, null, null, version, TermDelivery.PRESENTED_BY_AGENT.name());
    }
}
