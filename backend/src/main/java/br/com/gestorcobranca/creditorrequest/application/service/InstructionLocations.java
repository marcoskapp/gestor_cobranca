package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.collection.application.port.in.requests.CaseRequestContexts;
import br.com.gestorcobranca.collection.application.port.in.requests.CaseRequestContexts.CaseContext;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest.Location;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts.TitleContext;
import br.com.gestorcobranca.debt.application.port.in.requests.TitleRequestContexts.TitleReference;
import br.com.gestorcobranca.organization.application.port.in.PortfolioUseCases;
import br.com.gestorcobranca.organization.application.port.in.PortfolioUseCases.PortfolioView;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Localização das instruções (título, caso, carteira ou o credor todo), conferida pelos módulos donos — o título pelo
 * {@code debt :: requests}, o caso pelo {@code collection :: requests} e a carteira pelo
 * {@code organization :: usecases} —, sem copiar a regra de acesso deles. As instruções não usam a
 * {@link RequestContextPolicy} da contestação: não têm juntada nem "quem trabalha o contexto"; quem age vem do
 * {@code RequestRouting}.
 */
@Component
class InstructionLocations {

    private final TitleRequestContexts titles;
    private final CaseRequestContexts cases;
    private final PortfolioUseCases portfolios;

    InstructionLocations(TitleRequestContexts titles, CaseRequestContexts cases, PortfolioUseCases portfolios) {
        this.titles = titles;
        this.cases = cases;
        this.portfolios = portfolios;
    }

    /**
     * Localização indicada pela pessoa do credor. Título fora de cobrança → 409; devedor com os dados eliminados → 409;
     * caso sem cobrança ativa → 409; carteira de outro credor → 404.
     */
    Location forCreditor(ContextType type, UUID titleId, UUID portfolioId, UUID creditorId) {
        Guard.require(type != null && type != ContextType.DISPUTE, "creditor_request.location_invalid",
                "Escolha onde a instrução vale");
        return switch (type) {
            case TITLE -> {
                TitleContext t = creditorTitle(titleId);
                UUID caseId = cases.forCreditorByTitle(titleId).map(CaseContext::caseId).orElse(null);
                yield new Location(ContextType.TITLE, t.titleId(), creditorId, t.debtorId(), t.titleId(), caseId);
            }
            case CASE -> {
                TitleContext t = creditorTitle(titleId);
                CaseContext c = cases.forCreditorByTitle(titleId).orElseThrow(() -> new ConflictException(
                        "case.no_active_collection", "Este título não tem cobrança ativa na assessoria"));
                yield new Location(ContextType.CASE, c.caseId(), creditorId, t.debtorId(), t.titleId(), c.caseId());
            }
            case PORTFOLIO -> {
                Guard.require(portfolioId != null, "creditor_request.portfolio_required", "Escolha a carteira");
                PortfolioView p = portfolios.get(portfolioId);
                if (!p.creditorId().equals(creditorId)) {
                    throw ResourceNotFoundException.of("portfolio", portfolioId);
                }
                yield new Location(ContextType.PORTFOLIO, p.id(), creditorId, null, null, null);
            }
            case CREDITOR -> new Location(ContextType.CREDITOR, null, creditorId, null, null, null);
            case DISPUTE -> throw new IllegalStateException();
        };
    }

    /** Conferência do título do credor (o mesmo 404 para outro credor e inexistente). */
    TitleContext creditorTitle(UUID titleId) {
        Guard.require(titleId != null, "creditor_request.title_required", "Escolha o título");
        TitleContext t = titles.forCreditor(titleId);
        Guard.requireState(!t.debtorAnonymized(), "creditor_request.debtor_anonymized",
                "Os dados do devedor deste título foram eliminados: não é possível enviar instruções sobre ele.");
        Guard.requireState(t.open(), "title.not_open",
                "Este título não está mais em cobrança (quitado, cancelado ou devolvido)");
        return t;
    }

    /** Caso ativo do título para a pessoa do credor (suspensão do caso). */
    CaseContext creditorCase(UUID titleId) {
        return cases.forCreditorByTitle(titleId).orElseThrow(() -> new ConflictException("case.no_active_collection",
                "Este título não tem cobrança ativa na assessoria; suspenda o título"));
    }

    /** Caso ativo do título (o "responsável do caso" da suspensão do título), se houver. */
    Optional<UUID> activeCaseOf(UUID titleId) {
        return cases.forCreditorByTitle(titleId).map(CaseContext::caseId);
    }

    /** O pedido é de um local que o usuário da assessoria enxerga (escopo de credores do dono; 404 fora). */
    void requireAgencyVisible(CreditorRequest r) {
        if (r.getTitleId() != null) {
            titles.forAgencyRead(r.getTitleId());
        } else if (r.getContextType() == ContextType.PORTFOLIO) {
            portfolios.get(r.getContextId());
        }
    }

    Map<UUID, TitleReference> references(Set<UUID> titleIds) {
        return titles.referencesOf(titleIds);
    }

    /** Casos ativos atribuídos ao usuário da sessão, no escopo dele (o "responsável do caso"; decisão 1960). */
    Set<UUID> activeCasesOfCurrentUser() {
        return cases.activeAssignedToCurrentUser();
    }

    TitleContext titleForAgency(UUID titleId) {
        return titles.forAgencyRead(titleId);
    }

    TitleContext titleForSystem(UUID titleId) {
        return titles.forSystem(titleId);
    }

    CaseContext caseForSystem(UUID caseId) {
        return cases.forSystem(caseId);
    }

    CaseContext caseForAgency(UUID caseId) {
        return cases.forAgencyRead(caseId);
    }

    /** Título do credor do ator como está agora (conferência do efeito da suspensão na hora). */
    TitleContext titleForCreditor(UUID titleId) {
        return titles.forCreditor(titleId);
    }

    /** Caso ativo do título para a pessoa do credor, como está agora (conferência do efeito). */
    Optional<CaseContext> caseForCreditor(UUID titleId) {
        return cases.forCreditorByTitle(titleId);
    }

    /** O mesmo pedido, com {@link CreditorRequest#effectOf}. */
    static boolean onTitleOrCase(ContextType type) {
        return type == ContextType.TITLE || type == ContextType.CASE;
    }
}
