package br.com.gestorcobranca.debt.application.port.in;

import br.com.gestorcobranca.shared.paging.ChangePage;
import br.com.gestorcobranca.shared.paging.ChangeQuery;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Consulta e gestão do ciclo de vida dos títulos (M02): suspensão, reativação, cancelamento,
 * devolução ao credor e transferência de carteira. Toda mudança preserva o histórico (RB01),
 * é auditada e publica {@code TitleStatusChanged}. Operações em lote são atômicas: se um título
 * não puder ser alterado, nenhum é.
 */
public interface DebtTitleUseCases {

    TitleView get(UUID titleId);

    /**
     * Títulos em lote (até {@value #MAX_GET_ALL}), na ordem do id; os de credor fora do escopo do ator e os inexistentes
     * ficam de fora, sem erro (ex.: o caso de cada título da página da consulta de títulos do portal do credor).
     */
    List<TitleView> getAll(java.util.Collection<UUID> titleIds);

    int MAX_GET_ALL = 500;

    /** Título pelo identificador do credor ({@code id_titulo} da carga); vazio se inexistente ou fora do escopo. */
    java.util.Optional<TitleView> findByExternalId(UUID creditorId, String externalId);

    /**
     * Carteiras em que o devedor tem títulos, <b>todas</b> (sem o filtro de escopo do ator), para regras de proteção
     * que dependem do regime da carteira (superendividamento no compliance, cobrança B2B §8): a proteção do consumidor
     * não pode depender de quem pergunta. Só ids; exige o devedor visível ao ator (404).
     */
    List<UUID> portfolioIdsOfDebtor(UUID debtorId);

    /** Títulos do devedor em credores do escopo do ator. */
    List<TitleView> listByDebtor(UUID debtorId);

    PageResponse<TitleView> search(TitleSearch filter, PageQuery page);

    /** Saldo por componente calculado do razão e saldos informados pelo credor nas cargas. */
    TitleBalanceView balance(UUID titleId);

    LedgerPage ledger(UUID titleId, PageQuery page);

    /** Períodos de titularidade (credor/carteira) do título, do mais antigo ao atual. */
    List<OwnershipView> ownershipHistory(UUID titleId);

    /**
     * Sincronização incremental (API pública): títulos dos credores do escopo alterados na janela, em ordem de
     * atualização e id, paginados por cursor.
     *
     * @param creditorId  credor (obrigatório; precisa estar no escopo)
     * @param portfolioId carteira do credor (opcional)
     */
    ChangePage<TitleView> changes(UUID creditorId, UUID portfolioId, ChangeQuery query);

    /**
     * @param expectedVersion versão que o chamador leu (concorrência otimista, {@code If-Match}); diferente da atual →
     *                        {@code PreconditionFailedException}; nulo = sem verificação
     */
    TitleView suspend(UUID titleId, String reason, Long expectedVersion);

    TitleView reactivate(UUID titleId, Long expectedVersion);

    /**
     * Reativa o título suspenso com o motivo codificado da retomada ({@code CreditorSuspension.ReleaseReason}),
     * obrigatório para a assessoria quando a suspensão foi pedida pela pessoa do credor no portal (Portal 3, decisão
     * 1935); a integração do credor grava {@code CREDITOR_SYSTEM}. Nas demais suspensões, o motivo é ignorado.
     */
    TitleView reactivate(UUID titleId, String releaseReason, Long expectedVersion);

    /**
     * Suspensão pela carga do credor porque ele informou o título como pago ou cancelado (H07 2b): motivo em texto e
     * codificado, com o lote em processamento. Só o processamento da carga chama: ator {@code SYSTEM} com
     * {@code IMPORT_EXECUTE}; os demais atores são recusados (403). Vai para o {@code DebtIngestionPort} quando o
     * {@code DebtIngestionService} for liberado (decisão 1580).
     *
     * @param reportedSituation          PAID ou CANCELLED
     * @param reportedCancellationReason motivo do cancelamento informado pelo credor (coluna {@code motivo_cancelamento},
     *                                   fase B3): um dos códigos de {@link #cancel(UUID, String, String, Long)}; só com
     *                                   CANCELLED; nulo quando não informado
     */
    TitleView suspendReportedByCreditor(UUID titleId, String reportedSituation, String reportedCancellationReason,
                                        UUID importBatchId, String reason);

