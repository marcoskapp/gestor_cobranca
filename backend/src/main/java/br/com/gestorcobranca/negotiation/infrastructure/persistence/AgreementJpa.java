package br.com.gestorcobranca.negotiation.infrastructure.persistence;

import br.com.gestorcobranca.shared.paging.ChangeQuery;
import br.com.gestorcobranca.shared.paging.ChangeSpecifications;

import br.com.gestorcobranca.negotiation.domain.model.agreement.Agreement;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementPayment;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementStatus;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementSummary;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AgreementJpa extends JpaRepository<Agreement, UUID>, JpaSpecificationExecutor<Agreement> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Agreement a where a.id = :id")
    Optional<Agreement> lockById(@Param("id") UUID id);

    Optional<Agreement> findByProposalId(UUID proposalId);

    @Query("""
            select distinct a.id from Agreement a join a.installments i
            where a.status in (br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementStatus.FORMALIZED,
                               br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementStatus.IN_PAYMENT)
              and i.status <> br.com.gestorcobranca.negotiation.domain.model.agreement.InstallmentStatus.PAID
              and i.dueDate < :date
              and a.id > :afterId
            order by a.id
            limit :limit
            """)
    List<UUID> activeIdsWithDueBefore(@Param("date") LocalDate date, @Param("afterId") UUID afterId,
                                      @Param("limit") int limit);

    @Query("""
            select distinct a from Agreement a join a.titles t
            where t.active = true and t.titleId in :titleIds
            """)
    List<Agreement> activeCovering(@Param("titleIds") Collection<UUID> titleIds);

    /** Índice {@code ix_agreement_title_title} (V0754): vínculos por título, inclusive os liberados. */
    @Query("""
            select distinct a from Agreement a join a.titles t
            where a.status = br.com.gestorcobranca.negotiation.domain.model.agreement.AgreementStatus.BROKEN
              and a.replacedByAgreementId is null
              and t.titleId in :titleIds
            """)
    List<Agreement> brokenNotReplacedCovering(@Param("titleIds") Collection<UUID> titleIds);

    /** Índice {@code ix_agreement_title_title} (V0754): vínculos do título, inclusive os liberados. */
    @Query("""
            select distinct a from Agreement a join a.titles t
            where t.titleId = :titleId
            order by a.formalizedAt desc, a.id
            """)
    List<Agreement> allCovering(@Param("titleId") UUID titleId);

    List<Agreement> findByDebtorId(UUID debtorId);

    List<Agreement> findByCreditorIdAndDebtorIdAndStatusIn(UUID creditorId, UUID debtorId,
                                                           Collection<AgreementStatus> statuses);
}

interface AgreementPaymentJpa extends JpaRepository<AgreementPayment, UUID> {

    Optional<AgreementPayment> findByAgreementIdAndPaymentId(UUID agreementId, UUID paymentId);

    List<AgreementPayment> findByPaymentId(UUID paymentId);

    List<AgreementPayment> findByAgreementIdOrderByCreatedAtAsc(UUID agreementId);
}

@Repository
class JpaAgreementRepository implements AgreementRepository {

    private final AgreementJpa agreements;
    private final AgreementPaymentJpa payments;
    private final NamedParameterJdbcTemplate jdbc;

    JpaAgreementRepository(AgreementJpa agreements, AgreementPaymentJpa payments, NamedParameterJdbcTemplate jdbc) {
        this.agreements = agreements;
        this.payments = payments;
        this.jdbc = jdbc;
    }

    @Override
    public Agreement save(Agreement agreement) {
        return agreements.save(agreement);
    }

    @Override
    public Agreement saveAndFlush(Agreement agreement) {
        return agreements.saveAndFlush(agreement);
    }

    @Override
    public Optional<Agreement> findById(UUID id) {
        return agreements.findById(id);
    }

    @Override
    public Optional<Agreement> findByIdForUpdate(UUID id) {
        return agreements.lockById(id);
    }

    @Override
    public Optional<Agreement> findByProposalId(UUID proposalId) {
        return agreements.findByProposalId(proposalId);
    }

