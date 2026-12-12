package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.collection.application.port.in.requests.CaseRequestContexts.CaseContext;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DeskDocument;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DocumentContent;
import br.com.gestorcobranca.creditorrequest.application.port.out.InstructionQueries;
import br.com.gestorcobranca.creditorrequest.application.port.out.InstructionQueries.Visible;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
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
import br.com.gestorcobranca.creditorrequest.domain.service.RequestRouting;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts.TitleContext;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts.TitleReference;
import br.com.gestorcobranca.identity.application.port.in.UserDisplayNames;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Instruções do credor na assessoria (Portal 3, ADR 0018). A regra de quem vê e quem age é a do
 * {@link RequestRouting}; o escopo de credores e o do dono do local (título, carteira) são conferidos antes. Cada ação
 * trava o pedido ({@code FOR UPDATE}), grava a auditoria só com ids e códigos e um registro do sistema na conversa,
 * que o credor vê.
 */
@Service
@Transactional
class CreditorInstructionDeskService implements CreditorInstructionDeskUseCases {

    private static final String RESOURCE = "creditor_request";
    private static final int MAX_PAGE = 50;
    private static final Set<String> SITUATIONS = Set.of("OPEN", "RECEIVED", "IN_ANALYSIS", "AWAITING_CREDITOR",
            "TO_ACKNOWLEDGE", "DONE", "DECLINED", "CLOSED");

    private final InstructionLocations locations;
    private final CreditorRequestRepository requests;
    private final RequestMessageRepository messages;
    private final RequestDocumentRepository documents;
    private final InstructionQueries queries;
    private final AgencyCalendar calendar;
    private final UserDisplayNames userNames;
    private final FileStorage fileStorage;
    private final CurrentActor currentActor;
    private final AccessScope accessScope;
    private final AccessLogger accessLogger;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final CreditorRequestMetrics metrics;
    private final Clock clock;