    TitleView cancel(UUID titleId, String reason, Long expectedVersion);

    /**
     * Cancelamento com motivo padronizado (decisão 1856): PRODUCT_RETURN, PAID_TO_CREDITOR, REGISTRATION_ERROR,
     * CREDITOR_AGREEMENT, DISPUTE_UPHELD ou OTHER; o texto continua obrigatório. Só classificação (sem efeito financeiro).
     */
    TitleView cancel(UUID titleId, String reasonCode, String reason, Long expectedVersion);

    /** Devolve os títulos ao credor e encerra a titularidade. */
    List<TitleView> returnToCreditor(Collection<UUID> titleIds, String reason);

    /** Devolve um título ao credor, com verificação opcional da versão lida ({@code If-Match}). */
    TitleView returnToCreditor(UUID titleId, String reason, Long expectedVersion);

    /** Move os títulos para outra carteira do mesmo credor, encerrando e abrindo titularidade. */
    List<TitleView> transferPortfolio(Collection<UUID> titleIds, UUID targetPortfolioId, String reason);

    /**
     * <strong>Uso interno do módulo collection; não exposto via web.</strong> Devedores com títulos
     * gravados ou atualizados pelo lote de importação (abertura e atualização de casos após
     * {@code PortfolioLoaded}). Paginação por chave ({@code debtorId > afterDebtorId}, em ordem de
     * id). Exige o credor no escopo do ator.
     *
     * @param afterDebtorId último devedor do lote anterior; nulo para começar do início
     * @param limit         tamanho do lote (1 a 1000)
     */
    List<UUID> debtorIdsByImportBatch(UUID creditorId, UUID importBatchId, UUID afterDebtorId, int limit);

    /**
     * Filtros (todos opcionais). Os filtros de atraso consideram apenas títulos em cobrança
     * (OPEN ou SUSPENDED) e a data de hoje no fuso de operação.
     *
     * @param status        OPEN, SETTLED, CANCELLED, SUSPENDED ou RETURNED
     * @param importBatchId lote de importação que criou o título (do lote para os títulos importados)
     */
    record TitleSearch(UUID creditorId, UUID portfolioId, UUID debtorId, String status, LocalDate dueFrom,
                       LocalDate dueTo, Integer minOverdueDays, Integer maxOverdueDays, UUID importBatchId,
                       Boolean paidToCreditor) {

        /** Sem o filtro "Pago ao credor". */
        public TitleSearch(UUID creditorId, UUID portfolioId, UUID debtorId, String status, LocalDate dueFrom,
                           LocalDate dueTo, Integer minOverdueDays, Integer maxOverdueDays, UUID importBatchId) {
            this(creditorId, portfolioId, debtorId, status, dueFrom, dueTo, minOverdueDays, maxOverdueDays, importBatchId,
                    null);
        }
    }