    @Override
    public Page<Agreement> search(Collection<UUID> creditorIds, UUID creditorId, UUID debtorId, UUID caseId,
                                  AgreementStatus status, Pageable page) {
        Specification<Agreement> spec = Specification.unrestricted();
        if (creditorIds != null) {
            spec = spec.and((root, q, cb) -> creditorIds.isEmpty() ? cb.disjunction() : root.get("creditorId").in(creditorIds));
        }
        if (creditorId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("creditorId"), creditorId));
        }
        if (debtorId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("debtorId"), debtorId));
        }
        if (caseId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("caseId"), caseId));
        }
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        }
        return agreements.findAll(spec, page);
    }

    /** Agregado sob RLS (assessoria da sessão); índices de devedor e de caso de {@code negotiation.agreement}. */
    @Override
    public List<AgreementSummary.StatusTotals> totalsByStatus(Collection<UUID> creditorIds, UUID creditorId,
                                                              UUID debtorId, UUID caseId) {
        if (creditorIds != null && creditorIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("restricted", creditorIds != null)
                .addValue("creditors", creditorIds == null ? List.of(new UUID(0, 0)) : creditorIds)
                .addValue("creditor", creditorId).addValue("debtor", debtorId).addValue("caseId", caseId);
        return jdbc.query("""
                select status, count(*) as n, coalesce(sum(total_amount), 0) as total,
                       coalesce(sum(paid_amount), 0) as paid
                  from negotiation.agreement
                 where (not :restricted or creditor_id in (:creditors))
                   and (cast(:creditor as uuid) is null or creditor_id = :creditor)
                   and (cast(:debtor as uuid) is null or debtor_id = :debtor)
                   and (cast(:caseId as uuid) is null or case_id = :caseId)
                 group by status
                """, p, (rs, i) -> new AgreementSummary.StatusTotals(AgreementStatus.valueOf(rs.getString("status")),
                rs.getLong("n"), rs.getBigDecimal("total"), rs.getBigDecimal("paid")));
    }

    @Override
    public List<Agreement> findChanges(UUID creditorId, ChangeQuery query) {
        return agreements.findAll(ChangeSpecifications.<Agreement>window(query, List.of(creditorId)),
                ChangeSpecifications.page(query)).getContent();
    }

    @Override
    public List<UUID> findActiveIdsWithInstallmentDueBefore(LocalDate date, UUID afterId, int limit) {
        return agreements.activeIdsWithDueBefore(date, afterId == null ? new UUID(0L, 0L) : afterId, limit);
    }

    @Override
    public List<Agreement> findActiveCovering(Collection<UUID> titleIds) {
        return titleIds.isEmpty() ? List.of() : agreements.activeCovering(titleIds);
    }

    @Override
    public List<Agreement> findBrokenNotReplacedCovering(Collection<UUID> titleIds) {
        return titleIds.isEmpty() ? List.of() : agreements.brokenNotReplacedCovering(titleIds);
    }

    @Override
    public List<Agreement> findAllCovering(UUID titleId) {
        return titleId == null ? List.of() : agreements.allCovering(titleId);
    }

    @Override
    public List<Agreement> findByDebtorId(UUID debtorId) {
        return agreements.findByDebtorId(debtorId);
    }

    @Override
    public List<Agreement> findActiveOf(UUID creditorId, UUID debtorId) {
        return agreements.findByCreditorIdAndDebtorIdAndStatusIn(creditorId, debtorId,
                EnumSet.of(AgreementStatus.FORMALIZED, AgreementStatus.IN_PAYMENT));
    }

    @Override
    public AgreementPayment save(AgreementPayment payment) {
        return payments.save(payment);
    }

    @Override
    public Optional<AgreementPayment> findPayment(UUID agreementId, UUID paymentId) {
        return payments.findByAgreementIdAndPaymentId(agreementId, paymentId);
    }

    @Override
    public List<AgreementPayment> findPaymentsByPaymentId(UUID paymentId) {
        return payments.findByPaymentId(paymentId);
    }

    @Override
    public List<AgreementPayment> findPayments(UUID agreementId) {
        return payments.findByAgreementIdOrderByCreatedAtAsc(agreementId);
    }
}
