package br.com.gestorcobranca.negotiation.domain.repository;

import br.com.gestorcobranca.shared.paging.ChangeQuery;

import br.com.gestorcobranca.negotiation.domain.model.agreement.Agreement;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementPayment;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementStatus;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Acordos e pagamentos aplicados. */
public interface AgreementRepository {

    Agreement save(Agreement agreement);

    /** Grava e sincroniza com o banco (encerrar o acordo substituído antes de vincular os títulos ao novo). */
    Agreement saveAndFlush(Agreement agreement);

    Optional<Agreement> findById(UUID id);

    /** Bloqueia a linha do acordo (baixas, estornos, quebra e lançamentos são serializados por acordo). */
    Optional<Agreement> findByIdForUpdate(UUID id);

    Optional<Agreement> findByProposalId(UUID proposalId);

    Page<Agreement> search(Collection<UUID> creditorIds, UUID creditorId, UUID debtorId, UUID caseId,
                           AgreementStatus status, Pageable page);

    /**
     * Quantidade, total negociado e total pago por situação, com os mesmos filtros da busca ({@code creditorIds}
     * nulo = sem restrição de escopo; vazio = nenhum acordo).
     */
    List<AgreementSummary.StatusTotals> totalsByStatus(Collection<UUID> creditorIds, UUID creditorId, UUID debtorId,
                                                       UUID caseId);

    /** Ids dos acordos em vigor com parcela não paga vencida antes de {@code date}, em ordem de id. */
    List<UUID> findActiveIdsWithInstallmentDueBefore(LocalDate date, UUID afterId, int limit);

    /** Acordos em vigor que cobrem algum dos títulos. */
    List<Agreement> findActiveCovering(Collection<UUID> titleIds);

    /** Acordos quebrados e ainda não renegociados que cobriam algum dos títulos (vínculos já liberados pela quebra). */
    List<Agreement> findBrokenNotReplacedCovering(Collection<UUID> titleIds);

    /**
     * Todos os acordos que cobrem ou cobriram o título (inclusive encerrados e com o vínculo liberado), do mais recente
     * ao mais antigo (índice {@code ix_agreement_title_title}).
     */
    List<Agreement> findAllCovering(UUID titleId);

    List<Agreement> findByDebtorId(UUID debtorId);

    /** Acordos em vigor do devedor no credor (índice {@code ix_agreement_debtor}). */
    List<Agreement> findActiveOf(UUID creditorId, UUID debtorId);

    /** Leitura incremental: até {@code limit + 1} acordos do credor alterados na janela, depois do cursor. */
    List<Agreement> findChanges(UUID creditorId, ChangeQuery query);

    AgreementPayment save(AgreementPayment payment);

    Optional<AgreementPayment> findPayment(UUID agreementId, UUID paymentId);

    List<AgreementPayment> findPaymentsByPaymentId(UUID paymentId);

    List<AgreementPayment> findPayments(UUID agreementId);
}
