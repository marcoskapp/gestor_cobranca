package br.com.gestorcobranca.settlement.application.port.in.creditor;

import br.com.gestorcobranca.shared.paging.PageQuery;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Prestação de contas vista e respondida pela pessoa do credor no portal do credor (ADR 0011, fatia 4). Só o ator
 * {@code CREDITOR}, com o credor vindo do ator (nunca do cliente); só demonstrativos já enviados ({@code SENT},
 * {@code ACKNOWLEDGED}, {@code CONTESTED}) — rascunho, cálculo e aprovação nunca aparecem; nenhum identificador de
 * pessoa da assessoria nem a memória de cálculo interna.
 */
public interface CreditorSettlementUseCases {

    /** Demonstrativos enviados ao credor, do mais recente ao mais antigo ({@code CREDITOR_PORTAL_OVERVIEW}). */
    List<CreditorStatementSummary> statements();

    CreditorStatementDetail statement(UUID statementId);

    /** Posição do período em aberto (estimativa, sujeita ao fechamento). */
    CreditorOpenPeriod openPeriod();

    /**
     * Demonstrativos enviados que aguardam o aceite ou a contestação do credor ({@code SENT}), pelo prazo — o mesmo
     * filtro da situação "Aguardando sua resposta" da lista ({@code CREDITOR_PORTAL_OVERVIEW}).
     */
    List<CreditorStatementSummary> awaitingResponse();

    /** Arquivo do demonstrativo (CSV, XLSX ou PDF), com registro do download. */
    CreditorFileContent download(UUID statementId, UUID fileId);

    /**
     * O que entrou no demonstrativo, por movimento × título ({@code CREDITOR_PORTAL_OVERVIEW}): pagamentos, estornos,
     * descontos e estornos de desconto, com componentes, acordo de origem, comissão e situação. Só demonstrativo enviado
     * do credor do ator (404 + {@code SCOPE_DENIED} fora dele, RS-125).
     *
     * @param kind  PAYMENT, REVERSAL, DISCOUNT ou DISCOUNT_REVERSAL; nulo = todos
     * @param focus movimento a mostrar: devolve a página que o contém (no filtro informado); movimento de fora deste
     *              demonstrativo é ignorado, sem revelar nada; nulo = a página pedida
     */
    CreditorMovementPage statementMovements(UUID statementId, String kind, UUID focus, PageQuery page);

    /**
     * Arquivo de baixas do período (layout v1, {@code CREDITOR_RECONCILIATION_EXPORT}): movimentos disponibilizados de
     * {@code from} a {@code to} (no máximo 366 dias), gerado sob demanda e não guardado, com {@code DATA_EXPORTED}.
     * Acima do teto de linhas ou bytes → 422 {@code reconciliation.too_large}.
     */
    CreditorReconciliationFile reconciliationFile(LocalDate from, LocalDate to);

    /**
     * Movimentos do título no credor do ator (Portal 2, ficha do título; {@code CREDITOR_PORTAL_OVERVIEW}): pagamentos,
     * estornos, descontos e estornos de desconto, do mais recente ao mais antigo (até {@value #TITLE_MOVEMENTS_LIMIT}).
     * Título de outro credor → lista vazia (o filtro é pelo credor da linha). O movimento e o demonstrativo só vêm
     * identificados quando o demonstrativo já foi enviado ao credor (SENT, ACKNOWLEDGED, CONTESTED) — o link leva à
     * ficha do demonstrativo, que só existe para o credor nesse caso.
     */
    List<CreditorTitleMovement> titleMovements(UUID titleId);

    int TITLE_MOVEMENTS_LIMIT = 100;

    /**
     * Confere, sem efeito, que a pessoa pode responder a este demonstrativo (tipo do ator, {@code CREDITOR_STATEMENT_RESPOND}
     * e demonstrativo visível) — chamado antes da nova verificação do MFA, para quem não responde nunca gastar código.
     */
    void requireCanRespond(UUID statementId);

