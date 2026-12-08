package br.com.gestorcobranca.settlement.application.service;

import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases;
import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences.TitleDisplay;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.MovementRow;
import br.com.gestorcobranca.settlement.application.port.out.SettlementSources;
import br.com.gestorcobranca.settlement.application.service.reconciliation.MovementReader;
import br.com.gestorcobranca.settlement.application.service.reconciliation.MovementReader.MovementLine;
import br.com.gestorcobranca.settlement.application.service.reconciliation.ReconciliationFileGenerator;
import br.com.gestorcobranca.settlement.application.service.reconciliation.ReconciliationFileGenerator.GeneratedFile;
import br.com.gestorcobranca.settlement.application.service.reconciliation.ReconciliationFileWriter;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.settlement.application.port.in.SettlementPositionUseCases.DailyPoint;
import br.com.gestorcobranca.settlement.application.port.in.SettlementPositionUseCases.PositionView;
import br.com.gestorcobranca.settlement.domain.model.ResponseOrigin;
import br.com.gestorcobranca.settlement.domain.model.SettlementExport;
import br.com.gestorcobranca.settlement.domain.model.SettlementStatement;
import br.com.gestorcobranca.settlement.domain.model.StatementCreditorTerm;
import br.com.gestorcobranca.settlement.domain.model.StatementStatus;
import br.com.gestorcobranca.settlement.domain.repository.SettlementStatementRepository;
import br.com.gestorcobranca.settlement.domain.service.StatementResponseDeadline;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Money;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.json.JsonCodec;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.StepUpProofs;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Prestação de contas no portal do credor (ADR 0011, fatia 4). O credor vem sempre do ator ({@code CREDITOR}, um único
 * credor); demonstrativo de outro credor ou ainda não enviado responde 404 (sem revelar a existência). As respostas usam
 * as mesmas transições do domínio que a assessoria usa ao registrar a resposta recebida por outro canal, com origem
 * {@code CREDITOR_PORTAL} e o termo (prova) gravado junto.
 */
@Service
@Transactional
class CreditorSettlementService implements CreditorSettlementUseCases {

    private static final String RESOURCE = SettlementStatementService.RESOURCE;
    private static final Set<StatementStatus> VISIBLE = Set.of(StatementStatus.SENT, StatementStatus.ACKNOWLEDGED,
            StatementStatus.CONTESTED);
    private static final Set<String> MOVEMENT_KINDS = Set.of("PAYMENT", "REVERSAL", "DISCOUNT", "DISCOUNT_REVERSAL");
    /** Período máximo do arquivo de baixas (RS-134). */
    static final int MAX_PERIOD_DAYS = 366;

    private final SettlementStatementRepository statements;
    private final SettlementPositionService positions;
    private final FileStorage storage;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final SettlementMetrics metrics;
    private final JsonCodec json;
    private final Clock clock;
    private final StepUpProofs stepUpProofs;
    private final CreditorPortalReadTimeout readTimeout;
    private final ReconciliationMovements movements;
    private final MovementReader movementReader;
    private final ReconciliationFileGenerator reconciliationFiles;
    private final SettlementSources sources;