    CreditorInstructionDeskService(InstructionLocations locations, CreditorRequestRepository requests,
                                   RequestMessageRepository messages, RequestDocumentRepository documents,
                                   InstructionQueries queries, AgencyCalendar calendar, UserDisplayNames userNames,
                                   FileStorage fileStorage, CurrentActor currentActor, AccessScope accessScope,
                                   AccessLogger accessLogger, AuditTrail auditTrail,
                                   BusinessEventLogger businessEvents, CreditorRequestMetrics metrics, Clock clock) {
        this.locations = locations;
        this.requests = requests;
        this.messages = messages;
        this.documents = documents;
        this.queries = queries;
        this.calendar = calendar;
        this.userNames = userNames;
        this.fileStorage = fileStorage;
        this.currentActor = currentActor;
        this.accessScope = accessScope;
        this.accessLogger = accessLogger;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ central e ficha

    @Override
    @Transactional(readOnly = true)
    public PageResponse<InstructionRow> search(InstructionQuery query, PageQuery page) {
        Actor actor = user();
        List<Theme> themes = RequestRouting.THEMES;
        if (query.theme() != null && !query.theme().isBlank()) {
            themes = List.of(instructionTheme(query.theme()));
        }
        String location = blankToNull(query.location());
        Guard.require(location == null || RequestRouting.LOCATIONS.stream().anyMatch(l -> l.name().equals(location)),
                "creditor_request.location_invalid", "Local inválido");
        String situation = blankToNull(query.situation());
        Guard.require(situation == null || SITUATIONS.contains(situation), "creditor_request.situation_invalid",
                "Situação inválida");
        Set<UUID> scope = scope();
        if (query.creditorId() != null && !accessScope.canAccessCreditor(query.creditorId())) {
            // credor fora do escopo: lista vazia, sem revelar se existe
            scope = Set.of();
        }
        RequestRouting.Visibility visibility = RequestRouting.visibility(actor.permissions(), themes);
        Visible visible = visible(visibility);
        int size = Math.min(page.size(), MAX_PAGE);
        LocalDate today = today();
        InstructionQueries.Page result = queries.search(visible, scope, new InstructionQueries.Filter(
                        themes.size() == 1 ? themes.getFirst().name() : null, location, situation, query.creditorId(),
                        query.mine() ? actor.id() : null, query.overdue()), today, page.page() * size, size);
        Map<UUID, TitleReference> refs = locations.references(result.rows().stream()
                .map(InstructionQueries.Row::titleId).filter(Objects::nonNull).collect(Collectors.toSet()));
        List<InstructionRow> rows = result.rows().stream().map(r -> row(r, refs, visibility, visible, today)).toList();
        int totalPages = (int) ((result.total() + size - 1) / size);
        return new PageResponse<>(rows, page.page(), size, result.total(), totalPages);
    }

    @Override
    @Transactional(readOnly = true)
    public InstructionView detail(UUID requestId) {
        Access access = access(requestId);
        InstructionView view = view(access);
        if (view.messages().stream().anyMatch(m -> m.text() != null)) {
            // uma vez por abertura: o texto do credor pode trazer dado pessoal
            accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(),
                    Map.of("resource", RESOURCE, "resourceId", requestId.toString(), "fields", "messages")));
        }
        return view;
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentContent openDocument(UUID requestId, UUID documentId) {
        Access access = access(requestId);
        RequestDocument doc = documents.findById(documentId)
                .filter(d -> d.getRequestId().equals(requestId)
                        && d.getCreditorId().equals(access.request().getCreditorId()))
                .filter(RequestDocument::isAvailable)
                .orElseThrow(() -> ResourceNotFoundException.of("creditor_request_document", documentId));
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "creditor_request_document", "resourceId", documentId.toString(),
                        "category", FileCategory.CREDITOR_REQUEST_DOCUMENT.name(), "origin", "internal")));
        return new DocumentContent(doc.getFileName(), doc.getContentType(), doc.getSize(), doc.getSha256(),
                doc.getVerdict() == RequestDocument.Verdict.NOT_SCANNED, fileStorage.open(doc.getFileKey()));
    }

    // ------------------------------------------------------------------ ações

    @Override
    public InstructionView take(UUID requestId) {
        Access access = actable(requestId);
        CreditorRequest r = access.request();
        Instant now = Instant.now(clock);
        if (r.take(currentActor.actorId())) {
            system(r, MessageKind.SITUATION_CHANGED, "IN_ANALYSIS", now);
            requests.save(r);
            auditTrail.record(AuditEntry.of("creditor_request.taken", RESOURCE, r.getId())
                    .creditor(r.getCreditorId())
                    .change("stage", "RECEIVED", "IN_ANALYSIS")
                    .meta("assigneeUserId", currentActor.actorId()));
        }
        return view(access.with(r));
    }

    @Override
    public InstructionView acknowledge(UUID requestId) {
        Access access = actable(requestId);
        CreditorRequest r = access.request();
        Instant now = Instant.now(clock);
        boolean wasOpen = r.isOpen();
        boolean overdue = r.isAgencyOverdue(today());
        r.acknowledge(currentActor.actorId(), now);
        if (wasOpen) {
            system(r, MessageKind.SITUATION_CHANGED, "ACKNOWLEDGED", now);
        }
        requests.save(r);
        auditTrail.record(AuditEntry.of("creditor_request.acknowledged", RESOURCE, r.getId())
                .creditor(r.getCreditorId())
                .meta("effect", r.getEffect())
                .meta("closed", wasOpen)
                .meta("overdue", overdue));
        String theme = lower(r.getRoutedTheme());
        metrics.responseTime(theme, Duration.between(r.getCreatedAt(), now));
        if (wasOpen) {
            metrics.closed(theme, "acknowledged", overdue);
        }
        businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_ACKNOWLEDGED, r)
                .attr("effect", lower(r.getEffect())).attr("overdue", overdue));
        return view(access.with(r));
    }

    @Override
    public InstructionView complete(UUID requestId, String effectReference, String answer) {
        Access access = actable(requestId);
        boolean hasAnswer = answer != null && !answer.isBlank();
        Guard.require(hasAnswer || (effectReference != null && !effectReference.isBlank()),
                "creditor_request.completion_required",
                "Informe a referência da mudança feita ou escreva a resposta ao credor");
        String body = hasAnswer ? MessageText.normalize(answer) : null;
        CreditorRequest r = access.request();
        Instant now = Instant.now(clock);
        boolean overdue = r.isAgencyOverdue(today());
        if (body != null) {
            int sequence = r.agencyInstructionMessage(now, false, null);
            messages.save(RequestMessage.text(r, sequence, AuthorType.USER, currentActor.actorId(), body));
        }
        r.complete(effectReference, now);
        system(r, MessageKind.SITUATION_CHANGED, "COMPLETED", now);
        requests.save(r);
        auditTrail.record(AuditEntry.of("creditor_request.completed", RESOURCE, r.getId())
                .creditor(r.getCreditorId())
                .change("status", "OPEN", "CLOSED")
                .meta("closedReason", "COMPLETED")
                .meta("effectReference", r.getEffectReference())
                .meta("answer", body != null)
                .meta("overdue", overdue));
        closedMetrics(r, "completed", overdue, now);
        businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_COMPLETED, r)
                .attr("overdue", overdue));
        return view(access.with(r));
    }

    @Override
    public InstructionView decline(UUID requestId, String reason) {
        Access access = actable(requestId);
        String body = MessageText.normalize(reason);
        CreditorRequest r = access.request();
        // registro (Informação, Situação do devedor) fecha só com "Ciente" (decisões 1942 e 1961), antes da mensagem
        r.requireDeclinable();
        Instant now = Instant.now(clock);
        boolean overdue = r.isAgencyOverdue(today());
        int sequence = r.agencyInstructionMessage(now, false, null);
        messages.save(RequestMessage.text(r, sequence, AuthorType.USER, currentActor.actorId(), body));
        r.decline(now);
        system(r, MessageKind.SITUATION_CHANGED, "DECLINED", now);
        requests.save(r);
        auditTrail.record(AuditEntry.of("creditor_request.declined", RESOURCE, r.getId())
                .creditor(r.getCreditorId())
                .change("status", "OPEN", "CLOSED")
                .meta("closedReason", "DECLINED")
                .meta("overdue", overdue));
        closedMetrics(r, "declined", overdue, now);
        businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_DECLINED, r)
                .attr("overdue", overdue));
        return view(access.with(r));
    }

    @Override
    public Optional<InstructionView> reclassify(UUID requestId, String theme) {
        user();
        Theme target = instructionTheme(theme);
        // trava antes da primeira leitura: a regra de quem reclassifica vale para o tema atual, não para um lido antes
        Access access = accessTo(lockInstruction(requestId));
        CreditorRequest r = access.request();
        if (!RequestRouting.canReclassify(currentActor.get().permissions(), r.getRoutedTheme(), r.getContextType(),
                access.assignee())) {
            throw denied(requestId, "reclassify");
        }
        Theme previous = r.reclassify(target);
        Instant now = Instant.now(clock);
        system(r, MessageKind.RECLASSIFIED, "RECLASSIFIED:" + target.name(), now);
        requests.save(r);
        auditTrail.record(AuditEntry.of("creditor_request.triaged", RESOURCE, r.getId())
                .creditor(r.getCreditorId())
                .change("routedTheme", previous, target));
        businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_TRIAGED, r)
                .attr("from", lower(previous)).attr("to", lower(target)));
        // quem reclassificou pode deixar de ver o pedido (outro tema): a ficha só se ainda o vê; senão vazio (204 na
        // borda), com a reclassificação gravada (decisão 1954)
        return findAccess(r).map(this::view);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean openable(UUID requestId) {
        if (requestId == null || !currentActor.get().isUser()) {
            return false;
        }
        // sem log de acesso nem de dado sensível: só diz se o link para a ficha leva a algum lugar (decisão 1953)
        return requests.findById(requestId).filter(CreditorRequest::isInstruction).flatMap(this::findAccess)
                .isPresent();
    }

    @Override
    public InstructionView reply(UUID requestId, String text, boolean question) {
        Access access = actable(requestId);
        Guard.require(access.request().getRoutedTheme() != Theme.DEBTOR_SITUATION, "creditor_request.reply_not_allowed",
                "A situação do devedor não é respondida ao credor: marque \"Ciente\" depois de registrar no Compliance");
        String body = MessageText.normalize(text);
        CreditorRequest r = access.request();
        Instant now = Instant.now(clock);
        LocalDate creditorDueOn = question ? calendar.dueOn(today(), AgencyDeadline.CREDITOR_BUSINESS_DAYS) : null;
        int sequence = r.agencyInstructionMessage(now, question, creditorDueOn);
        RequestMessage message = messages.save(RequestMessage.text(r, sequence, AuthorType.USER,
                currentActor.actorId(), body));
        requests.save(r);
        auditTrail.record(AuditEntry.of("creditor_request.message_answered", RESOURCE, r.getId())
                .creditor(r.getCreditorId())
                .created("messageId", message.getId())
                .created("sequence", sequence)
                .meta("direction", "to_creditor")
                .meta("question", question)
                .meta("creditorDueOn", creditorDueOn));
        metrics.message("to_creditor", lower(r.getContextType()));
        businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_MESSAGE_ANSWERED, r)
                .attr("direction", "to_creditor").attr("question", question));
        return view(access.with(r));
    }

    // ------------------------------------------------------------------ acesso

    /**
     * Como o usuário enxerga o pedido.
     *
     * @param managed  age com acesso pleno (permissão do tema)
     * @param assignee age como responsável do caso
     * @param readOnly só lê (triagem e acompanhamento)
     */
    private record Access(CreditorRequest request, boolean managed, boolean assignee, boolean readOnly) {

        boolean canAct() {
            return managed || assignee;
        }

        Access with(CreditorRequest updated) {
            return new Access(updated, managed, assignee, readOnly);
        }
    }

    /** Pedido que o usuário vê; fora do escopo, contestação, tema sem acesso ou inexistente → o mesmo 404. */
    private Access access(UUID requestId) {
        user();
        return accessTo(requests.findById(requestId).filter(CreditorRequest::isInstruction)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId)));
    }

    /**
     * Para agir: trava o pedido ({@code FOR UPDATE}) antes da primeira leitura e decide o acesso sobre a linha travada
     * (tema, responsável e situação atuais); lê mas não age → 403.
     */
    private Access actable(UUID requestId) {
        user();
        Access access = accessTo(lockInstruction(requestId));
        if (!access.canAct()) {
            throw denied(requestId, "act");
        }
        return access;
    }

    private CreditorRequest lockInstruction(UUID requestId) {
        return requests.findByIdForUpdate(requestId).filter(CreditorRequest::isInstruction)
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, requestId));
    }

    /** Escopo de credores (404 registrado), regra do tema e escopo do dono do local; nada disso → 404. */
    private Access accessTo(CreditorRequest r) {
        accessScope.requireVisible(RESOURCE, r.getId(), r.getCreditorId());
        Access access = findAccess(r).orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, r.getId()));
        // o dono do local confere o escopo dele (título e carteira)
        locations.requireAgencyVisible(r);
        return access;
    }

    /** Como o usuário enxerga o pedido, sem lançar nem registrar: vazio quando não o vê. */
    private Optional<Access> findAccess(CreditorRequest r) {
        Actor actor = currentActor.get();
        if (!actor.isUser() || !accessScope.canAccessCreditor(r.getCreditorId())) {
            return Optional.empty();
        }
        RequestRouting.Route route = RequestRouting.of(r.getRoutedTheme(), r.getContextType());
        Set<Permission> granted = actor.permissions();
        boolean managed = route.managedBy(granted);
        boolean assignee = !managed && route.workedByAssigneeWith(granted) && r.getCaseId() != null
                && locations.activeCasesOfCurrentUser().contains(r.getCaseId());
        boolean readOnly = !managed && !assignee && granted.contains(Permission.CREDITOR_REQUEST_MANAGE)
                && !r.getRoutedTheme().isConformity();
        if (!managed && !assignee && !readOnly) {
            return Optional.empty();
        }
        return Optional.of(new Access(r, managed, assignee, readOnly));
    }

    /** Lê mas não age (triagem e acompanhamento): 403, com registro no log de acesso. */
    private ScopeAccessDeniedException denied(UUID requestId, String action) {
        accessLogger.log(AccessEvent.of(AccessEventType.ACCESS_DENIED, currentActor.get(),
                Map.of("resource", RESOURCE, "resourceId", requestId.toString(), "action", action)));
        return new ScopeAccessDeniedException();
    }

    private Actor user() {
        Actor actor = currentActor.get();
        if (!actor.isUser()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        return actor;
    }

    private Set<UUID> scope() {
        return accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
    }

    /** Pares visíveis; os do responsável valem nos casos ativos atribuídos ao usuário (decisão 1960). */
    private Visible visible(RequestRouting.Visibility visibility) {
        Set<UUID> cases = visibility.asAssignee().isEmpty() ? Set.of() : locations.activeCasesOfCurrentUser();
        return new Visible(visibility.readable(), visibility.asAssignee(), cases);
    }

    // ------------------------------------------------------------------ apoio

    private void system(CreditorRequest r, MessageKind kind, String code, Instant now) {
        messages.save(RequestMessage.system(r, r.systemRecord(now), kind, code));
    }

    private void closedMetrics(CreditorRequest r, String outcome, boolean overdue, Instant now) {
        String theme = lower(r.getRoutedTheme());
        metrics.closed(theme, outcome, overdue);
        metrics.responseTime(theme, Duration.between(r.getCreatedAt(), now));
    }

    private InstructionView view(Access access) {
        CreditorRequest r = access.request();
        LocalDate today = today();
        Map<UUID, TitleReference> refs = r.getTitleId() == null ? Map.of()
                : locations.references(Set.of(r.getTitleId()));
        List<RequestMessage> all = messages.findByRequestIdOrderBySequenceNumberAsc(r.getId());
        Map<UUID, List<RequestDocument>> byMessage = documents.findByRequestIdOrderByCreatedAtAsc(r.getId()).stream()
                .collect(Collectors.groupingBy(RequestDocument::getMessageId));
        Map<UUID, String> names = userNames.resolve(Stream.concat(all.stream()
                                .filter(m -> m.getAuthorType() == AuthorType.USER && m.getAuthorId() != null)
                                .map(RequestMessage::getAuthorId),
                        Stream.of(r.getAcknowledgedBy(), r.getAssigneeUserId()).filter(Objects::nonNull))
                        .distinct().limit(UserDisplayNames.MAX_IDS).toList())
                .stream().collect(Collectors.toMap(UserDisplayNames.UserName::id, UserDisplayNames.UserName::name,
                        (a, b) -> a));
        List<InstructionMessage> items = all.stream().map(m -> new InstructionMessage(m.getId(), m.getSequenceNumber(),
                m.getKind().name(), m.getAuthorType().name(),
                // id só do usuário da assessoria; o da pessoa do credor não sai (RC-10)
                m.getAuthorType() == AuthorType.USER ? m.getAuthorId() : null,
                m.getAuthorType() == AuthorType.USER ? names.get(m.getAuthorId()) : null, m.getCreatedAt(),
                m.getBody(), m.getSystemCode(), m.getAnonymizedAt() != null,
                byMessage.getOrDefault(m.getId(), List.of()).stream().map(CreditorInstructionDeskService::document)
                        .toList())).toList();
        boolean holdActive = holdActive(r);
        return new InstructionView(row(r, refs, access, today), r.getReasonCode() == null ? null
                : r.getReasonCode().name(), r.getEffectReference(), r.getAcknowledgedAt(), r.getAcknowledgedBy(),
                r.getAcknowledgedBy() == null ? null : names.get(r.getAcknowledgedBy()),
                r.getAssigneeUserId() == null ? null : names.get(r.getAssigneeUserId()), holdActive,
                actions(access, holdActive), items);
    }

    /**
     * A suspensão imediata deste pedido ainda vale no dono: o título suspenso pelo portal com este pedido de origem, ou
     * o caso ativo com a marca deste pedido (decisão 1958). Outra suspensão do mesmo título ou caso não conta.
     */
    private boolean holdActive(CreditorRequest r) {
        if (r.getEffect() != Effect.IMMEDIATE) {
            return false;
        }
        if (r.getContextType() == ContextType.TITLE) {
            TitleContext t = locations.titleForAgency(r.getTitleId());
            return "SUSPENDED".equals(t.status()) && t.suspendedByCreditor()
                    && r.getId().equals(t.creditorSuspensionRequestId());
        }
        CaseContext c = locations.caseForAgency(r.getCaseId());
        return c.active() && c.creditorHold() && r.getId().equals(c.creditorHoldRequestId());
    }

    private List<String> actions(Access access, boolean holdActive) {
        CreditorRequest r = access.request();
        Set<Permission> granted = currentActor.get().permissions();
        boolean information = r.getRoutedTheme() == Theme.INFORMATION || r.getRoutedTheme() == Theme.DEBTOR_SITUATION;
        List<String> actions = new ArrayList<>();
        if (access.canAct()) {
            if (r.isOpen() && !(r.getStage() != null && "IN_ANALYSIS".equals(r.getStage().name())
                    && currentActor.actorId().equals(r.getAssigneeUserId()))) {
                actions.add("TAKE");
            }
            if (r.getAcknowledgedAt() == null && (r.getEffect() == Effect.IMMEDIATE || (r.isOpen() && information))) {
                actions.add("ACKNOWLEDGE");
            }
            if (r.isOpen() && !information) {
                actions.add("COMPLETE");
                actions.add("DECLINE");
            }
            if (r.isOpen() && r.getRoutedTheme() != Theme.DEBTOR_SITUATION) {
                actions.add("REPLY");
            }
        }
        if (r.isOpen() && RequestRouting.canReclassify(granted, r.getRoutedTheme(), r.getContextType(),
                access.assignee())) {
            actions.add("RECLASSIFY");
        }
        // a retomada é feita no dono (título ou caso), com o motivo; a tela só mostra o atalho com a permissão dele
        if (holdActive && r.getContextType() == ContextType.TITLE && granted.contains(Permission.DEBT_TITLE_MANAGE)) {
            actions.add("RESUME_TITLE");
        }
        if (holdActive && r.getContextType() == ContextType.CASE && granted.contains(Permission.CASE_MANAGE)) {
            actions.add("RESUME_CASE");
        }
        return List.copyOf(actions);
    }

    private InstructionRow row(CreditorRequest r, Map<UUID, TitleReference> refs, Access access, LocalDate today) {
        TitleReference ref = r.getTitleId() == null ? null : refs.get(r.getTitleId());
        return new InstructionRow(r.getId(), r.getProtocol(), r.getCreditorId(), r.getTheme().name(),
                r.getRoutedTheme().name(), r.getContextType().name(), r.getEffect().name(),
                InstructionSituation.of(r.getStatus().name(), r.getStage() == null ? null : r.getStage().name(),
                        r.getClosedReason() == null ? null : r.getClosedReason().name()),
                r.getEffect() == Effect.IMMEDIATE && r.getAcknowledgedAt() == null, r.isAwaitingCreditor(),
                r.getTitleId(), ref == null || ref.unavailable() ? null : ref.displayReference(), r.getCaseId(),
                r.getContextType() == ContextType.PORTFOLIO ? r.getContextId() : null, r.getAssigneeUserId(),
                r.getCreatedAt(), r.isOpen() ? r.getAgencyDueOn() : null, r.isOpen() && r.isAgencyOverdue(today),
                r.getLastMessageAt(), access.readOnly());
    }

    private static InstructionRow row(InstructionQueries.Row r, Map<UUID, TitleReference> refs,
                                      RequestRouting.Visibility visibility, Visible visible, LocalDate today) {
        TitleReference ref = r.titleId() == null ? null : refs.get(r.titleId());
        String key = r.routedTheme() + ":" + r.contextType();
        boolean acts = visibility.managed().contains(key)
                || (visibility.asAssignee().contains(key) && r.caseId() != null
                && visible.assigneeCases().contains(r.caseId()));
        boolean open = "OPEN".equals(r.status());
        return new InstructionRow(r.id(), r.protocol(), r.creditorId(), r.theme(), r.routedTheme(), r.contextType(),
                r.effect(), InstructionSituation.of(r.status(), r.stage(), r.closedReason()),
                "IMMEDIATE".equals(r.effect()) && r.acknowledgedAt() == null, open && r.awaitingCreditorSince() != null,
                r.titleId(), ref == null || ref.unavailable() ? null : ref.displayReference(), r.caseId(),
                "PORTFOLIO".equals(r.contextType()) ? r.contextId() : null, r.assigneeUserId(), r.createdAt(),
                open ? r.agencyDueOn() : null, open && r.agencyDueOn() != null && r.agencyDueOn().isBefore(today),
                r.lastMessageAt(), !acts);
    }

    /** Nas instruções só o credor envia documentos (a resposta da assessoria continua só com texto, decisão 2066). */
    private static DeskDocument document(RequestDocument d) {
        return new DeskDocument(d.getId(), d.getFileName(), d.getContentType(), d.getSize(), d.getSha256(),
                d.getStatus().name(), d.getVerdict() == null ? null : d.getVerdict().name(),
                d.getAttachedEvidenceId(), d.getAttachedAt(), false);
    }

    private static Theme instructionTheme(String value) {
        try {
            Theme t = Theme.valueOf(value == null ? "" : value.trim());
            Guard.require(t != Theme.DISPUTE_MESSAGE, "creditor_request.theme_invalid", "Tema inválido");
            return t;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("creditor_request.theme_invalid", "Tema inválido");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
