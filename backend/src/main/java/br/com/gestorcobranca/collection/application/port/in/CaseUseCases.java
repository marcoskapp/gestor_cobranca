package br.com.gestorcobranca.collection.application.port.in;

import br.com.gestorcobranca.shared.paging.ChangePage;
import br.com.gestorcobranca.shared.paging.ChangeQuery;

import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Casos de cobrança (F06): consulta, ficha agregada e ciclo de vida manual. A abertura, a
 * atualização da posição e o encerramento automático acontecem pelos eventos do módulo debt
 * ({@code TitleStatusChanged}, {@code PortfolioLoaded}); ver {@code docs/tecnico/desenho/collection.md}.
 * <p>
 * Escopo: leitura exige o credor do caso no escopo (404 fora dele); comandos, o credor no escopo
 * (403). Mudanças de status são auditadas, registram evento de negócio e publicam
 * {@code CaseStatusChanged}.
 */
public interface CaseUseCases {

    CaseView get(UUID caseId);

    PageResponse<CaseView> search(CaseFilter filter, PageQuery page);

    /**
     * Sincronização incremental (API pública): casos do credor alterados na janela, em ordem de atualização e id,
     * paginados por cursor. Exige o credor no escopo (404 fora dele).
     */
    ChangePage<CaseView> changes(UUID creditorId, UUID portfolioId, ChangeQuery query);

    /** Casos (ativos e encerrados) do devedor nos credores do escopo, do mais recente ao mais antigo. */
    List<CaseView> listByDebtor(UUID debtorId);

    /**
     * Casos ativos em ordem de id, a partir do cursor (exclusivo; nulo = início), para varreduras em
     * lote de outros módulos (ex.: escoragem diária do scoring). Casos fora do escopo do ator são
     * omitidos, mas o cursor avança sobre eles.
     *
     * @param limit até 500 por página
     */
    ActiveCasePage listActiveAfter(UUID afterCaseId, int limit);

    /** Caso ativo do devedor na carteira, se houver (uso por negotiation, communication, telephony…). */
    Optional<CaseView> findActive(UUID debtorId, UUID portfolioId);

    /**
     * Situação da carteira para o autoatendimento do devedor (portal), reavaliada na hora: {@code LEGAL_ONLY} quando
     * a retenção jurídica é o único motivo de inelegibilidade (restrição de contato não conta: não impede negociar),
     * {@code OTHER} para qualquer outro motivo ou sem caso ativo, {@code NONE} sem motivo. Não expõe qual é o outro
     * motivo, a fase jurídica nem o caso (SEG-20261126-PA04).
     */
    SelfServiceHold selfServiceHold(UUID debtorId, UUID portfolioId);

    enum SelfServiceHold { NONE, LEGAL_ONLY, OTHER }

    /**
     * Ficha do caso: posição e elegibilidade, devedor (dados mascarados), títulos da carteira,
     * restrições de contato vigentes, contestações abertas, promessa pendente, tarefas em aberto,
     * últimas interações e demais casos do devedor no escopo.
     */
    CaseSheet sheet(UUID caseId);

    /** Suspende a cobrança do caso (pedido do credor, análise). Exige motivo. */
    CaseView suspend(UUID caseId, String reason);

    /** Retoma um caso suspenso (volta ao estágio anterior, ou a DISPUTED se houver contestação bloqueante). */
    CaseView resume(UUID caseId, String reason);

    /**
     * Retoma a cobrança suspensa a pedido do credor pelo portal (Portal 3, decisão 1935): {@code CASE_MANAGE}, motivo
     * codificado obrigatório ({@code CreditorSuspension.ReleaseReason}, sem {@code CREDITOR_SYSTEM}, que é da integração);
     * a marca sai, a elegibilidade é reavaliada, {@code CaseCreditorHoldChanged} é publicado e o credor é avisado no
     * pedido de origem. Caso sem a marca → 409.
     */
    CaseView releaseCreditorHold(UUID caseId, String releaseReason);

    /** Encaminha ao jurídico: o caso sai da operação regular até retornar. */
    CaseView sendToLegal(UUID caseId, String reason);

    CaseView returnFromLegal(UUID caseId, String reason);

    /** Encerramento manual (incobrável, falecimento…) mesmo com títulos em aberto. */
    CaseView close(UUID caseId, String reason);

