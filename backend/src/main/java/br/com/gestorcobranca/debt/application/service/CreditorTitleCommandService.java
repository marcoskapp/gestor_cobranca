package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleCommands;
import br.com.gestorcobranca.debt.domain.model.DebtTitle;
import br.com.gestorcobranca.debt.domain.model.TitleStatus;
import br.com.gestorcobranca.debt.domain.repository.DebtTitleRepository;
import br.com.gestorcobranca.shared.domain.CreditorSuspension;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.persistence.ShortLockWait;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.StepUpProofs;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Suspensão imediata do título pela pessoa do credor ({@code debt :: creditor}, Portal 3, ADR 0018). A regra do debt
 * vale igual (transição, auditoria, {@code TitleStatusChanged}); o que muda é quem pede: a origem
 * {@code CREDITOR_PORTAL}, o motivo codificado e o comprovante do MFA consumido aqui, no dono (SEG-F07).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class CreditorTitleCommandService implements CreditorTitleCommands {

    private static final String RESOURCE = "debt_title";

    private final DebtTitleRepository titles;
    private final DebtTitleService titleService;
    private final StepUpProofs stepUpProofs;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final ShortLockWait shortLockWait;

    CreditorTitleCommandService(DebtTitleRepository titles, DebtTitleService titleService, StepUpProofs stepUpProofs,
                                AccessScope accessScope, CurrentActor currentActor, ShortLockWait shortLockWait) {
        this.titles = titles;
        this.titleService = titleService;
        this.stepUpProofs = stepUpProofs;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.shortLockWait = shortLockWait;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public void requireCanSuspend(UUID titleId) {
        UUID creditorId = creditor();
        requireSuspendable(own(titles.findById(titleId), titleId, creditorId));
    }

    @Override
    public void suspend(UUID titleId, String reasonCode, UUID requestId, String stepUpProof) {
        UUID creditorId = creditor();
        CreditorSuspension.Reason reason = CreditorSuspension.reason(reasonCode);
        Guard.require(requestId != null, "title.creditor_request_required", "Pedido de origem obrigatório");
        // comprovante opaco da nova verificação, emitido nesta transação para esta pessoa, sessão e título (F07)
        Instant mfaVerifiedAt = stepUpProofs.consume(stepUpProof, StepUpPurpose.TITLE_SUSPEND,
                CreditorTitleCommands.subjectRef(titleId));
        // só o dono trava a linha, com espera curta (decisão 1959: a sessão do credor não segura a conexão atrás de um
        // lote da assessoria; 429 title.busy); a situação é conferida de novo sob a trava (duas suspensões ao mesmo
        // tempo: a segunda espera e recebe 409)
        requireSuspendable(own(shortLockWait.run("title.busy",
                "O título está sendo atualizado agora. Tente de novo em alguns segundos.",
                () -> titles.findByIdForUpdate(titleId)), titleId, creditorId));
        titleService.suspendAtCreditorPortalRequest(titleId, reason, requestId, mfaVerifiedAt);
    }

    private UUID creditor() {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(Permission.CREDITOR_TITLE_SUSPEND);
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /** Título do credor do ator; outro credor → 404 com {@code SCOPE_DENIED} (RS-06). */
    private DebtTitle own(java.util.Optional<DebtTitle> found, UUID titleId, UUID creditorId) {
        DebtTitle title = found.orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, titleId));
        accessScope.requireVisible(RESOURCE, titleId, title.getCreditorId());
        if (!title.getCreditorId().equals(creditorId)) {
            throw ResourceNotFoundException.of(RESOURCE, titleId);
        }
        return title;
    }

    private static void requireSuspendable(DebtTitle title) {
        Guard.requireState(title.getStatus() != TitleStatus.SUSPENDED, "title.already_suspended",
                "A cobrança deste título já está suspensa");
        Guard.requireState(title.getStatus() == TitleStatus.OPEN, "title.not_open",
                "Este título não está mais em cobrança (quitado, cancelado ou devolvido)");
    }
}
