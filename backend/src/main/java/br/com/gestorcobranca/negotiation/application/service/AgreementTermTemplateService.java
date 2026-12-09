package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermDocument;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermInstallment;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermLayout;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermTitle;
import br.com.gestorcobranca.negotiation.application.service.TermModelResolver.Model;
import br.com.gestorcobranca.negotiation.domain.model.policy.PolicyRules.BreakRule;
import br.com.gestorcobranca.negotiation.domain.model.term.AgreementTermTemplate;
import br.com.gestorcobranca.negotiation.domain.model.term.DebtorDocumentDisplay;
import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateContent;
import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateStatus;
import br.com.gestorcobranca.negotiation.domain.model.term.TermVariable;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementTermTemplateRepository;
import br.com.gestorcobranca.negotiation.domain.service.TermText;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.business.BusinessEvent;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@Transactional
class AgreementTermTemplateService implements AgreementTermTemplateUseCases {

    static final String RESOURCE = "agreement_term_template";
    private static final UUID PREVIEW_PROPOSAL = null;

    private final AgreementTermTemplateRepository templates;
    private final AgreementTermRenderer renderer;
    private final CreditorUseCases creditors;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final AuditTrail auditTrail;
    private final BusinessEventLogger businessEvents;
    private final NegotiationMetrics metrics;
    private final Clock clock;

