package br.com.gestorcobranca.debt.application.port.in.creditor;

import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorTitleQueries.CreditorTitle;
import br.com.gestorcobranca.shared.paging.TimelineQuery;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * O devedor de um título visto pelo credor na ficha "Devedor" do portal do credor (ADR 0020). Só o ator
 * {@code CREDITOR} com {@code CREDITOR_DEBTOR_ANALYSIS_VIEW}; cada método na própria transação somente leitura com o
 * tempo limite das fontes do portal. O credor vem sempre do ator e <b>todo</b> fato sai só de títulos com
 * {@code creditor_id} = credor do ator, filtrados no SQL do dono — nada do mesmo devedor em outro credor, nem fato só do
 * devedor (contatos, verificações, alertas, insolvência, representantes, observações).
 * <p>
 * O devedor interno ({@link DebtorAnchor#debtorId()}) só circula entre as portas {@code :: creditor} e o
 * {@code creditorportal}: nunca vai para a resposta HTTP ({@code ArchitectureTest}).
 */
public interface CreditorDebtorQueries {

    /** Títulos por página da ficha. */
    int TITLES_PAGE_SIZE = 50;
    /** Teto de títulos devolvidos por {@link #titleIdsIn} (filtro de carteira das fontes sem carteira). */
    int MAX_TITLE_IDS = 500;
    /** Teto de títulos por {@link #references}. */
    int MAX_REFERENCES = 100;

    /**
     * Âncora: o devedor do título do credor do ator. De outro credor → vazio com {@code SCOPE_DENIED}; inexistente →
     * vazio. Titular com dados eliminados → {@code anonymized} (o chamador responde como inexistente). Sem registro no
     * log de acesso (o chamador registra a abertura depois de conferir a cota).
     */
    Optional<DebtorAnchor> anchor(UUID titleId);

    /**
     * Títulos do devedor no credor do ator, por vencimento e id, {@value #TITLES_PAGE_SIZE} por página, com os totais do devedor
     * no credor (só os títulos deste credor).
     *
     * @param cursor posição devolvida pela página anterior (nulo na primeira)
     */
    DebtorTitles titles(UUID debtorId, String cursor);

    /**
     * Fatos dos títulos do devedor no credor do ator: recebido, suspenso (pela carga ou pela assessoria; a suspensão
     * pedida no portal fica com o pedido), retomado a pedido, quitado, cancelado e devolvido — pelo estado gravado no
     * título (sem o texto do motivo). Ordem e posição de {@link TimelineQuery}.
     */
    List<TitleEvent> timeline(UUID debtorId, TimelineQuery query);

    /** Referência de exibição dos títulos do devedor no credor (os demais ficam de fora do mapa). */
    Map<UUID, TitleRef> references(UUID debtorId, Set<UUID> titleIds);

    /** Títulos do devedor numa carteira do credor (até {@value #MAX_TITLE_IDS}); carteira de outro credor → vazio. */
    Set<UUID> titleIdsIn(UUID debtorId, UUID portfolioId);

    /**
     * @param debtorId       devedor interno (só entre as portas do credor)
     * @param anonymized     titular com dados eliminados
     * @param company        pessoa jurídica
     * @param documentMasked documento mascarado; nulo com os dados eliminados
     * @param visibleUntil   com todos os títulos do devedor no credor devolvidos, o dia da última devolução (os fatos
     *                       param aí); senão nulo
     * @param reference      referência do título âncora como na consulta de títulos (trilha e "Enviar instrução")
     * @param referenceMasked referência mascarada (número com dado pessoal)
     */
    record DebtorAnchor(UUID debtorId, boolean anonymized, boolean company, String documentMasked,
                        LocalDate visibleUntil, String reference, boolean referenceMasked) {

        @Override
        public String toString() {
            return "DebtorAnchor[anonymized=" + anonymized + "]";
        }
    }

    /**
     * @param total         títulos do devedor no credor (só na primeira página; nas seguintes, zero)
     * @param inCollection  títulos em aberto (situação OPEN; só na primeira página)
     * @param openBalance   saldo em aberto dos títulos em aberto ou suspensos (só na primeira página)
     */
    record DebtorTitles(List<CreditorTitle> items, String nextCursor, int total, int inCollection,
                        BigDecimal openBalance) {
    }

    /** @param masked referência mascarada (número com dado pessoal ou titular eliminado) */
    record TitleRef(String reference, boolean masked) {
    }

    /**
     * @param kind       TITLE_RECEIVED, TITLE_SUSPENDED, TITLE_RELEASED, TITLE_SETTLED, TITLE_CANCELLED ou TITLE_RETURNED
     * @param kindRank   ordem do tipo no dia (faixa 100 do debt)
     * @param suspension só em TITLE_SUSPENDED: CREDITOR_IMPORT_PAID, CREDITOR_IMPORT_CANCELLED, CREDITOR ou AGENCY
     */
    record TitleEvent(LocalDate occurredOn, int kindRank, UUID itemId, String kind, UUID titleId, String reference,
                      boolean masked, String suspension) {
    }

    /** Tipos e ordem no dia (faixa 100: só o debt). */
    enum Kind {
        TITLE_RECEIVED(110), TITLE_SUSPENDED(120), TITLE_RELEASED(125), TITLE_SETTLED(130), TITLE_CANCELLED(140),
        TITLE_RETURNED(150);

        private final int rank;

        Kind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }
}
