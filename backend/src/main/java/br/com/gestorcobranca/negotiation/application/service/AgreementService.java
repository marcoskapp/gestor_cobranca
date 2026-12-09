package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.paging.ChangePage;
import br.com.gestorcobranca.shared.paging.ChangeQuery;

import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases.TitleView;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.TermContent;
import br.com.gestorcobranca.negotiation.domain.model.agreement.Agreement;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementInstallment;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementPayment;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementStatus;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementSummary;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementRepository;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Money;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.json.JsonCodec;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.paging.SortableFields;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
class AgreementService implements AgreementUseCases {

    static final String RESOURCE = "negotiation_agreement";
    /** Ordenação da consulta de acordos (colunas da lista): formalização e total. */
    static final SortableFields SEARCH_SORT = SortableFields.builder()
            .field("formalizedAt", "formalizedAt")
            .field("totalAmount", "totalAmount")
            .build();

    private final AgreementRepository agreements;
    private final AgreementRecorder recorder;
    private final NegotiationViews views;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final FileStorage fileStorage;
    private final AcceptedTermAccess termAccess;
    private final DebtTitleUseCases titles;
    private final JsonCodec json;
    private final Clock clock;

    AgreementService(AgreementRepository agreements, AgreementRecorder recorder, NegotiationViews views,
                     AccessScope accessScope, CurrentActor currentActor, AccessLogger accessLogger, FileStorage fileStorage,
                     DebtTitleUseCases titles, JsonCodec json, AcceptedTermAccess termAccess, Clock clock) {
        this.termAccess = termAccess;
        this.agreements = agreements;
        this.recorder = recorder;
        this.views = views;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.fileStorage = fileStorage;
        this.titles = titles;
        this.json = json;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public AgreementView get(UUID agreementId) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        return views.agreement(loadVisible(agreementId, false));
    }

