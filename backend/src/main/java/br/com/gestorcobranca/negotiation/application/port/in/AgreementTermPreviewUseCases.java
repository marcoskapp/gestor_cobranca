package br.com.gestorcobranca.negotiation.application.port.in;

import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.CreateProposalCommand;

import java.util.UUID;

/**
 * Prévia do termo de acordo antes do aceite: o devedor lê o termo completo (modelo vigente do credor ou padrão da
 * plataforma, com as condições calculadas) e o aceite leva o {@code termVersion} da prévia — se o termo mudar até lá,
 * o aceite é recusado ({@code proposal.term_changed}).
 */
public interface AgreementTermPreviewUseCases {

    /**
     * Prévia do termo de uma proposta pronta para o aceite (atendente com permissão de formalizar).
     *
     * @param representativeId representante da empresa devedora que vai aceitar (opcional)
     */
    TermPreview previewProposal(UUID proposalId, UUID representativeId);

    /**
     * Prévia do termo de uma condição ainda não proposta (portal de autonegociação: a proposta só é registrada no
     * aceite). Avalia a condição com as mesmas regras da criação da proposta, sem registrá-la.
     *
     * @param representativeId representante da empresa devedora confirmado na sessão (opcional)
     */
    TermPreview previewOffer(CreateProposalCommand offer, UUID representativeId);

    /**
     * @param termVersion resumo do conteúdo, a devolver no aceite
     * @param model       modelo aplicado ("PLATFORM:1", "CREDITOR:3")
     * @param content     PDF marcado como prévia
     */
    record TermPreview(String termVersion, String model, String fileName, byte[] content) {

        @Override
        public String toString() {
            return "TermPreview[model=" + model + ", size=" + content.length + "]";
        }
    }
}
