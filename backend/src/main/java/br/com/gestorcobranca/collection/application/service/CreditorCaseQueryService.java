package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries;
import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.repository.CollectionCaseRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeCreditorRequestRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.collection.domain.service.CreditorCaseHold;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases.TitleView;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.persistence.CreditorPortalReadTimeout;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Caso e contestações de um título no portal do credor (Portal 2, ADR 0017). A retenção sai já reduzida à lista fechada
 * do credor ({@link CreditorCaseHold}); os motivos de inelegibilidade, o responsável e os contatos nunca saem daqui.
 */
@Service
@Transactional(readOnly = true)
class CreditorCaseQueryService implements CreditorCaseQueries {

    private final DebtTitleUseCases titles;
    private final CollectionCaseRepository cases;
    private final DisputeRepository disputes;
    private final DisputeCreditorRequestRepository requests;
    private final CreditorDisputeAccess creditorAccess;
    private final CreditorPortalReadTimeout readTimeout;

    CreditorCaseQueryService(DebtTitleUseCases titles, CollectionCaseRepository cases, DisputeRepository disputes,
                             DisputeCreditorRequestRepository requests, CreditorDisputeAccess creditorAccess,
                             CreditorPortalReadTimeout readTimeout) {
        this.titles = titles;
        this.cases = cases;
        this.disputes = disputes;
        this.requests = requests;
        this.creditorAccess = creditorAccess;
        this.readTimeout = readTimeout;
    }

    @Override
    public Map<UUID, CaseStanding> standingOf(Set<UUID> titleIds) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        if (titleIds == null || titleIds.isEmpty()) {
            return Map.of();
        }
        Guard.require(titleIds.size() <= MAX_TITLES, "case.creditor_titles_too_many",
                "No máximo %d títulos por consulta".formatted(MAX_TITLES));
        readTimeout.apply();
        List<TitleView> own = titles.getAll(titleIds).stream().filter(t -> t.creditorId().equals(creditorId)).toList();
        if (own.isEmpty()) {
            return Map.of();
        }
        // o caso ativo de cada devedor × carteira (índice ix_case_debtor), numa consulta só
        Set<UUID> debtorIds = own.stream().map(TitleView::debtorId).collect(Collectors.toSet());
        Map<String, CollectionCase> active = new HashMap<>();
        for (CollectionCase c : cases.findByDebtorIdInOrderByOpenedAtDesc(debtorIds)) {
            if (c.getStatus().isActive() && c.getCreditorId().equals(creditorId)) {
                active.putIfAbsent(key(c.getDebtorId(), c.getPortfolioId()), c);
            }
        }
        Map<UUID, CaseStanding> result = new HashMap<>();
        for (TitleView t : own) {
            CollectionCase c = active.get(key(t.debtorId(), t.portfolioId()));
            LocalDate lastContact = c == null || c.getLastEffectiveContactAt() == null ? null
                    : LocalDate.ofInstant(c.getLastEffectiveContactAt(), TimeConfig.BUSINESS_ZONE);
            CreditorCaseHold.Hold hold = CreditorCaseHold.of(c);
            result.put(t.id(), new CaseStanding(hold.name(), lastContact,
                    hold == CreditorCaseHold.Hold.CREDITOR_REQUEST ? c.getCreditorHoldRequestId() : null));
        }
        return Map.copyOf(result);
    }

    @Override
    public List<CreditorTitleDispute> disputesOf(UUID titleId) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        if (titleId == null) {
            return List.of();
        }
        readTimeout.apply();
        List<Dispute> found = disputes.findByTitleId(titleId).stream()
                .filter(d -> d.getCreditorId().equals(creditorId)).toList();
        if (found.isEmpty()) {
            return List.of();
        }
        // ficha da contestação só com pedido ao credor (decisão 1423): a mesma regra do CreditorDisputeAccess
        Set<UUID> withRequest = requests.findByDisputeIdIn(found.stream().map(Dispute::getId).toList()).stream()
                .map(r -> r.getDisputeId()).filter(Objects::nonNull).collect(Collectors.toSet());
        return found.stream().map(d -> new CreditorTitleDispute(
                LocalDate.ofInstant(d.getOpenedAt(), TimeConfig.BUSINESS_ZONE),
                d.getStatus().isOpen() ? "IN_PROGRESS" : "CLOSED",
                withRequest.contains(d.getId()) ? d.getId() : null)).toList();
    }

    private static String key(UUID debtorId, UUID portfolioId) {
        return debtorId + ":" + portfolioId;
    }
}
