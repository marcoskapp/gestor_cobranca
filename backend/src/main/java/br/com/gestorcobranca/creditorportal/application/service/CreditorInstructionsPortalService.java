package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseCommands;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.ImmediateCommand;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.ImmediateStart;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.InstructionDetail;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.InstructionItem;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.LimitReached;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.Replay;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases.Ticket;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleCommands;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorStepUp;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Instruções no portal do credor (Portal 3, ADR 0018). A suspensão imediata roda numa {@link TransactionTemplate} só
 * (padrão do informe de pagamento): 1) pedido reservado, travas e tetos; 2) conferência sem efeito no dono (permissão e
 * estado antes de gastar a tentativa do MFA); 3) nova verificação do MFA; 4) comando no dono, que consome o
 * comprovante; 5) registro do pedido. Falha em qualquer passo desfaz tudo. O teto diário é devolvido como valor: a
 * transação é confirmada (com o evento da recusa) e só depois a resposta é 429.
 */
@Service
class CreditorInstructionsPortalService implements CreditorInstructionsPortalUseCases {

    private final CreditorInstructionUseCases instructions;
    private final CreditorTitleCommands titleCommands;
    private final CreditorCaseCommands caseCommands;
    private final CreditorStepUp stepUp;
    private final TransactionTemplate transaction;
    private final TransactionTemplate readOnly;

    CreditorInstructionsPortalService(CreditorInstructionUseCases instructions, CreditorTitleCommands titleCommands,
                                      CreditorCaseCommands caseCommands, CreditorStepUp stepUp,
                                      PlatformTransactionManager transactionManager) {
        this.instructions = instructions;
        this.titleCommands = titleCommands;
        this.caseCommands = caseCommands;
        this.stepUp = stepUp;
        this.transaction = new TransactionTemplate(transactionManager);
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    @Override
    public RequestDetail suspendTitle(UUID titleId, SuspendCommand command, String idempotencyKey) {
        return suspend("TITLE", titleId, command, idempotencyKey);
    }

    @Override
    public RequestDetail suspendCase(UUID titleId, SuspendCommand command, String idempotencyKey) {
        return suspend("CASE", titleId, command, idempotencyKey);
    }

    private RequestDetail suspend(String target, UUID titleId, SuspendCommand c, String idempotencyKey) {
        Guard.require(c != null && c.code() != null && c.code().matches("\\d{6}"), "creditor_request.mfa_required",
                "Informe o código de 6 dígitos do autenticador");
        boolean onTitle = "TITLE".equals(target);
        Outcome outcome = transaction.execute(status -> {
            ImmediateStart start = instructions.prepareImmediate(new ImmediateCommand(target, titleId,
                    c.reasonCode(), c.note()), idempotencyKey);
            return switch (start) {
                // repetição: devolve o pedido já gravado, sem nova verificação nem efeito
                case Replay replay -> new Outcome(detail(replay.detail()), null);
                case LimitReached limit -> new Outcome(null, limit);
                case Ticket ticket -> {
                    // sem efeito, antes do código: perfil sem permissão ou alvo que não dá não gasta tentativa
                    if (onTitle) {
                        titleCommands.requireCanSuspend(titleId);
                    } else {
                        caseCommands.requireCanHold(titleId);
                    }
                    String proof = stepUp.verify(c.code(),
                            onTitle ? StepUpPurpose.TITLE_SUSPEND : StepUpPurpose.CASE_SUSPEND,
                            onTitle ? CreditorTitleCommands.subjectRef(titleId) : CreditorCaseCommands.subjectRef(titleId));
                    UUID caseId = null;
                    if (onTitle) {
                        titleCommands.suspend(titleId, c.reasonCode(), ticket.requestId(), proof);
                    } else {
                        caseId = caseCommands.placeCreditorHold(titleId, c.reasonCode(), ticket.requestId(), proof);
                    }
                    yield new Outcome(detail(instructions.recordImmediate(ticket, caseId)), null);
                }
            };
        });
        if (outcome.limit() != null) {
            throw new LimitExceededException("creditor_request.daily_limit",
                    "Você atingiu o limite diário de suspensões pelo portal. Envie uma instrução ou fale com a assessoria.",
                    outcome.limit().retryAfterSeconds());
        }
        return outcome.detail();
    }

    private record Outcome(RequestDetail detail, LimitReached limit) {
    }

    @Override
    public PageResponse<RequestItem> list(String tab, boolean mine, Integer page, Integer size) {
        return readOnly.execute(status -> {
            PageResponse<InstructionItem> p = instructions.list(tab, mine, PageQuery.of(page, size));
            return new PageResponse<>(p.content().stream().map(CreditorInstructionsPortalService::item).toList(),
                    p.page(), p.size(), p.totalElements(), p.totalPages());
        });
    }

    @Override
    public RequestDetail detail(UUID requestId) {
        return readOnly.execute(status -> detail(instructions.detail(requestId)));
    }

    /**
     * Envio na transação do próprio caso de uso ({@code creditorrequest}), que confirma a recusa por teto com o evento
     * dela (nada mais foi gravado; SEG-20261205-77).
     */
    @Override
    public RequestDetail open(OpenCommand command, List<Upload> documents, String idempotencyKey) {
        return detail(instructions.open(new CreditorInstructionUseCases.OpenCommand(command.theme(),
                command.location(), command.titleId(), command.portfolioId(), command.text()), uploads(documents),
                idempotencyKey));
    }

    @Override
    public RequestDetail reply(UUID requestId, String text, List<Upload> documents, String idempotencyKey) {
        return detail(instructions.reply(requestId, text, uploads(documents), idempotencyKey));
    }

    @Override
    public DocumentContent download(UUID requestId, UUID documentId) {
        return readOnly.execute(status -> {
            CreditorRequestUseCases.DocumentContent f = instructions.download(requestId, documentId);
            return new DocumentContent(f.fileName(), f.contentType(), f.size(), f.sha256(), f.content());
        });
    }

    @Override
    public Optional<RequestItem> similarOpen(String theme, String location, UUID titleId, UUID portfolioId) {
        return readOnly.execute(status -> instructions.similarOpen(theme, location, titleId, portfolioId)
                .map(CreditorInstructionsPortalService::item));
    }

    private static List<CreditorRequestUseCases.DocumentUpload> uploads(List<Upload> documents) {
        return documents == null ? List.of() : documents.stream()
                .map(u -> new CreditorRequestUseCases.DocumentUpload(u.fileName(), null, -1, u.content())).toList();
    }

    private static RequestDetail detail(InstructionDetail d) {
        return new RequestDetail(item(d.item()), d.reasonCode(), d.canReply(), d.resumed(), d.messages().stream()
                .map(m -> new RequestMessage(m.id(), m.sequenceNumber(), m.kind(), m.author(), m.sentAt(), m.text(),
                        m.systemCode(), m.documents().stream().map(x -> new RequestDocument(x.id(), x.fileName(),
                        x.size(), x.status(), x.notScanned(), x.sha256())).toList()))
                .toList());
    }

    private static RequestItem item(InstructionItem i) {
        return new RequestItem(i.id(), i.protocol(), i.theme(), i.location(), i.effect(), i.situation(), i.titleId(),
                i.reference(), i.unavailable(), i.portfolioId(), i.openedAt(), i.awaitingYou(), i.youRespondBy(),
                i.agencyRespondsBy(), i.lastMessageAt(), i.sentByYou());
    }
}