    /**
     * Aceite pela pessoa do credor ({@code CREDITOR_STATEMENT_RESPOND}): exige a nova verificação do MFA já feita na
     * mesma transação (comprovante de uso único, {@code stepUpProof} — SEG-F07) e os SHA-256 dos arquivos que ela viu — se mudaram, 409. Grava o termo.
     */
    CreditorStatementDetail acknowledge(UUID statementId, CreditorResponseCommand command);

    /** Contestação pela pessoa do credor: motivo obrigatório; nunca altera valores (a correção é por ajuste). */
    CreditorStatementDetail contest(UUID statementId, CreditorResponseCommand command);

    /**
     * @param note          observação do aceite ou motivo da contestação
     * @param fileSha256    hashes dos arquivos mostrados à pessoa (obrigatórios no aceite quando há arquivos)
     * @param clientIp      IP da requisição (já validado pelo filtro de proxies confiáveis)
     * @param stepUpProof   comprovante da nova verificação do MFA nesta transação (obrigatório no aceite; nulo na
     *                      contestação), conferido em {@link br.com.gestorcobranca.shared.security.StepUpProofs}
     */
    record CreditorResponseCommand(String note, List<String> fileSha256, String clientIp, String stepUpProof) {
    }

    /**
     * @param direction       {@code AGENCY_TO_CREDITOR} (a assessoria repassa), {@code CREDITOR_TO_AGENCY} (o credor
     *                        paga) ou {@code NONE}
     * @param responseDueOn   prazo para o credor aceitar ou contestar (só lembrete)
     * @param responseOverdue aguarda a resposta ({@code SENT}) e o prazo já passou
     * @param transferred     já repassado (ou recebido) do líquido
     * @param outstanding     quanto falta repassar (ou receber)
     */
    record CreditorStatementSummary(UUID id, int sequenceNumber, LocalDate periodStart, LocalDate periodEnd, String status,
                                    BigDecimal recovered, BigDecimal netTransfer, String direction, Instant sentAt,
                                    Instant respondedAt, LocalDate responseDueOn, boolean responseOverdue,
                                    BigDecimal transferred, BigDecimal outstanding) {
    }

    record CreditorTotals(BigDecimal receivedByAgency, BigDecimal receivedByCreditor, BigDecimal reversed,
                          BigDecimal recovered, BigDecimal agencyHonorarium, BigDecimal commission, BigDecimal fixedFees,
                          BigDecimal expenses, BigDecimal adjustments, BigDecimal netTransfer) {
    }

    record CreditorStatementFile(UUID id, String format, String fileName, long size, String sha256, Instant createdAt) {
    }

    /**
     * @param respondedInPortal a resposta foi da própria pessoa do credor (e não registrada pela assessoria)
     */
    record CreditorStatementDetail(CreditorStatementSummary summary, CreditorTotals totals,
                                   List<CreditorStatementFile> files, BigDecimal transferred, BigDecimal outstanding,
                                   String responseNote, boolean respondedInPortal) {
    }

    record CreditorFileContent(String fileName, String contentType, long size, String sha256, InputStream content) {
    }

    /**
     * @param rows          linhas de movimento do arquivo (sem o cabeçalho e os totais)
     * @param layoutVersion versão do layout do arquivo (fonte única do cabeçalho {@code X-Layout-Version})
     */
    record CreditorReconciliationFile(String fileName, String contentType, long size, String sha256, int rows,
                                      int layoutVersion, InputStream content) {
    }

    /**
     * Página de movimentos do demonstrativo e os totais por tipo do demonstrativo inteiro (independentes do filtro e da
     * página): pagamentos + estornos = recuperado.
     *
     * @param focusId o movimento pedido em {@code focus}, quando está nesta página (nulo se ignorado)
     */
    record CreditorMovementPage(List<CreditorMovement> content, int page, int size, long totalElements,
                                int totalPages, CreditorMovementTotals totals, UUID focusId) {
    }

    record CreditorMovementTotals(BigDecimal payments, BigDecimal reversals, BigDecimal discounts,
                                  BigDecimal discountReversals) {
    }

