package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermPreviewUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.CreateProposalCommand;
import br.com.gestorcobranca.negotiation.application.service.ProposalEvaluator.Result;
import br.com.gestorcobranca.negotiation.application.service.ProposalService.OfferEvaluation;
import br.com.gestorcobranca.negotiation.domain.model.proposal.Proposal;
import br.com.gestorcobranca.negotiation.domain.model.proposal.ProposalStatus;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Prévias do termo antes do aceite (proposta registrada ou condição do portal). */
@Service
@Transactional(readOnly = true)
class AgreementTermPreviewService implements AgreementTermPreviewUseCases {

    private final ProposalService proposals;
    private final TermIssuer termIssuer;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final NegotiationMetrics metrics;

    AgreementTermPreviewService(ProposalService proposals, TermIssuer termIssuer, AccessScope accessScope,
                                CurrentActor currentActor, NegotiationMetrics metrics) {
        this.proposals = proposals;
        this.termIssuer = termIssuer;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.metrics = metrics;
    }

    @Override
    public TermPreview previewProposal(UUID proposalId, UUID representativeId) {
        accessScope.requirePermission(Permission.AGREEMENT_FORMALIZE);
        Actor actor = currentActor.get();
        Proposal p = proposals.loadVisible(proposalId);
        accessScope.requireCreditor(p.getCreditorId());
        proposals.requireOpen(p);
        Guard.requireState(p.getStatus() == ProposalStatus.DRAFT || p.getStatus() == ProposalStatus.APPROVED,
                "proposal.not_acceptable", "A proposta não pode ser aceita na situação " + p.getStatus());
        Result r = proposals.reevaluate(actor, p);
        return preview(termIssuer.prepare(ProposalService.termSubject(p, r, p.getChannel(), representativeId),
                TermIssuer.Purpose.PREVIEW), "previa-termo-acordo-" + p.getId() + ".pdf");
    }

    @Override
    public TermPreview previewOffer(CreateProposalCommand offer, UUID representativeId) {
        OfferEvaluation o = proposals.evaluateOffer(offer);
        Result r = o.result();
        return preview(termIssuer.prepare(new TermIssuer.Subject(o.creditorId(), o.debtorId(), null,
                o.replacedAgreementId(), r.ctx().policy().policy().getPolicyVersion(), r.evaluation(),
                r.ctx().rules().breakRule(), o.channel(), representativeId), TermIssuer.Purpose.PREVIEW),
                "previa-termo-acordo.pdf");
    }

    private TermPreview preview(TermIssuer.Prepared prepared, String fileName) {
        byte[] pdf = termIssuer.render(prepared);
        metrics.termPreviewed(TermIssuer.Purpose.PREVIEW.name());
        return new TermPreview(prepared.reference().contentDigest(), prepared.reference().model(), fileName, pdf);
    }
}
