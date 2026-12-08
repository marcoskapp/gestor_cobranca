package br.com.gestorcobranca.creditorportal.application.port.in;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleListItem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020): a partir de um título do credor (a âncora), o devedor visto só pelos
 * títulos deste credor — cabeçalho com documento mascarado, quatro indicadores, os títulos e a linha do tempo montada na
 * leitura a partir das portas {@code :: creditor} dos donos. Só o ator {@code CREDITOR} com
 * {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}. O devedor interno nunca sai do servidor; título de outro credor, inexistente ou
 * de titular com dados eliminados → o mesmo 404.
 * <p>
 * Cada abertura ({@link #open}) gasta uma vaga da cota diária da pessoa e uma da cota diária do credor (atômicas no
 * banco; 429 com {@code Retry-After} até a meia-noite), registra {@code SENSITIVE_DATA_VIEWED} e devolve um passe da
 * abertura ({@code viewToken}, da pessoa, do título e do dia): as páginas seguintes dos títulos e a linha do tempo só
 * respondem com ele — sem ele não há como ler o devedor sem gastar a cota.
 */
public interface CreditorDebtorAnalysisUseCases {

    /** Tipos de item da linha do tempo (filtro "tipos"). */
    Set<String> TYPES = Set.of("TITLES", "ATTENDANCE", "AGREEMENTS", "PAYMENTS", "DISPUTES", "REQUESTS", "LEGAL");
    /** Períodos: últimos 12 meses (padrão), tudo ou personalizado ({@code from}/{@code to}). */
    Set<String> PERIODS = Set.of("LAST_12_MONTHS", "ALL", "CUSTOM");
    /** Itens por página da linha do tempo. */
    int TIMELINE_PAGE = 30;

    /** Abre a ficha: cota, registro, cabeçalho, indicadores, a primeira página de títulos e o passe da abertura. */
    DebtorAnalysis open(UUID titleId);

    /** Página seguinte dos títulos do devedor no credor (com o passe da abertura; sem gastar a cota). */
    DebtorTitlePage titles(UUID titleId, String viewToken, String cursor);

    /** Uma página da linha do tempo (com o passe da abertura; sem gastar a cota). */
    DebtorTimeline timeline(UUID titleId, String viewToken, TimelineFilter filter, String cursor);

    /**
     * @param anchorTitleId     o título de onde a ficha foi aberta
     * @param documentMasked    documento mascarado do devedor
     * @param company           pessoa jurídica
     * @param canShowDebtorName a pessoa tem {@code CREDITOR_DEBTOR_NAME_VIEW} ("Mostrar nome" pelo título âncora)
     * @param visibleUntil      com todos os títulos devolvidos ao credor, o dia da última devolução (os fatos param
     *                          aí); senão nulo
     * @param unavailable       partes fora do ar nesta resposta (ATTENDANCE, AGREEMENTS, CASES)
     * @param viewToken         passe da abertura para as páginas seguintes (vale até a meia-noite)
     * @param anchorReference   referência do título âncora (trilha da tela e "Enviar instrução"; decisão 2019)
     * @param anchorReferenceMasked referência do âncora mascarada (número com dado pessoal)
     */
    record DebtorAnalysis(UUID anchorTitleId, String documentMasked, boolean company, boolean canShowDebtorName,
                          Indicators indicators, DebtorTitlePage titles, LocalDate visibleUntil,
                          List<String> unavailable, String viewToken, String anchorReference,
                          boolean anchorReferenceMasked) {
    }

    /**
     * @param openBalance       saldo em aberto dos títulos em aberto ou suspensos neste credor
     * @param titlesInCollection títulos em aberto ("3 de 5")
     * @param titlesTotal       títulos do devedor neste credor
     * @param activeAgreement   acordo em vigor mais recente; nulo sem acordo em vigor ou com a fonte fora do ar
     * @param lastAttendedOn    dia do último atendimento; nulo sem atendimento ou com a fonte fora do ar
     */
    record Indicators(BigDecimal openBalance, int titlesInCollection, int titlesTotal, ActiveAgreement activeAgreement,
                      LocalDate lastAttendedOn) {
    }

    /** @param titleId um título do acordo, para o link à ficha do título */
    record ActiveAgreement(int installmentCount, int paidCount, UUID titleId) {
    }

    /** @param unavailable fontes da situação fora do ar (CASES, AGREEMENTS): situação {@code UNAVAILABLE} */
    record DebtorTitlePage(List<TitleListItem> items, String nextCursor, List<String> unavailable) {
    }

    /**
     * @param types       tipos de item (vazio ou nulo = todos)
     * @param period      LAST_12_MONTHS (padrão), ALL ou CUSTOM
     * @param from        início (só em CUSTOM)
     * @param to          fim (só em CUSTOM; nulo = hoje)
     * @param portfolioId só itens desta carteira do credor (nulo = todas)
     */
    record TimelineFilter(Set<String> types, String period, LocalDate from, LocalDate to, UUID portfolioId) {
    }

    /**
     * @param nextCursor  posição da próxima página; nulo sem mais itens <b>ou</b> com fonte fora do ar (a tela oferece
     *                    "Tentar novamente" com o mesmo cursor, nunca "Carregar mais")
     * @param unavailable tipos fora do ar nesta página (TITLES, ATTENDANCE, DISPUTES, AGREEMENTS, PAYMENTS, REQUESTS,
     *                    LEGAL)
     * @param from        primeiro dia considerado (nulo em "tudo")
     * @param until       último dia considerado
     */
    record DebtorTimeline(List<TimelineItem> items, String nextCursor, List<String> unavailable, LocalDate from,
                          LocalDate until) {
    }

    /**
     * Item da linha do tempo, em lista branca (nunca texto livre, canal, hora, operador, motivo, valor pago de parcela,
     * número de processo, escritório ou dado de outro credor).
     *
     * @param type              TITLES, ATTENDANCE, DISPUTES, AGREEMENTS, PAYMENTS, REQUESTS ou LEGAL
     * @param kind              código do fato (a tela traduz)
     * @param titleId           título do fato (link à ficha do título); nulo nos atendimentos e nos pagamentos
     * @param reference         referência de exibição do título (nula se indisponível)
     * @param amount            valor (total do acordo na formalização; valor do pagamento)
     * @param installmentNumber parcela paga do acordo
     * @param installmentCount  parcelas do acordo
     * @param detail            código complementar: a origem da suspensão do título (CREDITOR_IMPORT_PAID,
     *                          CREDITOR_IMPORT_CANCELLED, CREDITOR, AGENCY), quem recebeu o pagamento (AGENCY ou
     *                          CREDITOR) ou a situação do informe (IN_REVIEW, CONFIRMED, REJECTED, REVERSED)
     * @param requestId         pedido (link "Meus pedidos")
     * @param protocol          protocolo do pedido
     * @param theme             tema do pedido
     * @param situation         situação do pedido para o credor
     * @param disputeId         contestação com pedido ao credor (link à ficha da contestação)
     * @param byYou             a própria pessoa enviou o pedido
     */
    record TimelineItem(LocalDate occurredOn, String type, String kind, UUID titleId, String reference,
                        boolean referenceMasked, BigDecimal amount, Integer installmentNumber, Integer installmentCount,
                        String detail, UUID requestId, String protocol, String theme, String situation, UUID disputeId,
                        boolean byYou) {
    }
}