    /**
     * @param version   versão do registro (lock otimista) — {@code ETag} da API pública
     * @param updatedAt última alteração do título
     * @param creditorPaidTotal parte de {@code paidTotal} paga diretamente ao credor (H07): positiva = selo
     *                          "Pago ao credor"
     * @param cancellationReasonCode         motivo padronizado do cancelamento (decisão 1856); só em CANCELLED
     * @param reportedCancellationReasonCode motivo do cancelamento informado pelo credor na carga (fase B3); só no
     *                                       título suspenso porque o credor informou cancelamento
     * @param suspensionOrigin               quem pediu a suspensão em vigor ({@code SuspensionOrigin}); nulo fora dela
     * @param creditorSuspensionRequestId    pedido de origem da suspensão pedida pela pessoa do credor no portal em
     *                                       vigor (Portal 3, decisão 1958); com {@code creditorSuspendedAt} e o motivo
     *                                       codificado ({@code CreditorSuspension.Reason}); nulos fora dela
     */
    record TitleView(UUID id, UUID creditorId, UUID portfolioId, UUID debtorId, UUID originContractId,
                     String externalId, Integer installmentNumber, LocalDate dueDate, BigDecimal principalAmount,
                     BigDecimal openBalance, BigDecimal paidTotal, String status, String statusReason,
                     boolean disputeBlocked, UUID disputeId, Instant lastPaymentAt, long daysOverdue,
                     UUID importBatchId, long version, Instant updatedAt, BigDecimal creditorPaidTotal,
                     String cancellationReasonCode, String reportedCancellationReasonCode, String suspensionOrigin,
                     UUID creditorSuspensionRequestId, Instant creditorSuspendedAt, String creditorSuspensionReason) {

        /** Sem a origem da suspensão (contrato anterior ao Portal 3). */
        public TitleView(UUID id, UUID creditorId, UUID portfolioId, UUID debtorId, UUID originContractId,
                         String externalId, Integer installmentNumber, LocalDate dueDate, BigDecimal principalAmount,
                         BigDecimal openBalance, BigDecimal paidTotal, String status, String statusReason,
                         boolean disputeBlocked, UUID disputeId, Instant lastPaymentAt, long daysOverdue,
                         UUID importBatchId, long version, Instant updatedAt, BigDecimal creditorPaidTotal,
                         String cancellationReasonCode, String reportedCancellationReasonCode) {
            this(id, creditorId, portfolioId, debtorId, originContractId, externalId, installmentNumber, dueDate,
                    principalAmount, openBalance, paidTotal, status, statusReason, disputeBlocked, disputeId,
                    lastPaymentAt, daysOverdue, importBatchId, version, updatedAt, creditorPaidTotal,
                    cancellationReasonCode, reportedCancellationReasonCode, null, null, null, null);
        }

        public TitleView(UUID id, UUID creditorId, UUID portfolioId, UUID debtorId, UUID originContractId,
                         String externalId, Integer installmentNumber, LocalDate dueDate, BigDecimal principalAmount,
                         BigDecimal openBalance, BigDecimal paidTotal, String status, String statusReason,
                         boolean disputeBlocked, UUID disputeId, Instant lastPaymentAt, long daysOverdue,
                         UUID importBatchId, long version, Instant updatedAt, BigDecimal creditorPaidTotal) {
            this(id, creditorId, portfolioId, debtorId, originContractId, externalId, installmentNumber, dueDate,
                    principalAmount, openBalance, paidTotal, status, statusReason, disputeBlocked, disputeId,
                    lastPaymentAt, daysOverdue, importBatchId, version, updatedAt, creditorPaidTotal, null, null);
        }
    }

    /**
     * @param component  PRINCIPAL, INTEREST, FINE, FEES ou HONORARIUM
     * @param charged    abertura, encargos e ajustes
     * @param discounted descontos e baixas
     * @param paid       pagamentos brutos
     * @param reversed   estornos
     * @param balance    saldo do componente
     */
    record ComponentBalanceView(String component, BigDecimal charged, BigDecimal discounted, BigDecimal paid,
                                BigDecimal reversed, BigDecimal balance) {
    }

    record BalanceSnapshotView(LocalDate referenceDate, BigDecimal reportedBalance, UUID importBatchId,
                               Instant recordedAt) {
    }

    /**
     * @param divergence saldo do razão menos o último saldo informado pelo credor (nulo sem informação)
     * @param snapshots  saldos informados mais recentes (até 12)
     */
    record TitleBalanceView(UUID titleId, String status, List<ComponentBalanceView> components, BigDecimal openBalance,
                            BigDecimal paidTotal, Instant lastPaymentAt, BigDecimal divergence,
                            List<BalanceSnapshotView> snapshots) {
    }

    /**
     * @param amount     valor com sinal: positivo aumenta o saldo (abertura, encargo, estorno),
     *                   negativo reduz (pagamento, desconto, baixa)
     * @param receivedBy AGENCY ou CREDITOR em pagamento e estorno (nulo nos demais e antes do H07)
     */
    record LedgerEntryView(UUID id, String entryType, String component, BigDecimal amount, Instant occurredAt,
                           String referenceType, UUID referenceId, String reason, Instant recordedAt, String receivedBy) {
    }

    record LedgerPage(UUID titleId, PageResponse<LedgerEntryView> entries) {
    }

    /** @param releaseType TRANSFER ou RETURN; nulo no período atual */
    record OwnershipView(UUID creditorId, UUID portfolioId, Instant assignedAt, Instant releasedAt, String releaseType,
                         String releaseReason) {
    }
}