    /** Valores por componente (todos presentes; a soma é o total da linha). */
    record CreditorComponents(BigDecimal principal, BigDecimal interest, BigDecimal fine, BigDecimal fees,
                              BigDecimal honorarium) {
    }

    /**
     * Movimento × título do demonstrativo (lista branca, RS-131): sem nome, documento, contato, pagador, texto livre,
     * negociador, alçada, score ou retenção.
     *
     * @param id                       id do movimento (o mesmo {@code id_movimento} do arquivo de baixas)
     * @param kind                     PAYMENT, REVERSAL, DISCOUNT ou DISCOUNT_REVERSAL
     * @param reversesId               movimento estornado (estornos)
     * @param reversedStatementId      demonstrativo (enviado) em que o movimento estornado foi prestado
     * @param titleId                  título do credor (link para a ficha do título, Portal 2)
     * @param titleReference           identificação do título no credor (mascarada com o titular anonimizado)
     * @param referenceMasked          o titular foi anonimizado ("dados do titular eliminados")
     * @param components               nulo quando o pagamento não tem a divisão por componente
     * @param agencyHonorarium         parte dos honorários do recebimento que fica com a assessoria (rateada)
     * @param creditorHonorarium       parte dos honorários do recebimento repassada ao credor (rateada)
     * @param commission               comissão rateada entre os títulos do recebimento
     * @param commissionRate           percentual da comissão
     * @param commissionRule           código da regra de comissão aplicada
     * @param transferEffect           efeito no repasse (rateado); nulo em desconto
     * @param titleStatusAfter         situação do título depois do pagamento (avulso)
     * @param agreementStatusAfter     situação do acordo depois do pagamento (acordo)
     * @param currentTitleStatus       situação atual do título
     */
    record CreditorMovement(UUID id, String kind, UUID reversesId, UUID reversedStatementId,
                            Integer reversedStatementSequence, LocalDate occurredOn, LocalDate paidOn, UUID titleId,
                            String titleReference, boolean referenceMasked, String contractReference, UUID agreementId,
                            BigDecimal agreementAmount, Integer agreementInstallmentCount,
                            List<Integer> installmentNumbers, String method, String receivedBy,
                            CreditorComponents components, BigDecimal total, BigDecimal agencyHonorarium,
                            BigDecimal creditorHonorarium, BigDecimal commission, BigDecimal commissionRate,
                            String commissionRule, BigDecimal fixedFee, BigDecimal transferEffect,
                            String titleStatusAfter, String agreementStatusAfter, String currentTitleStatus) {
    }

    /**
     * Movimento do título na ficha do título (lista branca: sem componentes, comissão, regra ou repasse).
     *
     * @param movementId        id do movimento, só com o demonstrativo enviado (senão nulo)
     * @param kind              PAYMENT, REVERSAL, DISCOUNT ou DISCOUNT_REVERSAL
     * @param amount            valor da linha (negativo nos estornos)
     * @param receivedBy        quem recebeu (AGENCY ou CREDITOR)
     * @param statementId       demonstrativo enviado em que o movimento entrou (nulo antes do envio)
     * @param statementSequence número desse demonstrativo
     */
    record CreditorTitleMovement(UUID movementId, String kind, LocalDate occurredOn, LocalDate paidOn,
                                 BigDecimal amount, String receivedBy, UUID statementId, Integer statementSequence) {
    }

    /**
     * @param daily         recuperado e líquido acumulados por dia do período em aberto (dia 1 = início)
     * @param previousDaily o mesmo do período anterior (último demonstrativo fechado), para comparar no mesmo dia
     */
    record CreditorOpenPeriod(LocalDate periodStart, LocalDate asOf, LocalDate expectedPeriodEnd, BigDecimal recovered,
                              BigDecimal netTransfer, String direction, Instant calculatedAt,
                              List<CreditorDailyPoint> daily, List<CreditorDailyPoint> previousDaily) {
    }

    /** Valores acumulados até o fim do dia {@code day} do período. */
    record CreditorDailyPoint(int day, LocalDate date, BigDecimal recovered, BigDecimal netTransfer) {
    }
}
