package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries;
import br.com.gestorcobranca.debt.application.port.out.CreditorDebtorReader;
import br.com.gestorcobranca.debt.application.port.out.CreditorTitleSearchReader;
import br.com.gestorcobranca.debt.domain.model.DebtTitle;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.model.SuspensionOrigin;
import br.com.gestorcobranca.debt.domain.model.TitleStatus;
import br.com.gestorcobranca.debt.domain.model.TitleSuspensionReason;
import br.com.gestorcobranca.debt.domain.repository.ContractDisplayRow;
import br.com.gestorcobranca.debt.domain.repository.DebtTitleRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.debt.domain.repository.OriginContractRepository;
import br.com.gestorcobranca.organization.application.port.in.PortfolioUseCases;
import br.com.gestorcobranca.organization.application.port.in.PortfolioUseCases.PortfolioView;
import br.com.gestorcobranca.shared.crypto.ExternalIdDigest;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.TimelineQuery;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Títulos do credor no portal do credor ({@code debt :: creditor}, Portal 2, ADR 0017). A minimização é feita aqui:
 * referência pela forma de exibição (a mesma regra de {@code TitleDisplayReferences}, mascarada com o titular
 * eliminado), documento só mascarado, situação codificada e nunca o texto do motivo. O nome do titular sai só por
 * {@link #debtorName}, com o registro no log de acesso.
 * <p>
 * Também a ficha "Devedor" ({@link CreditorDebtorQueries}, ADR 0020): o devedor do título âncora, só pelos títulos do
 * credor do ator ({@code CREDITOR_DEBTOR_ANALYSIS_VIEW}), com a mesma lista branca dos títulos.
 */
@Service
@Transactional(readOnly = true)
class CreditorTitleQueryService implements CreditorTitleQueries, CreditorDebtorQueries {

    static final String RESOURCE = "debt_title";
    /** O mesmo padrão do número do título no informe de pagamento, até {@value #TERM_MAX} caracteres. */
    private static final Pattern TERM = Pattern.compile("[A-Za-z0-9._/-]{1," + TERM_MAX + "}");
    private static final int PORTFOLIO_LIMIT = PageQuery.MAX_SIZE;

    private final CreditorTitleSearchReader searchReader;
    private final CreditorDebtorReader debtorReader;
    private final DebtTitleRepository titles;
    private final DebtorRepository debtors;
    private final OriginContractRepository contracts;
    private final PortfolioUseCases portfolios;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorTitleQueryService(CreditorTitleSearchReader searchReader, CreditorDebtorReader debtorReader,
                              DebtTitleRepository titles,
                              DebtorRepository debtors, OriginContractRepository contracts,
                              PortfolioUseCases portfolios, AccessScope accessScope, CurrentActor currentActor,
                              AccessLogger accessLogger, CreditorPortalReadTimeout readTimeout) {
        this.searchReader = searchReader;
        this.debtorReader = debtorReader;
        this.titles = titles;
        this.debtors = debtors;
        this.contracts = contracts;
        this.portfolios = portfolios;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
        this.readTimeout = readTimeout;
    }

    @Override
    public TitlePage search(TitleSearch query) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        Cursor after = Cursor.decode(query == null ? null : query.cursor());
        String term = query == null || query.term() == null ? "" : ExternalIdDigest.canonical(query.term());
        if (term == null || !TERM.matcher(term).matches() || ExternalIdDigest.isReserved(term)) {
            return new TitlePage(List.of(), null);
        }
        readTimeout.apply();
        List<UUID> ids = searchReader.find(creditorId, term, query.portfolioId(),
                after == null ? null : after.dueDate(), after == null ? null : after.id(), PAGE_SIZE + 1);
        List<UUID> page = ids.subList(0, Math.min(PAGE_SIZE, ids.size()));
        Map<UUID, DebtTitle> loaded = titles.findAllByIdIn(page).stream()
                .filter(t -> t.getCreditorId().equals(creditorId))
                .collect(Collectors.toMap(DebtTitle::getId, Function.identity()));
        List<DebtTitle> ordered = page.stream().map(loaded::get).filter(Objects::nonNull).toList();
        List<CreditorTitle> items = views(creditorId, ordered);
        String next = null;
        if (ids.size() > PAGE_SIZE && !ordered.isEmpty()) {
            DebtTitle last = ordered.getLast();
            next = new Cursor(last.getDueDate(), last.getId()).encode();
        }
        return new TitlePage(items, next);
    }

    @Override
    public Optional<CreditorTitle> title(UUID titleId) {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        readTimeout.apply();
        return visible(titleId, creditorId).map(t -> views(creditorId, List.of(t)).getFirst());
    }

    @Override
    public DebtorName debtorName(UUID titleId) {
        UUID creditorId = creditor(Permission.CREDITOR_DEBTOR_NAME_VIEW);
        readTimeout.apply();
        DebtTitle title = visible(titleId, creditorId).orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, titleId));
        Debtor debtor = debtors.findById(title.getDebtorId())
                .orElseThrow(() -> ResourceNotFoundException.of(RESOURCE, titleId));
        if (debtor.isAnonymized()) {
            return new DebtorName(true, null);
        }
        // o nome nunca vai ao registro: só origem, recurso, o título e o credor (consulta por credor no runbook do
        // alarme creditor-debtor-name-reads)
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(), Map.of(
                "origin", "creditor_portal", "resource", "debtor_name", "resourceId", titleId.toString(),
                "creditorId", creditorId.toString())));
        return new DebtorName(false, debtor.getName());
    }

    @Override
    public List<PortfolioOption> portfolios() {
        UUID creditorId = creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        readTimeout.apply();
        return portfolios.search(creditorId, null, null, new PageQuery(0, PORTFOLIO_LIMIT)).content().stream()
                .filter(p -> p.creditorId().equals(creditorId))
                .map(p -> new PortfolioOption(p.id(), p.name()))
                .sorted(Comparator.comparing(PortfolioOption::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    // ------------------------------------------------------------------ ficha "Devedor" (ADR 0020)

    @Override
    public Optional<DebtorAnchor> anchor(UUID titleId) {
        UUID creditorId = creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        readTimeout.apply();
        Optional<DebtTitle> title = visible(titleId, creditorId);
        if (title.isEmpty()) {
            return Optional.empty();
        }
        Debtor debtor = debtors.findById(title.get().getDebtorId()).orElse(null);
        if (debtor == null) {
            return Optional.empty();
        }
        if (debtor.isAnonymized()) {
            return Optional.of(new DebtorAnchor(debtor.getId(), true, debtor.isCompany(), null, null, null, true));
        }
        CreditorDebtorReader.Totals totals = debtorReader.totals(creditorId, debtor.getId());
        DebtTitle t = title.get();
        return Optional.of(new DebtorAnchor(debtor.getId(), false, debtor.isCompany(), debtor.maskedDocument(),
                totals.allReturned() ? totals.lastReturnOn() : null, t.displayReference(), t.externalIdMasked()));
    }

    @Override
    public DebtorTitles titles(UUID debtorId, String cursor) {
        UUID creditorId = creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        Cursor after = Cursor.decode(cursor);
        if (debtorId == null) {
            return new DebtorTitles(List.of(), null, 0, 0, BigDecimal.ZERO);
        }
        readTimeout.apply();
        List<UUID> ids = debtorReader.titlePage(creditorId, debtorId, after == null ? null : after.dueDate(),
                after == null ? null : after.id(), CreditorDebtorQueries.TITLES_PAGE_SIZE + 1);
        List<UUID> page = ids.subList(0, Math.min(CreditorDebtorQueries.TITLES_PAGE_SIZE, ids.size()));
        Map<UUID, DebtTitle> loaded = titles.findAllByIdIn(page).stream()
                .filter(t -> t.getCreditorId().equals(creditorId) && t.getDebtorId().equals(debtorId))
                .collect(Collectors.toMap(DebtTitle::getId, Function.identity()));
        List<DebtTitle> ordered = page.stream().map(loaded::get).filter(Objects::nonNull).toList();
        String next = null;
        if (ids.size() > CreditorDebtorQueries.TITLES_PAGE_SIZE && !ordered.isEmpty()) {
            DebtTitle last = ordered.getLast();
            next = new Cursor(last.getDueDate(), last.getId()).encode();
        }
        if (after != null) {
            // os totais são da abertura (indicadores): as páginas seguintes não os repetem
            return new DebtorTitles(views(creditorId, ordered), next, 0, 0, BigDecimal.ZERO);
        }
        CreditorDebtorReader.Totals totals = debtorReader.totals(creditorId, debtorId);
        return new DebtorTitles(views(creditorId, ordered), next, totals.total(), totals.inCollection(),
                totals.openBalance());
    }

    @Override
    public List<TitleEvent> timeline(UUID debtorId, TimelineQuery query) {
        UUID creditorId = creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        if (debtorId == null || query == null) {
            return List.of();
        }
        readTimeout.apply();
        List<CreditorDebtorReader.TitleEventRow> rows = debtorReader.timeline(creditorId, debtorId, query);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, TitleRef> refs = refs(creditorId, debtorId, rows.stream()
                .map(CreditorDebtorReader.TitleEventRow::titleId).collect(Collectors.toSet()));
        Map<UUID, String> suspensions = new HashMap<>();
        titles.findAllByIdIn(rows.stream().filter(r -> Kind.TITLE_SUSPENDED.name().equals(r.kind()))
                        .map(CreditorDebtorReader.TitleEventRow::titleId).distinct().toList()).stream()
                .filter(t -> t.getCreditorId().equals(creditorId))
                .forEach(t -> {
                    String code = suspension(t);
                    if (code != null) {
                        suspensions.put(t.getId(), code);
                    }
                });
        return rows.stream().filter(r -> refs.containsKey(r.titleId())).map(r -> {
            TitleRef ref = refs.get(r.titleId());
            return new TitleEvent(r.occurredOn(), r.kindRank(), r.itemId(), r.kind(), r.titleId(), ref.reference(),
                    ref.masked(), Kind.TITLE_SUSPENDED.name().equals(r.kind()) ? suspensions.get(r.titleId()) : null);
        }).toList();
    }

    @Override
    public Map<UUID, TitleRef> references(UUID debtorId, Set<UUID> titleIds) {
        UUID creditorId = creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        if (debtorId == null || titleIds == null || titleIds.isEmpty()) {
            return Map.of();
        }
        if (titleIds.size() > MAX_REFERENCES) {
            throw new BusinessRuleException("title.references_too_many",
                    "No máximo %d títulos por consulta".formatted(MAX_REFERENCES));
        }
        readTimeout.apply();
        return refs(creditorId, debtorId, titleIds);
    }

    @Override
    public Set<UUID> titleIdsIn(UUID debtorId, UUID portfolioId) {
        UUID creditorId = creditor(Permission.CREDITOR_DEBTOR_ANALYSIS_VIEW);
        if (debtorId == null || portfolioId == null) {
            return Set.of();
        }
        readTimeout.apply();
        return Set.copyOf(debtorReader.titleIdsIn(creditorId, debtorId, portfolioId, MAX_TITLE_IDS));
    }

    /** Referência de exibição dos títulos do devedor no credor (a mesma regra da busca: mascarada com o titular eliminado). */
    private Map<UUID, TitleRef> refs(UUID creditorId, UUID debtorId, Set<UUID> titleIds) {
        List<DebtTitle> own = titles.findAllByIdIn(List.copyOf(titleIds)).stream()
                .filter(t -> t.getCreditorId().equals(creditorId) && t.getDebtorId().equals(debtorId)).toList();
        if (own.isEmpty()) {
            return Map.of();
        }
        boolean anonymized = debtors.findById(debtorId).map(Debtor::isAnonymized).orElse(true);
        Map<UUID, TitleRef> result = new HashMap<>();
        for (DebtTitle t : own) {
            result.put(t.getId(), new TitleRef(t.displayReference(), t.externalIdMasked() || anonymized));
        }
        return Map.copyOf(result);
    }

    // ------------------------------------------------------------------ apoio

    /** Credor do ator {@code CREDITOR} com a permissão; outro tipo de ator → 403 registrado. */
    private UUID creditor(Permission permission) {
        Actor actor = currentActor.get();
        if (!actor.isCreditor()) {
            throw accessScope.denyActorType(RESOURCE);
        }
        accessScope.requirePermission(permission);
        return actor.creditorScope().creditorIds().iterator().next();
    }

    /** Título do credor; de outro credor → vazio com {@code SCOPE_DENIED} no log de acesso. */
    private Optional<DebtTitle> visible(UUID titleId, UUID creditorId) {
        if (titleId == null) {
            return Optional.empty();
        }
        Optional<DebtTitle> found = titles.findById(titleId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        try {
            accessScope.requireVisible(RESOURCE, titleId, found.get().getCreditorId());
        } catch (ResourceNotFoundException e) {
            return Optional.empty();
        }
        return found.get().getCreditorId().equals(creditorId) ? found : Optional.empty();
    }

    /** Títulos em lista branca, com contrato, carteira e documento mascarado lidos em lote. */
    private List<CreditorTitle> views(UUID creditorId, List<DebtTitle> page) {
        if (page.isEmpty()) {
            return List.of();
        }
        Set<UUID> contractIds = page.stream().map(DebtTitle::getOriginContractId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> contractRefs = contractIds.isEmpty() ? Map.of()
                : contracts.findDisplayRows(creditorId, contractIds).stream()
                .collect(Collectors.toMap(ContractDisplayRow::id, ContractDisplayRow::displayExternalId, (a, b) -> a));
        Map<UUID, String> portfolioNames = portfolios.getAll(page.stream().map(DebtTitle::getPortfolioId)
                        .collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(PortfolioView::id, PortfolioView::name, (a, b) -> a));
        Map<UUID, Debtor> debtorsById = debtors.findAllByIdIn(page.stream().map(DebtTitle::getDebtorId)
                        .collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Debtor::getId, Function.identity(), (a, b) -> a));
        return page.stream().map(t -> view(t, contractRefs, portfolioNames, debtorsById.get(t.getDebtorId()))).toList();
    }

    private static CreditorTitle view(DebtTitle t, Map<UUID, String> contractRefs, Map<UUID, String> portfolioNames,
                                      Debtor debtor) {
        String reference = t.displayReference();
        boolean masked = t.externalIdMasked() || (debtor != null && debtor.isAnonymized());
        String document = debtor == null || debtor.isAnonymized() ? null : debtor.maskedDocument();
        return new CreditorTitle(t.getId(), reference, masked,
                t.getOriginContractId() == null ? null : contractRefs.get(t.getOriginContractId()),
                t.getInstallmentNumber(), t.getDueDate(), t.getPrincipalAmount().amount(), t.getOpenBalance().amount(),
                new PortfolioOption(t.getPortfolioId(), portfolioNames.get(t.getPortfolioId())), document,
                t.getStatus().name(),
                t.getStatus() == TitleStatus.CANCELLED && t.getCancellationReasonCode() != null
                        ? t.getCancellationReasonCode().name() : null,
                suspension(t), t.isDisputeBlocked(), t.getCreditorSuspensionRequestId());
    }

    /**
     * Suspensão codificada para o credor: pela carga com pagamento ou cancelamento informado, a pedido do credor por
     * outro caminho, ou pela assessoria (sem origem gravada também conta como assessoria: nunca se afirma que o credor
     * pediu o que não se sabe).
     */
    static String suspension(DebtTitle t) {
        if (t.getStatus() != TitleStatus.SUSPENDED) {
            return null;
        }
        if (t.getSuspensionReasonCode() == TitleSuspensionReason.CREDITOR_REPORTED_PAID) {
            return "CREDITOR_IMPORT_PAID";
        }
        if (t.getSuspensionReasonCode() == TitleSuspensionReason.CREDITOR_REPORTED_CANCELLED) {
            return "CREDITOR_IMPORT_CANCELLED";
        }
        SuspensionOrigin origin = t.getSuspensionOrigin();
        return origin != null && origin.byCreditor() ? "CREDITOR" : "AGENCY";
    }

    /** Posição opaca da busca: vencimento e id do último item da página (base64url, sem significado para o cliente). */
    record Cursor(LocalDate dueDate, UUID id) {

        String encode() {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((dueDate + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            try {
                if (value.length() > 80) {
                    throw new IllegalArgumentException("cursor longo");
                }
                String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split("\\|");
                if (parts.length != 2) {
                    throw new IllegalArgumentException("cursor");
                }
                return new Cursor(LocalDate.parse(parts[0]), UUID.fromString(parts[1]));
            } catch (IllegalArgumentException | DateTimeParseException e) {
                throw new BusinessRuleException("title.cursor_invalid", "Posição da lista inválida. Busque de novo.");
            }
        }
    }
}
