package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases;
import br.com.gestorcobranca.identity.application.port.in.creditor.CreditorStepUp;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorDailyPoint;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorFileContent;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorOpenPeriod;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorResponseCommand;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorStatementDetail;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorStatementSummary;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorTotals;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorComponents;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorMovement;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorMovementPage;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorMovementTotals;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases.CreditorReconciliationFile;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.security.StepUpPurpose;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Prestação de contas no portal do credor: traduz para a lista de campos permitidos e orquestra o aceite com MFA. */
@Service
@Transactional
class CreditorStatementService implements CreditorStatementUseCases {

    private final CreditorSettlementUseCases settlement;
    private final CreditorStepUp stepUp;
    private final CreditorPortalMetrics metrics;
    private final Clock clock;

    CreditorStatementService(CreditorSettlementUseCases settlement, CreditorStepUp stepUp, CreditorPortalMetrics metrics,
                             Clock clock) {
        this.settlement = settlement;
        this.stepUp = stepUp;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public MovementPage movements(UUID statementId, String kind, UUID focus, PageQuery page) {
        CreditorMovementPage p = settlement.statementMovements(statementId, kind, focus, page);
        CreditorMovementTotals t = p.totals();
        return new MovementPage(p.content().stream().map(CreditorStatementService::movement).toList(), p.page(),
                p.size(), p.totalElements(), p.totalPages(),
                new MovementTotals(t.payments(), t.reversals(), t.discounts(), t.discountReversals()), p.focusId());
    }

    /** Transação de escrita: o settlement registra o evento de negócio da geração (não pode ser somente leitura). */
    @Override
    public ReconciliationFile reconciliationFile(LocalDate from, LocalDate to) {
        Instant start = Instant.now(clock);
        try {
            CreditorReconciliationFile f = settlement.reconciliationFile(from, to);
            metrics.reconciliationExport("generated", Duration.between(start, Instant.now(clock)), f.rows());
            return new ReconciliationFile(new FileContent(f.fileName(), f.contentType(), f.size(), f.sha256(),
                    f.content()), f.layoutVersion());
        } catch (BusinessRuleException e) {
            metrics.reconciliationExport("reconciliation.too_large".equals(e.code()) ? "too_large" : "invalid",
                    Duration.between(start, Instant.now(clock)), -1);
            throw e;
        } catch (ScopeAccessDeniedException e) {
            metrics.reconciliationExport("denied", Duration.between(start, Instant.now(clock)), -1);
            throw e;
        } catch (TemporarilyUnavailableException e) {
            // duração máxima da geração (503 reconciliation.timeout, AQ-07)
            metrics.reconciliationExport("timeout", Duration.between(start, Instant.now(clock)), -1);
            throw e;
        } catch (RuntimeException e) {
            metrics.reconciliationExport("failed", Duration.between(start, Instant.now(clock)), -1);
            throw e;
        }
    }

    private static Movement movement(CreditorMovement m) {
        CreditorComponents c = m.components();
        return new Movement(m.id(), m.kind(), m.reversesId(), m.reversedStatementId(), m.reversedStatementSequence(),
                m.occurredOn(), m.paidOn(), m.titleId(), m.titleReference(), m.referenceMasked(), m.contractReference(),
                m.agreementId(), m.agreementAmount(), m.agreementInstallmentCount(), m.installmentNumbers(), m.method(),
                m.receivedBy(), c == null ? null : new Components(c.principal(), c.interest(), c.fine(), c.fees(),
                c.honorarium()), m.total(), m.agencyHonorarium(), m.creditorHonorarium(), m.commission(),
                m.commissionRate(), m.commissionRule(), m.fixedFee(), m.transferEffect(), m.titleStatusAfter(),
                m.agreementStatusAfter(), m.currentTitleStatus());
    }

    @Override
    @Transactional(readOnly = true)
    public List<StatementItem> statements() {
        return settlement.statements().stream().map(CreditorStatementService::item).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public StatementDetail statement(UUID statementId) {
        return detail(settlement.statement(statementId));
    }

    @Override
    @Transactional(readOnly = true)
    public OpenPeriod openPeriod() {
        CreditorOpenPeriod p = settlement.openPeriod();
        return new OpenPeriod(p.periodStart(), p.asOf(), p.expectedPeriodEnd(), p.recovered(), p.netTransfer(),
                p.direction(), p.calculatedAt(), daily(p.daily()), daily(p.previousDaily()));
    }

    @Override
    @Transactional(readOnly = true)
    public FileContent download(UUID statementId, UUID fileId) {
        CreditorFileContent f = settlement.download(statementId, fileId);
        return new FileContent(f.fileName(), f.contentType(), f.size(), f.sha256(), f.content());
    }

    @Override
    public StatementDetail acknowledge(UUID statementId, AcknowledgeCommand c) {
        Guard.require(c != null && c.code() != null && c.code().matches("\\d{6}"), "statement.mfa_required",
                "Informe o código de 6 dígitos do autenticador");
        // sem efeito, antes do código: perfil que não responde (ou demonstrativo que não é dele) não gasta tentativa
        settlement.requireCanRespond(statementId);
        // confere o código antes de qualquer efeito; se o aceite falhar depois, a transação inteira volta
        String proof = stepUp.verify(c.code(), StepUpPurpose.STATEMENT_ACKNOWLEDGE, statementId.toString());
        return detail(settlement.acknowledge(statementId,
                new CreditorResponseCommand(c.note(), c.fileSha256(), c.clientIp(), proof)));
    }

    @Override
    public StatementDetail contest(UUID statementId, ContestCommand c) {
        Guard.require(c != null && c.reason() != null && !c.reason().isBlank(), "statement.contest_reason_required",
                "Informe o motivo da contestação");
        return detail(settlement.contest(statementId,
                new CreditorResponseCommand(c.reason(), List.of(), c.clientIp(), null)));
    }

    static StatementItem item(CreditorStatementSummary s) {
        return new StatementItem(s.id(), s.sequenceNumber(), s.periodStart(), s.periodEnd(), s.status(), s.recovered(),
                s.netTransfer(), s.direction(), s.sentAt(), s.respondedAt(), s.responseDueOn(), s.responseOverdue(),
                s.transferred(), s.outstanding());
    }

    private static List<DailyPoint> daily(List<CreditorDailyPoint> points) {
        return points.stream().map(d -> new DailyPoint(d.day(), d.date(), d.recovered(), d.netTransfer())).toList();
    }

    private static StatementDetail detail(CreditorStatementDetail d) {
        CreditorTotals t = d.totals();
        return new StatementDetail(item(d.summary()),
                new Totals(t.receivedByAgency(), t.receivedByCreditor(), t.reversed(), t.recovered(),
                        t.agencyHonorarium(), t.commission(), t.fixedFees(), t.expenses(), t.adjustments(),
                        t.netTransfer()),
                d.files().stream().map(f -> new FileItem(f.id(), f.format(), f.fileName(), f.size(), f.sha256(),
                        f.createdAt())).toList(),
                d.transferred(), d.outstanding(), d.responseNote(), d.respondedInPortal());
    }
}