    CreditorSettlementService(SettlementStatementRepository statements, SettlementPositionService positions,
                              FileStorage storage, AccessScope accessScope, CurrentActor currentActor,
                              AccessLogger accessLogger, AuditTrail auditTrail, BusinessEventLogger businessEvents,
                              SettlementMetrics metrics, JsonCodec json, Clock clock, StepUpProofs stepUpProofs,
                              CreditorPortalReadTimeout readTimeout, ReconciliationMovements movements,
                              MovementReader movementReader, ReconciliationFileGenerator reconciliationFiles,
                              SettlementSources sources) {
        this.movements = movements;
        this.movementReader = movementReader;
        this.reconciliationFiles = reconciliationFiles;
        this.sources = sources;
        this.statements = statements;
        this.positions = positions;
        this.storage = storage;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.json = json;
        this.clock = clock;
        this.stepUpProofs = stepUpProofs;
        this.readTimeout = readTimeout;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditorStatementSummary> statements() {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        LocalDate today = today();
        return statements.findByCreditorIdOrderByPeriodStartDesc(creditorId).stream()
                .filter(s -> VISIBLE.contains(s.getStatus()))
                .map(s -> summary(s, today)).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorStatementDetail statement(UUID statementId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        return detail(load(statementId, creditorId, false));
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorOpenPeriod openPeriod() {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        readTimeout.apply();
        PositionView p = positions.positionWithoutAccessCheck(creditorId);
        return new CreditorOpenPeriod(p.periodStart(), p.asOf(), p.expectedPeriodEnd(), p.totals().recovered(),
                p.totals().netTransfer(), p.direction(), p.calculatedAt(), daily(p.daily()), daily(p.previousDaily()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditorStatementSummary> awaitingResponse() {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        readTimeout.apply();
        LocalDate today = today();
        return statements.findAwaitingCreditorResponse(creditorId).stream()
                .map(s -> summary(s, today)).toList();
    }

    private static List<CreditorDailyPoint> daily(List<DailyPoint> points) {
        return points == null ? List.of() : points.stream()
                .map(d -> new CreditorDailyPoint(d.day(), d.date(), d.recovered(), d.netTransfer())).toList();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorFileContent download(UUID statementId, UUID fileId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        SettlementStatement s = load(statementId, creditorId, false);
        SettlementExport export = statements.findExport(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("statement_export", fileId));
        if (!export.getStatementId().equals(s.getId())) {
            // arquivo de outro demonstrativo: 404 igual, com SCOPE_DENIED se for de outro credor (RS-06)
            statements.findById(export.getStatementId()).ifPresent(other ->
                    accessScope.requireVisible("statement_export", fileId, other.getCreditorId()));
            throw new ResourceNotFoundException("statement_export", fileId);
        }
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(),
                Map.of("resource", "statement_export", "resourceId", fileId.toString(),
                        "category", FileCategory.SETTLEMENT_STATEMENT.name(), "origin", "creditor_portal")));
        return new CreditorFileContent(export.getFileName(), export.getContentType(), export.getFileSize(),
                export.getSha256(), storage.open(export.getFileKey()));
    }

    @Override
    @Transactional(readOnly = true)
    public CreditorMovementPage statementMovements(UUID statementId, String kind, UUID focus, PageQuery page) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        SettlementStatement s = load(statementId, creditorId, false);
        Guard.require(kind == null || MOVEMENT_KINDS.contains(kind), "statement.movement_kind_invalid",
                "Tipo de movimento inválido");
        readTimeout.apply();
        long total = movements.countInStatement(s.getId(), kind);
        int pageNumber = page.page();
        UUID focusId = null;
        if (focus != null) {
            // só linhas deste demonstrativo (visível ao credor): de fora, o pedido é ignorado, sem revelar nada
            java.util.Optional<Long> position = movements.positionInStatement(s.getId(), kind, focus);
            if (position.isPresent()) {
                pageNumber = (int) (position.get() / page.size());
                focusId = focus;
            }
        }
        List<MovementRow> rows = movements.inStatement(s.getId(), kind, (long) pageNumber * page.size(), page.size());
        List<CreditorMovement> content = movementReader.complete(creditorId, rows).stream()
                .map(CreditorSettlementService::movement).toList();
        Map<String, java.math.BigDecimal> byKind = movements.totalsInStatement(s.getId());
        CreditorMovementTotals totals = new CreditorMovementTotals(sum(byKind, "PAYMENT"), sum(byKind, "REVERSAL"),
                sum(byKind, "DISCOUNT"), sum(byKind, "DISCOUNT_REVERSAL"));
        return new CreditorMovementPage(content, pageNumber, page.size(), total,
                (int) ((total + page.size() - 1) / page.size()), totals, focusId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditorTitleMovement> titleMovements(UUID titleId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        if (titleId == null) {
            return List.of();
        }
        readTimeout.apply();
        return movements.ofTitle(creditorId, titleId, TITLE_MOVEMENTS_LIMIT).stream()
                .map(r -> new CreditorTitleMovement(r.statementId() == null ? null : r.lineId(), r.kind(),
                        r.occurredOn(), r.paidOn(), r.total(), r.receivedBy(), r.statementId(),
                        r.statementSequence()))
                .toList();
    }

    private static java.math.BigDecimal sum(Map<String, java.math.BigDecimal> byKind, String kind) {
        return byKind.getOrDefault(kind, java.math.BigDecimal.ZERO.setScale(2));
    }

    /** Transação de escrita: a geração registra o evento de negócio ({@code CREDITOR_RECONCILIATION_EXPORTED}). */
    @Override
    public CreditorReconciliationFile reconciliationFile(LocalDate from, LocalDate to) {
        UUID creditorId = creditor(Permission.CREDITOR_RECONCILIATION_EXPORT);
        Guard.require(from != null && to != null, "reconciliation.period_required", "Informe o período (de e até)");
        Guard.require(!from.isAfter(to), "reconciliation.period_invalid", "A data inicial é depois da final");
        Guard.require(ChronoUnit.DAYS.between(from, to) < MAX_PERIOD_DAYS, "reconciliation.period_too_long",
                "Escolha um período de até %d dias".formatted(MAX_PERIOD_DAYS));
        String creditorName = sources.creditor(creditorId).map(SettlementSources.CreditorFacts::displayName).orElse("");
        GeneratedFile file = reconciliationFiles.generate(creditorId, creditorName, from, to, Instant.now(clock));
        Map<String, String> details = new LinkedHashMap<>();
        details.put("origin", "creditor_portal");
        details.put("resource", "reconciliation_file");
        details.put("from", from.toString());
        details.put("to", to.toString());
        details.put("rows", String.valueOf(file.rows()));
        details.put("sha256", file.sha256());
        accessLogger.log(AccessEvent.of(AccessEventType.DATA_EXPORTED, currentActor.get(), details));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.CREDITOR_RECONCILIATION_EXPORTED).creditor(creditorId)
                .attr("from", from.toString()).attr("to", to.toString())
                .attr("days", ChronoUnit.DAYS.between(from, to) + 1).attr("rows", file.rows())
                .attr("bytes", file.content().length).attr("layoutVersion", ReconciliationFileWriter.LAYOUT_VERSION)
                .attr("origin", "creditor_portal"));
        return new CreditorReconciliationFile(file.fileName(), "text/csv;charset=UTF-8", file.content().length,
                file.sha256(), file.rows(), ReconciliationFileWriter.LAYOUT_VERSION,
                new ByteArrayInputStream(file.content()));
    }

    private static CreditorMovement movement(MovementLine line) {
        MovementRow r = line.row();
        TitleDisplay title = line.title();
        boolean discount = "DISCOUNT".equals(r.kind()) || "DISCOUNT_REVERSAL".equals(r.kind());
        return new CreditorMovement(r.lineId(), r.kind(), r.reversesLineId(), r.reversedStatementId(),
                r.reversedStatementSequence(), r.occurredOn(), r.paidOn(), r.titleId(),
                title == null ? null : title.displayReference(), title != null && title.masked(),
                title == null ? null : title.contractReference(), r.agreementId(),
                r.agreementId() == null ? null : r.agreementAmount(),
                r.agreementId() == null ? null : r.agreementInstallmentCount(), r.installmentNumbers(), r.method(),
                r.receivedBy(), r.componentsKnown() ? new CreditorComponents(r.principal(), r.interest(), r.fine(),
                r.fees(), r.honorarium()) : null, r.total(), discount ? null : line.agencyHonorarium(),
                discount ? null : line.creditorHonorarium(), discount ? null : line.commission(),
                discount ? null : r.rate(), discount ? null : r.ruleCode(), discount ? null : line.fixedFee(),
                discount ? null : line.transferEffect(), r.titleStatusAfter(), r.agreementStatusAfter(),
                title == null ? null : title.currentStatus());
    }

    @Override
    @Transactional(readOnly = true)
    public void requireCanRespond(UUID statementId) {
        load(statementId, creditor(Permission.CREDITOR_STATEMENT_RESPOND), false);
    }

    @Override
    public CreditorStatementDetail acknowledge(UUID statementId, CreditorResponseCommand c) {
        UUID creditorId = creditor(Permission.CREDITOR_STATEMENT_RESPOND);
        Guard.require(c != null && c.stepUpProof() != null, "statement.mfa_required",
                "Confirme com o código do autenticador");
        SettlementStatement s = load(statementId, creditorId, true);
        List<SettlementExport> files = requireSameFiles(s, c.fileSha256());
        // comprovante opaco da nova verificação, emitido nesta transação para esta pessoa, sessão e demonstrativo (F07)
        Instant mfaVerifiedAt = stepUpProofs.consume(c.stepUpProof(), StepUpPurpose.STATEMENT_ACKNOWLEDGE,
                statementId.toString());
        Actor actor = currentActor.get();
        Instant now = Instant.now(clock);
        StatementStatus previous = s.getStatus();
        s.acknowledge(actor.id(), ResponseOrigin.CREDITOR_PORTAL, c.note(), now);
        statements.save(s);
        StatementCreditorTerm term = term(s, "ACKNOWLEDGED", actor, now, c, mfaVerifiedAt, files);
        auditTrail.record(AuditEntry.of("settlement_statement.acknowledged", RESOURCE, s.getId())
                .creditor(s.getCreditorId()).change("status", previous, s.getStatus())
                .created("origin", ResponseOrigin.CREDITOR_PORTAL).created("termId", term.getId()).created("termSha256", term.getTermSha256()));
        businessEvents.log(event(BusinessEventTypes.SETTLEMENT_ACKNOWLEDGED, s)
                .attr("afterContestation", previous == StatementStatus.CONTESTED)
                .attr("daysAfterSent", ChronoUnit.DAYS.between(s.getSentAt(), s.getCreditorResponseAt())));
        metrics.statementTransition(s.getStatus().name());
        return detail(s);
    }

    @Override
    public CreditorStatementDetail contest(UUID statementId, CreditorResponseCommand c) {
        UUID creditorId = creditor(Permission.CREDITOR_STATEMENT_RESPOND);
        Guard.require(c != null && c.note() != null && !c.note().isBlank(), "statement.contest_reason_required",
                "Informe o motivo da contestação");
        SettlementStatement s = load(statementId, creditorId, true);
        List<SettlementExport> files = statements.findExports(s.getId());
        Actor actor = currentActor.get();
        Instant now = Instant.now(clock);
        StatementStatus previous = s.getStatus();
        s.contest(actor.id(), ResponseOrigin.CREDITOR_PORTAL, c.note(), now);
        statements.save(s);
        StatementCreditorTerm term = term(s, "CONTESTED", actor, now, c, null, files);
        auditTrail.record(AuditEntry.of("settlement_statement.contested", RESOURCE, s.getId()).creditor(s.getCreditorId())
                .change("status", previous, s.getStatus()).reason(s.getCreditorResponseNote())
                .created("origin", ResponseOrigin.CREDITOR_PORTAL).created("termId", term.getId()).created("termSha256", term.getTermSha256()));
        businessEvents.log(event(BusinessEventTypes.SETTLEMENT_CONTESTED, s).amount(s.getNetTransferAmount())
                .attr("daysAfterSent", ChronoUnit.DAYS.between(s.getSentAt(), s.getCreditorResponseAt())));
        metrics.statementTransition(s.getStatus().name());
        return detail(s);
    }

    /** Só a pessoa do credor, com a permissão do portal; devolve o único credor do ator. */
    private UUID creditor(Permission permission) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(permission);
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /** Demonstrativo do credor do ator e já enviado; qualquer outro caso é 404 (anti-enumeração). */
    private SettlementStatement load(UUID id, UUID creditorId, boolean forUpdate) {
        SettlementStatement s = (forUpdate ? statements.findByIdForUpdate(id) : statements.findById(id))
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE, id));
        // outro credor: SCOPE_DENIED no log de acesso e 404 igual (RS-06)
        accessScope.requireVisible(RESOURCE, id, s.getCreditorId());
        if (!s.getCreditorId().equals(creditorId) || !VISIBLE.contains(s.getStatus())) {
            throw new ResourceNotFoundException(RESOURCE, id);
        }
        return s;
    }

    /** Os arquivos que a pessoa viu precisam ser exatamente os atuais (senão ela aceitaria outro conteúdo). */
    private List<SettlementExport> requireSameFiles(SettlementStatement s, List<String> seen) {
        List<SettlementExport> files = statements.findExports(s.getId());
        Set<String> current = new TreeSet<>(files.stream().map(SettlementExport::getSha256).toList());
        Set<String> shown = new TreeSet<>(seen == null ? List.of()
                : seen.stream().filter(h -> h != null && !h.isBlank()).map(String::toLowerCase).toList());
        if (!current.equals(shown)) {
            throw new ConflictException("statement.files_changed",
                    "Os arquivos do demonstrativo mudaram desde que você abriu a página. Recarregue e confira de novo.");
        }
        return files;
    }

    private StatementCreditorTerm term(SettlementStatement s, String decision, Actor actor, Instant now,
                                       CreditorResponseCommand c, Instant mfaVerifiedAt, List<SettlementExport> files) {
        List<Map<String, Object>> fileList = files.stream()
                .sorted(Comparator.comparing(SettlementExport::getSha256))
                .map(f -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", f.getId().toString());
                    m.put("fileName", f.getFileName());
                    m.put("format", f.getFormat().name());
                    m.put("sha256", f.getSha256());
                    return m;
                }).toList();
        Instant recordedAt = now.truncatedTo(ChronoUnit.MICROS);
        Instant mfaAt = mfaVerifiedAt == null ? null : mfaVerifiedAt.truncatedTo(ChronoUnit.MICROS);
        String note = s.getCreditorResponseNote();
        String canonical = StatementTermDigest.canonical(s.getTenantId(), s.getId(), decision, actor.id(),
                actor.sessionId(), recordedAt, mfaAt, s.getNetTransferAmount().amount(), note,
                fileList.stream().map(m -> (String) m.get("sha256")).toList());
        return statements.save(new StatementCreditorTerm(s.getId(), decision, actor.id(), actor.sessionId(), recordedAt,
                c.clientIp(), mfaAt, note, json.toJson(fileList), StatementTermDigest.sha256(canonical)));
    }

    private BusinessEvent event(String type, SettlementStatement s) {
        return BusinessEvent.of(type).creditor(s.getCreditorId()).reference(RESOURCE, s.getId())
                .attr("sequenceNumber", s.getSequenceNumber()).attr("periodStart", s.getPeriodStart().toString())
                .attr("periodEnd", s.getPeriodEnd().toString()).attr("origin", "creditor_portal");
    }

    private CreditorStatementDetail detail(SettlementStatement s) {
        SettlementStatement.Totals t = s.totals();
        CreditorTotals totals = new CreditorTotals(t.receivedAgency().amount(), t.receivedCreditor().amount(),
                t.reversed().amount(), t.recovered().amount(), t.agencyHonorarium().amount(), t.commission().amount(),
                t.fixedFee().amount(), t.expenses().amount(), t.adjustments().amount(), t.netTransfer().amount());
        List<CreditorStatementFile> files = statements.findExports(s.getId()).stream()
                .sorted(Comparator.comparing(SettlementExport::getCreatedAt))
                .map(e -> new CreditorStatementFile(e.getId(), e.getFormat().name(), e.getFileName(), e.getFileSize(),
                        e.getSha256(), e.getCreatedAt()))
                .toList();
        boolean inPortal = s.getCreditorResponseOrigin() == ResponseOrigin.CREDITOR_PORTAL;
        // a observação registrada pela assessoria é texto interno (decisão 1421): ao credor, só a que ele mesmo escreveu
        return new CreditorStatementDetail(summary(s, today()), totals, files, s.getTransferredAmount().amount(),
                s.outstanding().amount(), inPortal ? s.getCreditorResponseNote() : null, inPortal);
    }

    private static CreditorStatementSummary summary(SettlementStatement s, LocalDate today) {
        Money net = s.getNetTransferAmount();
        String direction = net.isPositive() ? "AGENCY_TO_CREDITOR" : net.isZero() ? "NONE" : "CREDITOR_TO_AGENCY";
        boolean overdue = s.getStatus() == StatementStatus.SENT
                && StatementResponseDeadline.overdue(s.getResponseDueOn(), today);
        return new CreditorStatementSummary(s.getId(), s.getSequenceNumber(), s.getPeriodStart(), s.getPeriodEnd(),
                s.getStatus().name(), s.totals().recovered().amount(), net.amount(), direction, s.getSentAt(),
                s.getCreditorResponseAt(), s.getResponseDueOn(), overdue, s.getTransferredAmount().amount(),
                s.outstanding().amount());
    }
}