    @Override
    @Transactional(readOnly = true)
    public ChangePage<AgreementView> changes(UUID creditorId, ChangeQuery query) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        Guard.require(creditorId != null, "agreement.creditor_required", "Credor obrigatório");
        accessScope.requireVisible("creditor", creditorId, creditorId);
        return ChangePage.of(agreements.findChanges(creditorId, query), query.limit(), Agreement::getUpdatedAt,
                Agreement::getId, Agreement::getVersion, views::agreement);
    }

    /**
     * Sem permissão própria: visão mínima para outro módulo decidir (quem entra no portal, inclusive no envio do link
     * pelo operador, que só exige MESSAGE_SEND). Protegida pelo escopo do credor e, para o devedor, pelos próprios
     * acordos; nunca exposta em endpoint (decisão 1643).
     */
    @Override
    @Transactional(readOnly = true)
    public List<ActiveAgreementRef> activeFor(UUID creditorId, UUID debtorId) {
        Guard.require(creditorId != null && debtorId != null, "agreement.subject_required", "Credor e devedor obrigatórios");
        accessScope.requireCreditor(creditorId);
        UUID debtor = DebtorSelfScope.debtorFilter(currentActor.get(), debtorId);
        return agreements.findActiveOf(creditorId, debtor).stream()
                .map(a -> new ActiveAgreementRef(a.getId(), a.getPortfolioId(), a.titleIds()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AgreementView> search(AgreementFilter filter, PageQuery page) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        if (filter.creditorId() != null) {
            accessScope.requireCreditor(filter.creditorId());
        }
        Set<UUID> allowed = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        AgreementStatus status = filter.status() == null ? null
                : ProposalService.enumValue(AgreementStatus.class, filter.status(), "agreement.status_invalid");
        UUID debtorId = DebtorSelfScope.debtorFilter(currentActor.get(), filter.debtorId());
        return PageResponse.of(agreements.search(allowed, filter.creditorId(), debtorId, filter.caseId(), status,
                page.toPageable(SEARCH_SORT, Sort.by(Sort.Direction.DESC, "formalizedAt").and(Sort.by("id")))),
                views::agreement);
    }

    @Override
    @Transactional(readOnly = true)
    public AgreementSummaryView summary(AgreementFilter filter) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        if (filter.creditorId() != null) {
            accessScope.requireCreditor(filter.creditorId());
        }
        Set<UUID> allowed = accessScope.hasAllCreditors() ? null : accessScope.restrictCreditors(List.of());
        UUID debtorId = DebtorSelfScope.debtorFilter(currentActor.get(), filter.debtorId());
        AgreementSummary s = AgreementSummary.of(agreements.totalsByStatus(allowed, filter.creditorId(), debtorId,
                filter.caseId()));
        return new AgreementSummaryView(s.total(), s.active(), s.settled(), s.broken(), s.cancelled(), s.renegotiated(),
                s.totalAmount(), s.paidAmount(), s.fulfillmentRate());
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentView> payments(UUID agreementId) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        Agreement a = loadVisible(agreementId);
        return agreements.findPayments(a.getId()).stream().map(NegotiationViews::payment).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PaymentDistributionView> paymentDistribution(UUID agreementId, UUID paymentId) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        Agreement a = loadVisible(agreementId);
        Optional<AgreementPayment> found = agreements.findPayment(a.getId(), paymentId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AgreementPayment p = found.get();
        Map<UUID, Integer> numbers = a.getInstallments().stream()
                .collect(Collectors.toMap(AgreementInstallment::getId, AgreementInstallment::getNumber));
        List<InstallmentShareView> installments = new ArrayList<>();
        LedgerLines.allocations(json, p.getInstallmentAllocations()).forEach((id, value) ->
                installments.add(new InstallmentShareView(id, numbers.getOrDefault(id, 0), value.amount())));
        Map<ComponentKey, Money> byComponent = new LinkedHashMap<>();
        Map<ComponentKey, Money> discountByComponent = new LinkedHashMap<>();
        for (Agreement.BucketPosting posting : LedgerLines.postings(json, p.getLedgerPostings())) {
            ComponentKey key = new ComponentKey(posting.titleId(), posting.part().name());
            if (posting.payment().isPositive()) {
                byComponent.merge(key, posting.payment(), Money::plus);
            }
            if (posting.discount().isPositive()) {
                discountByComponent.merge(key, posting.discount(), Money::plus);
            }
        }
        // desconto concedido por este pagamento (o mesmo lançado no razão pelo LedgerPostingJob): só o valor
        List<ConcessionShareView> concessions = discountByComponent.entrySet().stream()
                .map(e -> new ConcessionShareView(e.getKey().titleId(), e.getKey().part(), "DISCOUNT",
                        e.getValue().amount()))
                .toList();
        Map<UUID, String> references = byComponent.keySet().stream().map(ComponentKey::titleId).distinct()
                .collect(Collectors.toMap(Function.identity(), id -> reference(titles.get(id))));
        List<ComponentShareView> components = byComponent.entrySet().stream()
                .map(e -> new ComponentShareView(e.getKey().titleId(), references.get(e.getKey().titleId()),
                        e.getKey().part(), e.getValue().amount()))
                .toList();
        return Optional.of(new PaymentDistributionView(a.getId(), p.getPaymentId(), a.getCreditorId(), a.getDebtorId(),
                a.getPortfolioId(), p.getStatus().name(), p.getAmount().amount(), p.getAppliedAmount().amount(),
                p.getPaidAt(), p.getSource(), p.getMethod(), a.getInstallmentCount(), a.getMaxDaysOverdue(),
                a.getRenegotiationNumber(), a.getReplacedAgreementId(), installments, components, concessions));
    }

    /** Título e componente de uma parte da distribuição do pagamento. */
    private record ComponentKey(UUID titleId, String part) {
    }

    private static String reference(TitleView t) {
        if (t.externalId() == null) {
            return null;
        }
        return t.installmentNumber() == null ? t.externalId() : t.externalId() + "/" + t.installmentNumber();
    }

    @Override
    public AgreementView cancel(UUID agreementId, String reason) {
        accessScope.requirePermission(Permission.AGREEMENT_CANCEL);
        Agreement visible = loadVisible(agreementId);
        accessScope.requireCreditor(visible.getCreditorId());
        Agreement a = agreements.findByIdForUpdate(visible.getId()).orElseThrow();
        Instant now = Instant.now(clock);
        Agreement.Ending ending = a.cancel(reason, LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE)), now);
        agreements.save(a);
        recorder.statusChanged(a, ending.change(), now);
        ending.installmentChanges().forEach(c -> recorder.installmentChanged(a, c, now));
        return views.agreement(a);
    }

    @Override
    @Transactional(readOnly = true)
    public TermContent openTerm(UUID agreementId) {
        accessScope.requirePermission(Permission.AGREEMENT_VIEW);
        Agreement a = loadVisible(agreementId);
        if (a.getAcceptance() == null || a.getTermDeletedAt() != null) {
            throw new ResourceNotFoundException("agreement_term", agreementId);
        }
        termAccess.requireDownload(a.getAcceptance(), RESOURCE, agreementId, a.getDebtorId());
        accessLogger.log(AccessEvent.of(AccessEventType.FILE_DOWNLOADED, currentActor.get(), Map.of("resource", RESOURCE,
                "resourceId", agreementId.toString(), "category", FileCategory.AGREEMENT_TERM.name())));
        return new TermContent("termo-acordo-" + a.getProposalId() + ".pdf", "application/pdf",
                a.getAcceptance().getTermSize() == null ? -1 : a.getAcceptance().getTermSize(),
                a.getAcceptance().getTermSha256(), fileStorage.open(a.getAcceptance().getTermFileKey()));
    }

    private Agreement loadVisible(UUID id) {
        return loadVisible(id, true);
    }

    /**
     * @param ownOnlyForAssistant o assistente só acessa acordos de que participou (pagamentos, termo, cancelamento).
     *                            A consulta do acordo ({@code get}) segue a busca: o assistente lê os acordos do
     *                            credor da conversa (escopo do ator = um credor) — necessário ao Pix da parcela de
     *                            acordo formalizado por humano ou por outra versão da política (ADR-0009); a
     *                            vinculação ao devedor da conversa é garantida pelo assistant.
     */
    private Agreement loadVisible(UUID id, boolean ownOnlyForAssistant) {
        Agreement a = agreements.findById(id).orElseThrow(() -> new ResourceNotFoundException(RESOURCE, id));
        accessScope.requireVisible(RESOURCE, id, a.getCreditorId());
        Actor actor = currentActor.get();
        if (ownOnlyForAssistant && actor.isAssistant()
                && !(actor.id().equals(a.getCloserId()) || actor.id().equals(a.getOriginatorId()))) {
            throw new ResourceNotFoundException(RESOURCE, id);
        }
        DebtorSelfScope.requireOwn(actor, RESOURCE, id, a.getDebtorId(), accessLogger);
        return a;
    }
}
