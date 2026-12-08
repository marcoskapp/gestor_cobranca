package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorInstructionUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentContent;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentUpload;
import br.com.gestorcobranca.creditorrequest.application.port.out.CreditorRequestQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.InstructionQueries;
import br.com.gestorcobranca.creditorrequest.application.service.RequestDocumentIntake.Checked;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest.Location;
import br.com.gestorcobranca.creditorrequest.domain.model.MessageText;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.AuthorType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Effect;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.MessageKind;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Theme;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.repository.CreditorRequestRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestDocumentRepository;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestMessageRepository;
import br.com.gestorcobranca.creditorrequest.domain.service.AgencyDeadline;
import br.com.gestorcobranca.creditorrequest.domain.service.InstructionLimits;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.creditorrequest.domain.service.RequestProtocol;
import br.com.gestorcobranca.creditorrequest.domain.service.RequestRouting;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts.TitleContext;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts.TitleReference;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.CreditorSuspension;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.idempotency.IdempotencyService;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Instruções da pessoa do credor (Portal 3, ADR 0018). Abertura e mensagem seguem a ordem do envio da C2 (decisão 1898):
 * conferências → idempotência → arquivos na quarentena (fora das travas) → trava do credor (espera curta) e do devedor →
 * devedor anonimizado recusado → idempotência relida → tetos contados no banco → gravação. A suspensão imediata é
 * orquestrada pelo {@code creditorportal}: {@link #prepareImmediate} (travas e tetos), o comando no dono e
 * {@link #recordImmediate} — tudo na mesma transação.
 */
@Service
@Transactional
class CreditorInstructionService implements CreditorInstructionUseCases {

    static final String OPEN_SCOPE = "creditorrequest.instruction";
    static final String REPLY_SCOPE = "creditorrequest.instruction_message";
    static final String IMMEDIATE_SCOPE = "creditorrequest.immediate";
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,80}");
    private static final String RESOURCE = "creditor_request";
    private static final int MAX_PAGE = 50;
    private static final int PROTOCOL_ATTEMPTS = 5;

    private final InstructionLocations locations;
    private final CreditorRequestRepository requests;
    private final RequestMessageRepository messages;
    private final RequestDocumentRepository documents;
    private final CreditorRequestQueries queries;
    private final InstructionQueries instructionQueries;
    private final AgencyCalendar calendar;
    private final RequestDocumentIntake intake;
    private final FileStorage fileStorage;
    private final IdempotencyService idempotency;
    private final BlindIndex blindIndex;
    private final CurrentActor currentActor;
    private final AccessScope accessScope;
    private final AccessLogger accessLogger;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final CreditorRequestMetrics metrics;
    private final Clock clock;

    CreditorInstructionService(InstructionLocations locations, CreditorRequestRepository requests,
                               RequestMessageRepository messages, RequestDocumentRepository documents,
                               CreditorRequestQueries queries, InstructionQueries instructionQueries,
                               AgencyCalendar calendar, RequestDocumentIntake intake, FileStorage fileStorage,
                               IdempotencyService idempotency, BlindIndex blindIndex, CurrentActor currentActor,
                               AccessScope accessScope, AccessLogger accessLogger, AuditTrail auditTrail,
                               BusinessEventLogger businessEvents, CreditorRequestMetrics metrics, Clock clock) {
        this.locations = locations;
        this.requests = requests;
        this.messages = messages;
        this.documents = documents;
        this.queries = queries;
        this.instructionQueries = instructionQueries;
        this.calendar = calendar;
        this.intake = intake;
        this.fileStorage = fileStorage;
        this.idempotency = idempotency;
        this.blindIndex = blindIndex;
        this.currentActor = currentActor;
        this.accessScope = accessScope;
        this.accessLogger = accessLogger;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ abertura e mensagens

    @Override
    @Transactional(noRollbackFor = LimitExceededException.class)
    public InstructionDetail open(OpenCommand command, List<DocumentUpload> uploads, String idempotencyKey) {
        UUID creditorId = creditor(Permission.CREDITOR_REQUEST_SEND);
        Guard.require(command != null, "creditor_request.theme_invalid", "Escolha o tema");
        Theme theme = theme(command.theme());
        ContextType type = location(command.location());
        Guard.require(RequestRouting.valid(theme, type), "creditor_request.location_invalid",
                "A situação do devedor é informada a partir da ficha do título");
        Guard.require(CreditorRequest.effectOf(theme, type) != Effect.IMMEDIATE, "creditor_request.immediate_route",
                "A suspensão do título ou do caso vale na hora: use \"Suspender cobrança\" na ficha do título");
        requireKey(idempotencyKey);
        Location location = locations.forCreditor(type, command.titleId(), command.portfolioId(), creditorId);
        String body = MessageText.normalize(command.text());
        List<Checked> files = intake.check(uploads);
        String hash = hash("open|" + theme + "|" + type + "|" + location.contextId() + "|" + digest(body) + "|"
                + files.stream().map(Checked::sha256).collect(Collectors.joining(",")));
        UUID person = currentActor.actorId();
        String scopedKey = scopedKey(person, idempotencyKey);
        Optional<UUID> previous = idempotency.find(OPEN_SCOPE, scopedKey, hash);
        if (previous.isPresent()) {
            return detail(load(previous.get(), creditorId));
        }
        List<StoredFile> stored = intake.store(files);
        lock(creditorId, location.debtorId());
        previous = idempotency.find(OPEN_SCOPE, scopedKey, hash);
        if (previous.isPresent()) {
            intake.discard(stored);
            return detail(load(previous.get(), creditorId));
        }
        Instant now = Instant.now(clock);
        requireWithinLimits(creditorId, null, files, stored, now, type);
        LocalDate today = now.atZone(TimeConfig.BUSINESS_ZONE).toLocalDate();
        LocalDate dueOn = calendar.dueOn(today, theme == Theme.DEBTOR_SITUATION
                ? AgencyDeadline.CONFORMITY_BUSINESS_DAYS : AgencyDeadline.BUSINESS_DAYS);
        String protocol = newProtocol();
        UUID id = idempotency.execute(OPEN_SCOPE, scopedKey, hash, () -> {
            CreditorRequest r = requests.saveAndFlush(CreditorRequest.instruction(location, theme, protocol, person,
                    now, dueOn));
            int sequence = r.creditorInstructionMessage(now);
            RequestMessage message = messages.save(RequestMessage.text(r, sequence, AuthorType.CREDITOR, person, body));
            List<UUID> documentIds = intake.register(r, message, files, stored);
            requests.save(r);
            // só ids, códigos e contagens: nunca o texto nem o nome do arquivo
            auditTrail.record(AuditEntry.of("creditor_request.opened", RESOURCE, r.getId())
                    .creditor(creditorId)
                    .created("protocol", protocol)
                    .created("theme", theme)
                    .created("location", type)
                    .created("effect", r.getEffect())
                    .created("agencyDueOn", dueOn)
                    .meta("messageId", message.getId())
                    .meta("documents", documentIds.size())
                    .meta("titleId", r.getTitleId())
                    .meta("caseId", r.getCaseId())
                    .meta("portfolioId", type == ContextType.PORTFOLIO ? r.getContextId() : null));
            metrics.opened(lower(theme), lower(r.getEffect()));
            metrics.message("from_creditor", lower(type));
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_OPENED, r)
                    .attr("location", lower(type))
                    .attr("effect", lower(r.getEffect()))
                    .attr("documents", documentIds.size()));
            return r.getId();
        });
        return detail(load(id, creditorId));
    }

    @Override
    @Transactional(noRollbackFor = LimitExceededException.class)
    public InstructionDetail reply(UUID requestId, String text, List<DocumentUpload> uploads, String idempotencyKey) {
        UUID creditorId = creditor(Permission.CREDITOR_REQUEST_SEND);
        CreditorRequest found = load(requestId, creditorId);
        requireKey(idempotencyKey);
        String body = MessageText.normalize(text);
        List<Checked> files = intake.check(uploads);
        String hash = hash("reply|" + requestId + "|" + digest(body) + "|"
                + files.stream().map(Checked::sha256).collect(Collectors.joining(",")));
        UUID person = currentActor.actorId();
        String scopedKey = scopedKey(person, idempotencyKey);
        if (idempotency.find(REPLY_SCOPE, scopedKey, hash).isPresent()) {
            return detail(found);
        }
        found.requireOpen();
        List<StoredFile> stored = intake.store(files);
        lock(creditorId, found.getDebtorId());
        if (idempotency.find(REPLY_SCOPE, scopedKey, hash).isPresent()) {
            intake.discard(stored);
            return detail(load(requestId, creditorId));
        }
        CreditorRequest request = requests.findByIdForUpdate(requestId).orElseThrow();
        Guard.requireState(request.isOpen(), "creditor_request.closed", "O pedido já foi encerrado");
        Instant now = Instant.now(clock);
        requireWithinLimits(creditorId, request.getId(), files, stored, now, request.getContextType());
        idempotency.execute(REPLY_SCOPE, scopedKey, hash, () -> {
            boolean answeredQuestion = request.isAwaitingCreditor();
            int sequence = request.creditorInstructionMessage(now);
            RequestMessage message = messages.save(RequestMessage.text(request, sequence, AuthorType.CREDITOR, person,
                    body));
            List<UUID> documentIds = intake.register(request, message, files, stored);
            requests.save(request);
            auditTrail.record(AuditEntry.of("creditor_request.instruction_message_sent", RESOURCE, request.getId())
                    .creditor(creditorId)
                    .created("messageId", message.getId())
                    .created("sequence", sequence)
                    .created("documents", documentIds.size())
                    .meta("direction", "from_creditor")
                    .meta("answeredQuestion", answeredQuestion));
            metrics.message("from_creditor", lower(request.getContextType()));
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_MESSAGE_SENT, request)
                    .attr("direction", "from_creditor")
                    .attr("documents", documentIds.size())
                    .attr("answeredQuestion", answeredQuestion));
            return message.getId();
        });
        return detail(request);
    }

    // ------------------------------------------------------------------ leitura

    @Override
    @Transactional(readOnly = true)
    public PageResponse<InstructionItem> list(String tab, boolean mine, PageQuery page) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        Guard.require(tab != null && TABS.contains(tab), "creditor_request.tab_invalid", "Aba inválida");
        int size = Math.min(page.size(), MAX_PAGE);
        UUID person = currentActor.actorId();
        InstructionQueries.Page result = instructionQueries.ofCreditor(creditorId, person, tab, mine,
                page.page() * size, size);
        Map<UUID, TitleReference> refs = locations.references(result.rows().stream()
                .map(InstructionQueries.Row::titleId).filter(Objects::nonNull).collect(Collectors.toSet()));
        LocalDate today = today();
        List<InstructionItem> items = result.rows().stream().map(r -> item(r, refs, person, today)).toList();
        int totalPages = (int) ((result.total() + size - 1) / size);
        return new PageResponse<>(items, page.page(), size, result.total(), totalPages);
    }

    @Override
    @Transactional(readOnly = true)
    public InstructionDetail detail(UUID requestId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        return detail(load(requestId, creditorId));
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentContent download(UUID requestId, UUID documentId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        CreditorRequest request = load(requestId, creditorId);
        // documento → mensagem → pedido do credor do ator; qualquer quebra → o mesmo 404
        RequestDocument doc = documents.findById(documentId)
                .filter(RequestDocument::isAvailable)
                .filter(d -> d.getRequestId().equals(request.getId()) && d.getCreditorId().equals(creditorId))
                .filter(d -> messages.findById(d.getMessageId()).filter(m -> m.getRequestId().equals(request.getId()))
                        .isPresent())
                .orElseThrow(() -> ResourceNotFoundException.of("creditor_request_document", documentId));
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "creditor_request_document", "resourceId", documentId.toString(),
                        "category", FileCategory.CREDITOR_REQUEST_DOCUMENT.name(), "origin", "creditor_portal")));
        return new DocumentContent(doc.getFileName(), doc.getContentType(), doc.getSize(), doc.getSha256(),
                fileStorage.open(doc.getFileKey()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InstructionItem> similarOpen(String theme, String location, UUID titleId, UUID portfolioId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        Theme t = theme(theme);
        ContextType type = location(location);
        if (!RequestRouting.valid(t, type) || CreditorRequest.effectOf(t, type) == Effect.IMMEDIATE) {
            return Optional.empty();
        }
        Location loc = locations.forCreditor(type, titleId, portfolioId, creditorId);
        UUID person = currentActor.actorId();
        List<InstructionQueries.Row> rows = instructionQueries.openSimilar(creditorId, t.name(), type.name(),
                loc.contextId(), person);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Map<UUID, TitleReference> refs = loc.titleId() == null ? Map.of() : locations.references(Set.of(loc.titleId()));
        return Optional.of(item(rows.getFirst(), refs, person, today()));
    }

    // ------------------------------------------------------------------ suspensão imediata

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ImmediateStart prepareImmediate(ImmediateCommand command, String idempotencyKey) {
        UUID creditorId = creditor(Permission.CREDITOR_TITLE_SUSPEND);
        Guard.require(command != null && ("TITLE".equals(command.target()) || "CASE".equals(command.target())),
                "creditor_request.target_invalid", "Escolha o que suspender: o título ou a cobrança do devedor");
        Guard.require(command.titleId() != null, "creditor_request.title_required", "Escolha o título");
        CreditorSuspension.Reason reason = CreditorSuspension.reason(command.reasonCode());
        // motivo sensível sem texto livre, antes do MFA (não gasta o código; SEG-20261207-66)
        CreditorSuspension.requireNoteAllowed(reason, command.note() != null && !command.note().isBlank());
        String note = command.note() == null || command.note().isBlank() ? null : MessageText.normalize(command.note());
        requireKey(idempotencyKey);
        String hash = hash("immediate|" + command.target() + "|" + command.titleId() + "|" + reason + "|"
                + (note == null ? "" : digest(note)));
        UUID person = currentActor.actorId();
        String scopedKey = scopedKey(person, idempotencyKey);
        Optional<UUID> previous = idempotency.find(IMMEDIATE_SCOPE, scopedKey, hash);
        if (previous.isPresent()) {
            return new Replay(detail(load(previous.get(), creditorId)));
        }
        // travas primeiro (credor com espera curta; devedor compartilhada, que a anonimização espera); o contexto é lido
        // sem FOR SHARE (só o dono trava a linha, no comando)
        queries.lockCreditor(creditorId);
        TitleContext title = locations.creditorTitle(command.titleId());
        queries.lockDebtorForPost(title.debtorId());
        Guard.requireState(!queries.isDebtorAnonymized(title.debtorId()), "creditor_request.debtor_anonymized",
                "Os dados do devedor deste título foram eliminados: não é possível suspender a cobrança.");
        previous = idempotency.find(IMMEDIATE_SCOPE, scopedKey, hash);
        if (previous.isPresent()) {
            return new Replay(detail(load(previous.get(), creditorId)));
        }
        UUID caseId = "CASE".equals(command.target()) ? locations.creditorCase(command.titleId()).caseId()
                : locations.activeCaseOf(command.titleId()).orElse(null);
        Instant now = Instant.now(clock);
        InstructionQueries.ImmediateUsage usage = instructionQueries.immediateUsage(creditorId, person,
                MessageLimits.startOfDay(now, TimeConfig.BUSINESS_ZONE));
        String target = command.target().toLowerCase(Locale.ROOT);
        Optional<String> limit = InstructionLimits.exceeded(usage.person(), usage.creditor(), target);
        if (limit.isPresent()) {
            metrics.dailyLimit(limit.get());
            businessEvents.log(BusinessEvent.of(BusinessEventTypes.CREDITOR_REQUEST_DAILY_LIMIT).creditor(creditorId)
                    .attr("context", target).attr("limit", limit.get()));
            return new LimitReached(limit.get(), MessageLimits.secondsUntilMidnight(now, TimeConfig.BUSINESS_ZONE));
        }
        return new ReservedTicket(Ids.newId(), newProtocol(), creditorId, person, command.target(), title.titleId(),
                caseId, title.debtorId(), reason, note, scopedKey, hash);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public InstructionDetail recordImmediate(Ticket reserved, UUID caseId) {
        UUID creditorId = creditor(Permission.CREDITOR_TITLE_SUSPEND);
        UUID person = currentActor.actorId();
        if (!(reserved instanceof ReservedTicket ticket) || !ticket.creditorId().equals(creditorId)
                || !ticket.person().equals(person)) {
            throw new IllegalArgumentException("Pedido reservado por outro caminho ou por outra pessoa");
        }
        boolean onCase = "CASE".equals(ticket.target());
        Guard.requireState(!onCase || Objects.equals(caseId, ticket.caseId()), "creditor_request.case_changed",
                "A cobrança mudou durante a suspensão. Atualize a página e tente de novo");
        requireEffectRecorded(ticket, onCase);
        CreditorSuspension.Reason reason = ticket.reason();
        Location location = onCase
                ? new Location(ContextType.CASE, caseId, creditorId, ticket.debtorId(), ticket.titleId(), caseId)
                : new Location(ContextType.TITLE, ticket.titleId(), creditorId, ticket.debtorId(), ticket.titleId(),
                ticket.caseId());
        Instant now = Instant.now(clock);
        UUID id = idempotency.execute(IMMEDIATE_SCOPE, ticket.idempotencyKey(), ticket.requestHash(), () -> {
            CreditorRequest r = requests.saveAndFlush(CreditorRequest.immediate(ticket.requestId(), location, reason,
                    ticket.protocol(), person, now, null));
            messages.save(RequestMessage.system(r, r.systemRecord(now), MessageKind.ACTION_APPLIED,
                    (onCase ? "CASE_SUSPENDED:" : "TITLE_SUSPENDED:") + reason.name()));
            if (ticket.note() != null) {
                messages.save(RequestMessage.text(r, r.systemRecord(now), AuthorType.CREDITOR, person, ticket.note()));
            }
            requests.save(r);
            auditTrail.record(AuditEntry.of("creditor_request.opened", RESOURCE, r.getId())
                    .creditor(creditorId)
                    .created("protocol", r.getProtocol())
                    .created("theme", Theme.SUSPEND)
                    .created("location", location.type())
                    .created("effect", Effect.IMMEDIATE)
                    .created("reasonCode", reason)
                    .meta("titleId", ticket.titleId())
                    .meta("caseId", location.caseId())
                    .meta("note", ticket.note() != null));
            String target = lower(location.type());
            metrics.opened("suspend", "immediate");
            metrics.immediateAction(target);
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_OPENED, r)
                    .attr("location", target).attr("effect", "immediate"));
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_IMMEDIATE_ACTION_APPLIED, r)
                    .attr("target", target).attr("reason", reason));
            return r.getId();
        });
        return detail(load(id, creditorId));
    }

    @Override
    @Transactional(readOnly = true)
    public long awaitingYouCount() {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        return instructionQueries.awaitingCreditor(creditorId, currentActor.actorId());
    }

    /**
     * O pedido existe se e só se o efeito foi gravado (ADR 0018 item 4): confere no dono, pelas portas de leitura, que
     * o título está suspenso pelo portal com este pedido de origem, ou que o caso ativo tem a marca deste pedido. Sem
     * isso é erro de programação no orquestrador (comando pulado ou de outro alvo): falha e a transação é desfeita.
     */
    private void requireEffectRecorded(ReservedTicket ticket, boolean onCase) {
        boolean recorded;
        if (onCase) {
            recorded = locations.caseForCreditor(ticket.titleId())
                    .filter(c -> c.caseId().equals(ticket.caseId()) && c.creditorHold())
                    .filter(c -> ticket.requestId().equals(c.creditorHoldRequestId()))
                    .isPresent();
        } else {
            TitleContext t = locations.titleForCreditor(ticket.titleId());
            recorded = "SUSPENDED".equals(t.status()) && t.suspendedByCreditor()
                    && ticket.requestId().equals(t.creditorSuspensionRequestId());
        }
        if (!recorded) {
            throw new IllegalStateException("Suspensão imediata sem o efeito gravado no dono: pedido não registrado");
        }
    }

    /**
     * O que o passo 1 conferiu, guardado só aqui ({@link Ticket} opaco para o {@code creditorportal}; decisão 1958):
     * a pessoa e o credor que reservaram, o alvo, o título, o caso, o motivo, a observação e a chave da repetição.
     */
    record ReservedTicket(UUID requestId, String protocol, UUID creditorId, UUID person, String target, UUID titleId,
                          UUID caseId, UUID debtorId, CreditorSuspension.Reason reason, String note,
                          String idempotencyKey, String requestHash) implements Ticket {

        @Override
        public String toString() {
            // o texto do credor nunca em log
            return "Ticket[" + requestId + "]";
        }
    }

    // ------------------------------------------------------------------ apoio

    private UUID creditor(Permission permission) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(permission);
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /**
     * Pedido do credor do ator, visível à pessoa: a situação do devedor só para quem a enviou (dado sensível); outro
     * credor, contestação ou inexistente → o mesmo 404.
     */
    private CreditorRequest load(UUID requestId, UUID creditorId) {
        return requests.findById(requestId)
                .filter(CreditorRequest::isInstruction)
                .filter(r -> r.getCreditorId().equals(creditorId))
                .filter(r -> r.getTheme() != Theme.DEBTOR_SITUATION || r.getOpenedBy().equals(currentActor.actorId()))
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId));
    }

    private void lock(UUID creditorId, UUID debtorId) {
        queries.lockCreditor(creditorId);
        if (debtorId != null) {
            queries.lockDebtorForPost(debtorId);
            Guard.requireState(!queries.isDebtorAnonymized(debtorId), "creditor_request.debtor_anonymized",
                    "Os dados do devedor deste pedido foram eliminados: o pedido ficou só para leitura.");
        }
    }

    /** Tetos da C2 para a pessoa do credor (mensagens e bytes por dia, documentos por pedido), contados no banco. */
    private void requireWithinLimits(UUID creditorId, UUID requestId, List<Checked> files, List<StoredFile> stored,
                                     Instant now, ContextType type) {
        long bytes = RequestDocumentIntake.bytes(files);
        MessageLimits.Usage usage = queries.usage(creditorId, null, requestId,
                MessageLimits.startOfDay(now, TimeConfig.BUSINESS_ZONE));
        MessageLimits.exceeded(usage, files.size(), bytes).ifPresent(limit -> {
            intake.discard(stored);
            metrics.dailyLimit(limit);
            businessEvents.log(BusinessEvent.of(BusinessEventTypes.CREDITOR_REQUEST_DAILY_LIMIT).creditor(creditorId)
                    .attr("context", lower(type)).attr("limit", limit));
            throw new LimitExceededException("creditor_request.daily_limit",
                    "O limite diário de mensagens ou documentos foi atingido. Tente de novo amanhã ou fale com a assessoria.",
                    MessageLimits.secondsUntilMidnight(now, TimeConfig.BUSINESS_ZONE));
        });
    }

    private InstructionDetail detail(CreditorRequest r) {
        UUID person = currentActor.actorId();
        Map<UUID, TitleReference> refs = r.getTitleId() == null ? Map.of()
                : locations.references(Set.of(r.getTitleId()));
        List<RequestMessage> all = messages.findByRequestIdOrderBySequenceNumberAsc(r.getId());
        Map<UUID, List<RequestDocument>> byMessage = documents.findByRequestIdOrderByCreatedAtAsc(r.getId()).stream()
                .collect(Collectors.groupingBy(RequestDocument::getMessageId));
        List<InstructionMessage> items = all.stream().map(m -> new InstructionMessage(m.getId(), m.getSequenceNumber(),
                m.getKind().name(), author(m, person), m.getCreatedAt(), m.getBody(), m.getSystemCode(),
                byMessage.getOrDefault(m.getId(), List.of()).stream().map(CreditorRequestService::document).toList()))
                .toList();
        boolean resumed = all.stream().anyMatch(m -> m.getSystemCode() != null && m.getSystemCode().startsWith("RESUMED"));
        boolean canReply = r.isOpen() && currentActor.get().has(Permission.CREDITOR_REQUEST_SEND);
        return new InstructionDetail(item(r, refs, person, today()),
                r.getReasonCode() == null ? null : r.getReasonCode().name(), canReply, resumed, items);
    }

    /** O credor nunca vê quem respondeu na assessoria: só "Assessoria". */
    private static String author(RequestMessage m, UUID me) {
        return switch (m.getAuthorType()) {
            case CREDITOR -> me.equals(m.getAuthorId()) ? "YOU" : "TEAM";
            case USER -> "AGENCY";
            case SYSTEM -> "SYSTEM";
        };
    }

    private static InstructionItem item(CreditorRequest r, Map<UUID, TitleReference> refs, UUID person,
                                        LocalDate today) {
        TitleReference ref = r.getTitleId() == null ? null : refs.get(r.getTitleId());
        return new InstructionItem(r.getId(), r.getProtocol(), r.getTheme().name(), r.getContextType().name(),
                r.getEffect().name(), InstructionSituation.of(r.getStatus().name(),
                r.getStage() == null ? null : r.getStage().name(),
                r.getClosedReason() == null ? null : r.getClosedReason().name()),
                r.getTitleId(), ref == null ? null : ref.displayReference(), ref == null || ref.unavailable(),
                r.getContextType() == ContextType.PORTFOLIO ? r.getContextId() : null, r.getCreatedAt(),
                r.isAwaitingCreditor(), r.getCreditorDueOn(), r.isOpen() ? r.getAgencyDueOn() : null,
                r.getLastMessageAt(), person.equals(r.getOpenedBy()));
    }

    private static InstructionItem item(InstructionQueries.Row r, Map<UUID, TitleReference> refs, UUID person,
                                        LocalDate today) {
        TitleReference ref = r.titleId() == null ? null : refs.get(r.titleId());
        boolean open = "OPEN".equals(r.status());
        return new InstructionItem(r.id(), r.protocol(), r.theme(), r.contextType(), r.effect(),
                InstructionSituation.of(r.status(), r.stage(), r.closedReason()), r.titleId(),
                ref == null ? null : ref.displayReference(), r.titleId() != null && (ref == null || ref.unavailable()),
                "PORTFOLIO".equals(r.contextType()) ? r.contextId() : null, r.createdAt(),
                open && r.awaitingCreditorSince() != null, r.creditorDueOn(), open ? r.agencyDueOn() : null,
                r.lastMessageAt(), person.equals(r.openedBy()));
    }

    private String newProtocol() {
        for (int i = 0; i < PROTOCOL_ATTEMPTS; i++) {
            String candidate = RequestProtocol.next();
            if (!instructionQueries.protocolExists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Protocolo do pedido do credor sem valor livre depois de várias tentativas");
    }

    private static Theme theme(String value) {
        try {
            Theme t = Theme.valueOf(value == null ? "" : value.trim());
            Guard.require(t != Theme.DISPUTE_MESSAGE, "creditor_request.theme_invalid", "Escolha o tema");
            return t;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("creditor_request.theme_invalid",
                    "Escolha o tema");
        }
    }

    private static ContextType location(String value) {
        try {
            ContextType t = ContextType.valueOf(value == null ? "" : value.trim());
            Guard.require(t != ContextType.DISPUTE, "creditor_request.location_invalid", "Escolha onde a instrução vale");
            return t;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("creditor_request.location_invalid",
                    "Escolha onde a instrução vale");
        }
    }

    private static void requireKey(String key) {
        Guard.require(key != null && IDEMPOTENCY_KEY.matcher(key).matches(), "creditor_request.key_invalid",
                "Envio sem identificador válido. Atualize a página e tente de novo.");
    }

    private static String scopedKey(UUID person, String key) {
        return "cu:" + person + ":" + key;
    }

    /** HMAC do texto por assessoria (chave de blind index), como a C2: nunca em claro nem hash sem chave. */
    private String digest(String text) {
        return blindIndex.of(currentActor.tenantId(), CreditorRequestService.TEXT_DIGEST_PURPOSE, text);
    }

    private static String hash(String canonical) {
        return RequestDocumentIntake.sha256(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