    /** Ressincroniza a posição dos títulos, a elegibilidade e a fila do caso. */
    CaseView refresh(UUID caseId);

    /**
     * @param statuses       OPEN, IN_NEGOTIATION, PROMISE, AGREEMENT, DISPUTED, SUSPENDED, LEGAL, CLOSED
     * @param ownerType      ASSISTANT, QUEUE, USER ou NONE
     * @param assigneeUserId responsável; use {@code me} na API para o próprio usuário
     */
    record CaseFilter(UUID creditorId, UUID portfolioId, UUID debtorId, Set<String> statuses, UUID queueId,
                      UUID assigneeUserId, String ownerType, Boolean eligible) {
    }

    /**
     * @param eligibilityReasons motivos de inelegibilidade (RB02) persistidos na última avaliação
     * @param contactableChannels canais sem restrição para o devedor/credor (janela e limites são
     *                            verificados a cada contato pelo porteiro do compliance)
     * @param daysOverdue        atraso do título mais antigo em cobrança, hoje (fuso de operação)
     */
    record CaseView(UUID id, UUID debtorId, UUID creditorId, UUID portfolioId, String status, String resumeStatus,
                    String statusReason, Instant openedAt, Instant closedAt, String closeReason, BigDecimal openBalance,
                    BigDecimal eligibleBalance, int openTitles, int suspendedTitles, int disputedTitles,
                    LocalDate oldestDueDate, long daysOverdue, boolean eligible, List<String> eligibilityReasons,
                    List<String> contactableChannels, Instant eligibilityEvaluatedAt, UUID queueId, String ownerType,
                    UUID assigneeUserId, UUID assigneeTeamId, Instant assignedAt, Instant nextActionAt,
                    Instant lastInteractionAt, Instant lastEffectiveContactAt, int interactionCount,
                    int effectiveContactCount, Integer score, long version, Instant newContactUntil,
                    String debtorPersonType, CreditorHoldView creditorHold) {
    }

    /**
     * Suspensão pedida pela pessoa do credor no portal (Portal 3): desde quando, o motivo codificado e o pedido de origem
     * no creditorrequest (a tela busca o protocolo por ele).
     */
    record CreditorHoldView(Instant since, String reason, UUID requestId) {
    }

    /**
     * @param nextAfter cursor da próxima página (último id lido); nulo quando não há mais casos
     */
    record ActiveCasePage(List<CaseView> cases, UUID nextAfter) {
    }

    record CaseSheet(CaseView collectionCase, DebtorInfo debtor, List<TitleInfo> titles,
                     List<RestrictionInfo> activeRestrictions, List<DisputeUseCases.DisputeView> openDisputes,
                     PromiseUseCases.PromiseView pendingPromise, List<TaskUseCases.TaskView> openTasks,
                     List<InteractionUseCases.InteractionView> recentInteractions, List<CaseView> otherCases) {
    }

    /** Devedor com identificação e contatos sempre mascarados. */
    record DebtorInfo(UUID id, String name, String maskedDocument, String personType, String status,
                      List<ContactInfo> contacts) {
    }

    /** @param receipt recebimento por carga (selo "Novo"; contatos-recebidos.md §4), nulo se nunca veio de carga */
    record ContactInfo(UUID contactId, String type, String maskedValue, String label, boolean whatsapp, String status,
                       int priority, ContactReceiptInfo receipt) {
    }

    /** Mesmo formato de {@code DebtorContactUseCases.ContactReceiptView}: só tipo e datas, sem valor. */
    record ContactReceiptInfo(String novelty, Instant receivedAt, Instant noveltyUntil, Instant confirmedAt,
                              Instant firstAttemptAt) {
    }

    /** @param creditorPaidTotal parte do total pago recebida diretamente pelo credor (selo "Pago ao credor", H07) */
    record TitleInfo(UUID titleId, String externalId, Integer installmentNumber, LocalDate dueDate,
                     BigDecimal principalAmount, BigDecimal openBalance, String status, boolean disputeBlocked,
                     long daysOverdue, BigDecimal creditorPaidTotal) {
    }

    /** @param channel nulo = todos os canais; @param creditorId nulo = todos os credores */
    record RestrictionInfo(UUID id, String type, String channel, UUID creditorId, String contactMasked,
                           Instant startsAt, Instant endsAt) {
    }
}