    AgreementTermTemplateService(AgreementTermTemplateRepository templates, AgreementTermRenderer renderer,
                                 CreditorUseCases creditors, AccessScope accessScope, CurrentActor currentActor,
                                 AccessLogger accessLogger, AuditTrail auditTrail, BusinessEventLogger businessEvents,
                                 NegotiationMetrics metrics, Clock clock) {
        this.templates = templates;
        this.renderer = renderer;
        this.creditors = creditors;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.auditTrail = auditTrail;
        this.businessEvents = businessEvents;
        this.metrics = metrics;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ rascunho

    @Override
    public TemplateView createDraft(UUID creditorId, ContentInput content) {
        accessScope.requirePermission(Permission.AGREEMENT_TERM_TEMPLATE_MANAGE);
        Guard.require(creditorId != null, "term_template.creditor_required", "Credor obrigatório");
        accessScope.requireCreditor(creditorId);
        creditors.get(creditorId);
        requireNoDraft(creditorId);
        AgreementTermTemplate draft = templates.save(new AgreementTermTemplate(creditorId,
                templates.maxVersion(creditorId) + 1, content(content), author()));
        auditTrail.record(AuditEntry.of("agreement_term_template.created", RESOURCE, draft.getId()).creditor(creditorId)
                .created("version", draft.getTemplateVersion()).created("contentSha256", draft.getContentSha256()));
        metrics.termTemplateTransition(TermTemplateStatus.DRAFT.name());
        return view(draft);
    }

    @Override
    public TemplateView newVersion(UUID templateId) {
        accessScope.requirePermission(Permission.AGREEMENT_TERM_TEMPLATE_MANAGE);
        AgreementTermTemplate source = loadForCommand(templateId);
        requireNoDraft(source.getCreditorId());
        AgreementTermTemplate draft = templates.save(new AgreementTermTemplate(source.getCreditorId(),
                templates.maxVersion(source.getCreditorId()) + 1, source.content(), author()));
        auditTrail.record(AuditEntry.of("agreement_term_template.version_created", RESOURCE, draft.getId())
                .creditor(draft.getCreditorId()).created("version", draft.getTemplateVersion())
                .meta("fromTemplateId", source.getId()).meta("contentSha256", draft.getContentSha256()));
        metrics.termTemplateTransition(TermTemplateStatus.DRAFT.name());
        return view(draft);
    }

    @Override
    public TemplateView updateDraft(UUID templateId, ContentInput content) {
        accessScope.requirePermission(Permission.AGREEMENT_TERM_TEMPLATE_MANAGE);
        AgreementTermTemplate draft = loadForCommand(templateId);
        String before = draft.getContentSha256();
        draft.edit(content(content), author());
        templates.save(draft);
        // o texto fica no histórico de versões; a trilha leva só o hash (sem o conteúdo)
        auditTrail.record(AuditEntry.of("agreement_term_template.updated", RESOURCE, draft.getId())
                .creditor(draft.getCreditorId()).change("contentSha256", before, draft.getContentSha256()));
        return view(draft);
    }

    @Override
    public void discardDraft(UUID templateId) {
        accessScope.requirePermission(Permission.AGREEMENT_TERM_TEMPLATE_MANAGE);
        AgreementTermTemplate draft = loadForCommand(templateId);
        Guard.requireState(draft.getStatus() == TermTemplateStatus.DRAFT, "term_template.not_draft",
                "Só o rascunho pode ser descartado");
        templates.delete(draft);
        auditTrail.record(AuditEntry.of("agreement_term_template.discarded", RESOURCE, draft.getId())
                .creditor(draft.getCreditorId()).meta("version", draft.getTemplateVersion())
                .meta("contentSha256", draft.getContentSha256()));
        metrics.termTemplateTransition("DISCARDED");
    }

    // ------------------------------------------------------------------ publicação

    @Override
    public TemplateView publish(UUID templateId, PublishCommand command) {
        accessScope.requirePermission(Permission.AGREEMENT_TERM_TEMPLATE_PUBLISH);
        Actor actor = currentActor.get();
        Guard.require(actor.isUser(), "term_template.publisher_must_be_user", "Somente usuários publicam o modelo");
        Guard.require(command != null, "term_template.effective_from_required", "Informe o início de vigência");
        AgreementTermTemplate template = loadForCommand(templateId);
        LocalDate today = today();
        Instant now = Instant.now(clock);
        template.publish(command.effectiveFrom(), today, command.reviewedSha256(), command.reviewNote(), actor.id(), now);
        for (AgreementTermTemplate previous : templates.findEffectiveCandidates(template.getCreditorId())) {
            if (previous.getId().equals(template.getId())) {
                continue;
            }
            LocalDate before = previous.getEffectiveTo();
            if (previous.supersede(command.effectiveFrom())) {
                templates.save(previous);
                auditTrail.record(AuditEntry.of("agreement_term_template.superseded", RESOURCE, previous.getId())
                        .creditor(previous.getCreditorId()).change("effectiveTo", before, previous.getEffectiveTo())
                        .meta("byTemplateId", template.getId()));
            }
        }
        templates.save(template);
        auditTrail.record(AuditEntry.of("agreement_term_template.published", RESOURCE, template.getId())
                .creditor(template.getCreditorId()).change("status", TermTemplateStatus.DRAFT, TermTemplateStatus.PUBLISHED)
                .created("effectiveFrom", template.getEffectiveFrom()).meta("version", template.getTemplateVersion())
                .meta("contentSha256", template.getContentSha256()).meta("draftedBy", template.draftedBy())
                .meta("legalReviewNote", template.getLegalReviewNote()));
        TermTemplateContent content = template.content();
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.TERM_TEMPLATE_PUBLISHED)
                .creditor(template.getCreditorId()).reference(RESOURCE, template.getId())
                .attr("version", template.getTemplateVersion())
                .attr("effectiveFrom", template.getEffectiveFrom().toString())
                .attr("debtorDocument", content.debtorDocument().name())
                .attr("hasPreamble", content.preamble() != null).attr("hasClauses", content.clauses() != null)
                .attr("hasForum", content.forum() != null)
                .attr("variables", variablesUsed(content).stream().map(TermVariable::key).sorted()
                        .collect(Collectors.joining(","))));
        metrics.termTemplateTransition(TermTemplateStatus.PUBLISHED.name());
        return view(template);
    }

    @Override
    public TemplateView retire(UUID templateId, LocalDate effectiveTo) {
        accessScope.requirePermission(Permission.AGREEMENT_TERM_TEMPLATE_PUBLISH);
        AgreementTermTemplate template = loadForCommand(templateId);
        LocalDate before = template.getEffectiveTo();
        template.retire(effectiveTo, today(), currentActor.actorId(), Instant.now(clock));
        templates.save(template);
        auditTrail.record(AuditEntry.of("agreement_term_template.retired", RESOURCE, templateId)
                .creditor(template.getCreditorId()).change("status", TermTemplateStatus.PUBLISHED, TermTemplateStatus.RETIRED)
                .change("effectiveTo", before, template.getEffectiveTo()));
        businessEvents.log(BusinessEvent.of(BusinessEventTypes.TERM_TEMPLATE_RETIRED)
                .creditor(template.getCreditorId()).reference(RESOURCE, template.getId())
                .attr("version", template.getTemplateVersion())
                .attr("effectiveTo", template.getEffectiveTo().toString()));
        metrics.termTemplateTransition(TermTemplateStatus.RETIRED.name());
        return view(template);
    }

    // ------------------------------------------------------------------ consultas

    @Override
    @Transactional(readOnly = true)
    public TemplateView get(UUID templateId) {
        requireReader();
        return view(loadVisible(templateId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<TemplateView> versions(UUID creditorId) {
        requireReader();
        Guard.require(creditorId != null, "term_template.creditor_required", "Credor obrigatório");
        accessScope.requireVisible("creditor", creditorId, creditorId);
        return templates.findByCreditor(creditorId).stream().map(this::view).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CreditorTemplateSummary> summary() {
        requireReader();
        Collection<UUID> allowed = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        LocalDate today = today();
        Map<UUID, List<AgreementTermTemplate>> byCreditor = templates.findByCreditors(allowed).stream()
                .collect(Collectors.groupingBy(AgreementTermTemplate::getCreditorId, LinkedHashMap::new,
                        Collectors.toList()));
        return byCreditor.entrySet().stream().map(e -> {
            List<AgreementTermTemplate> versions = e.getValue();
            VersionRef effective = versions.stream().filter(t -> t.isEffectiveOn(today)).findFirst()
                    .map(AgreementTermTemplateService::ref).orElse(null);
            VersionRef scheduled = versions.stream()
                    .filter(t -> t.getStatus() == TermTemplateStatus.PUBLISHED && t.getEffectiveFrom().isAfter(today)
                            && (t.getEffectiveTo() == null || !t.getEffectiveTo().isBefore(t.getEffectiveFrom())))
                    .min(Comparator.comparing(AgreementTermTemplate::getEffectiveFrom))
                    .map(AgreementTermTemplateService::ref).orElse(null);
            VersionRef draft = versions.stream().filter(t -> t.getStatus() == TermTemplateStatus.DRAFT).findFirst()
                    .map(AgreementTermTemplateService::ref).orElse(null);
            return new CreditorTemplateSummary(e.getKey(), effective, scheduled, draft);
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PreviewFile preview(UUID templateId) {
        requireReader();
        AgreementTermTemplate template = loadVisible(templateId);
        return new PreviewFile("previa-modelo-termo-v" + template.getTemplateVersion() + ".pdf",
                fictitious(template.getCreditorId(), Model.of(template)));
    }

    @Override
    @Transactional(readOnly = true)
    public PreviewFile previewPlatformDefault(UUID creditorId) {
        requireReader();
        Guard.require(creditorId != null, "term_template.creditor_required", "Credor obrigatório");
        accessScope.requireVisible("creditor", creditorId, creditorId);
        return new PreviewFile("previa-modelo-padrao.pdf", fictitious(creditorId, Model.platform()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<VariableView> variables() {
        requireReader();
        return Arrays.stream(TermVariable.values()).map(v -> new VariableView(v.key(), v.description())).toList();
    }

    // ------------------------------------------------------------------ apoio

    /**
     * PDF com dados fictícios (nunca de devedor real): o nome real do credor e condições de exemplo, para conferir
     * o texto, os campos e a paginação.
     */
    private byte[] fictitious(UUID creditorId, Model model) {
        CreditorUseCases.CreditorView creditor = creditors.get(creditorId);
        LocalDate first = today().plusDays(5);
        List<TermInstallment> schedule = IntStream.rangeClosed(1, 6)
                .mapToObj(n -> new TermInstallment(n, first.plusMonths(n - 1L), new BigDecimal(n == 1 ? "300.00" : "250.00")))
                .toList();
        boolean full = model.content().debtorDocument() == DebtorDocumentDisplay.FULL;
        TermDocument document = new TermDocument(PREVIEW_PROPOSAL, null,
                creditor.tradeName() == null ? creditor.legalName() : creditor.tradeName(),
                "Maria Exemplo da Silva (dados fictícios)", full ? "123.456.789-09" : "123.***.***-09",
                List.of(new TermTitle("CONTRATO-EXEMPLO-1", first.minusMonths(14), new BigDecimal("1890.40")),
                        new TermTitle("CONTRATO-EXEMPLO-2", first.minusMonths(9), new BigDecimal("620.15"))),
                new BigDecimal("2510.55"), new BigDecimal("1010.55"), new BigDecimal("1500.00"), BigDecimal.ZERO,
                new BigDecimal("1500.00"), schedule, TermIssuer.breakRule(new BreakRule(2, 10)), 1, "WHATSAPP",
                Instant.now(clock), null, new TermLayout(model.content(), model.label(), creditor.legalName(),
                cnpj(creditor.document()), true));
        byte[] pdf = renderer.render(document);
        metrics.termPreviewed("TEMPLATE");
        return pdf;
    }

    private static String cnpj(String document) {
        if (document == null || document.isBlank()) {
            return null;
        }
        try {
            return Document.parse(document).formatted();
        } catch (RuntimeException e) {
            return document;
        }
    }

    private static Set<TermVariable> variablesUsed(TermTemplateContent c) {
        Set<TermVariable> used = EnumSet.noneOf(TermVariable.class);
        used.addAll(TermText.variables(c.preamble()));
        used.addAll(TermText.variables(c.clauses()));
        used.addAll(TermText.variables(c.forum()));
        return used;
    }

    private static TermTemplateContent content(ContentInput in) {
        Guard.require(in != null, "term_template.content_required", "Conteúdo obrigatório");
        DebtorDocumentDisplay document = DebtorDocumentDisplay.MASKED;
        if (in.debtorDocument() != null && !in.debtorDocument().isBlank()) {
            document = ProposalService.enumValue(DebtorDocumentDisplay.class, in.debtorDocument().trim().toUpperCase(),
                    "term_template.debtor_document_invalid");
        }
        return new TermTemplateContent(in.title(), in.preamble(), in.clauses(), in.forum(), in.signingCity(), document);
    }

    private void requireNoDraft(UUID creditorId) {
        if (templates.findByCreditor(creditorId).stream().anyMatch(t -> t.getStatus() == TermTemplateStatus.DRAFT)) {
            throw new ConflictException("term_template.draft_exists",
                    "Este credor já tem um rascunho do modelo: continue a edição dele ou descarte-o");
        }
    }

    private UUID author() {
        Actor actor = currentActor.get();
        Guard.require(actor.isUser(), "term_template.author_must_be_user", "Somente usuários redigem o modelo");
        return actor.id();
    }

    private void requireReader() {
        Actor actor = currentActor.get();
        if (!actor.has(Permission.AGREEMENT_TERM_TEMPLATE_MANAGE) && !actor.has(Permission.AGREEMENT_TERM_TEMPLATE_PUBLISH)) {
            accessLogger.log(AccessEvent.of(AccessEventType.ACCESS_DENIED, actor,
                    Map.of("permission", Permission.AGREEMENT_TERM_TEMPLATE_MANAGE.name())));
            throw new ScopeAccessDeniedException();
        }
    }

    private AgreementTermTemplate loadVisible(UUID id) {
        AgreementTermTemplate template = templates.findById(id).orElseThrow(() -> new ResourceNotFoundException(RESOURCE, id));
        accessScope.requireVisible(RESOURCE, id, template.getCreditorId());
        return template;
    }

    private AgreementTermTemplate loadForCommand(UUID id) {
        AgreementTermTemplate template = loadVisible(id);
        accessScope.requireCreditor(template.getCreditorId());
        return template;
    }

    private static VersionRef ref(AgreementTermTemplate t) {
        return new VersionRef(t.getId(), t.getTemplateVersion(), t.getEffectiveFrom(), t.getEffectiveTo());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE));
    }

    private TemplateView view(AgreementTermTemplate t) {
        Actor actor = currentActor.get();
        boolean mine = actor.isUser() && t.draftedBy().contains(actor.id());
        boolean canPublish = t.getStatus() == TermTemplateStatus.DRAFT && !mine
                && actor.has(Permission.AGREEMENT_TERM_TEMPLATE_PUBLISH) && accessScope.canAccessCreditor(t.getCreditorId());
        TermTemplateContent c = t.content();
        return new TemplateView(t.getId(), t.getCreditorId(), t.getTemplateVersion(), t.getStatus().name(),
                t.getEffectiveFrom(), t.getEffectiveTo(), t.isEffectiveOn(today()), c.title(), c.preamble(), c.clauses(),
                c.forum(), c.signingCity(), c.debtorDocument().name(), t.getContentSha256(), mine, canPublish,
                t.getPublishedAt(), t.getLegalReviewNote(), t.getRetiredAt(), t.getCreatedAt(), t.getUpdatedAt());
    }
}
