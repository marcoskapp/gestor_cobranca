package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseCommands;
import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.repository.CollectionCaseRepository;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases.TitleView;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.CreditorSuspension;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.StepUpProofs;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Marca de suspensão pelo credor no caso ({@code collection :: creditor}, Portal 3, ADR 0018; decisão 1934). A trava
 * do devedor no collection é tomada antes de carregar o caso (a mesma dos comandos da assessoria e dos consumidores de
 * eventos), já na conferência; a marca é posta pelo dono, com a elegibilidade reavaliada e a auditoria aqui.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class CreditorCaseCommandService implements CreditorCaseCommands {

    private static final String TITLE = "debt_title";

    private final DebtTitleUseCases titles;
    private final CollectionCaseRepository cases;
    private final CreditorDisputeAccess creditorAccess;
    private final CaseAccess access;
    private final CaseSynchronizer synchronizer;
    private final CaseRecorder recorder;
    private final StepUpProofs stepUpProofs;
    private final CurrentActor currentActor;
    private final Clock clock;

    CreditorCaseCommandService(DebtTitleUseCases titles, CollectionCaseRepository cases,
                               CreditorDisputeAccess creditorAccess, CaseAccess access, CaseSynchronizer synchronizer,
                               CaseRecorder recorder, StepUpProofs stepUpProofs, CurrentActor currentActor,
                               Clock clock) {
        this.titles = titles;
        this.cases = cases;
        this.creditorAccess = creditorAccess;
        this.access = access;
        this.synchronizer = synchronizer;
        this.recorder = recorder;
        this.stepUpProofs = stepUpProofs;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    @Override
    public void requireCanHold(UUID titleId) {
        requireHoldable(activeCaseOf(ownTitle(titleId)));
    }

    @Override
    public UUID placeCreditorHold(UUID titleId, String reasonCode, UUID requestId, String stepUpProof) {
        TitleView title = ownTitle(titleId);
        CreditorSuspension.Reason reason = CreditorSuspension.reason(reasonCode);
        Guard.require(requestId != null, "case.creditor_request_required", "Pedido de origem obrigatório");
        // comprovante opaco da nova verificação, emitido nesta transação para esta pessoa, sessão e título (F07)
        Instant mfaVerifiedAt = stepUpProofs.consume(stepUpProof, StepUpPurpose.CASE_SUSPEND,
                CreditorCaseCommands.subjectRef(titleId));
        CollectionCase c = activeCaseOf(title);
        requireHoldable(c);
        CaseRecorder.Snapshot before = CaseRecorder.snapshot(c);
        c.placeCreditorHold(currentActor.actorId(), reason, requestId, Instant.now(clock));
        synchronizer.applyEligibilityAndRoute(c, synchronizer.context());
        CollectionCase saved = recorder.commitCreditorHold(c, before, "collection_case.creditor_hold_placed",
                reason.statusReason(), true, requestId, audit -> audit
                        .meta("origin", "CREDITOR_PORTAL")
                        .meta("creditorHoldReason", reason)
                        .meta("creditorRequestId", requestId)
                        .meta("titleId", titleId)
                        .meta("sessionId", currentActor.get().sessionId())
                        .meta("mfaVerifiedAt", mfaVerifiedAt));
        return saved.getId();
    }

    /** Título do credor do ator (permissão conferida); outro credor ou inexistente → 404. */
    private TitleView ownTitle(UUID titleId) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_TITLE_SUSPEND);
        List<TitleView> found = titleId == null ? List.of() : titles.getAll(List.of(titleId));
        return found.stream().filter(t -> t.creditorId().equals(creditorId)).findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of(TITLE, titleId));
    }

    /**
     * Caso ativo do devedor na carteira do título, carregado depois da trava do devedor — com espera curta (decisão
     * 1959): a sessão do credor não segura a conexão atrás de um lote longo do mesmo devedor (429 {@code case.busy}).
     */
    private CollectionCase activeCaseOf(TitleView title) {
        access.lockDebtorShortWait(title.debtorId());
        return cases.findActiveByDebtorAndPortfolio(title.debtorId(), title.portfolioId())
                .filter(c -> c.getCreditorId().equals(title.creditorId()))
                .orElseThrow(() -> new ConflictException(
                        "case.no_active_collection",
                        "Este título não tem cobrança ativa na assessoria; suspenda o título ou envie uma instrução"));
    }

    private static void requireHoldable(CollectionCase c) {
        Guard.requireState(!c.hasCreditorHold(), "case.already_creditor_suspended",
                "A cobrança deste devedor nesta carteira já está suspensa a seu pedido");
    }
}
