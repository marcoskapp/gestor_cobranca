package br.com.gestorcobranca.debt.application.port.out;

import br.com.gestorcobranca.shared.pendingwork.PendingWorkCount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Leitura dos alertas da Receita abertos com o escopo por credor no SQL (SEG-20261204-51): o devedor tem título num
 * credor do escopo ou é coobrigado vigente de um; {@code creditorScope} nulo = todos os credores. Ficam de fora os de
 * devedor sem título em cobrança e os de insolvência já no marcador. Só ids, enums, datas e a razão social.
 */
public interface CompanyRegistryAlertQueries {

    record AlertRow(UUID id, UUID debtorId, String debtorName, String kind, String situation, LocalDate situationDate,
                    boolean branchOnly, LocalDate sourceSnapshot, Instant openedAt) {
    }

    record AlertRows(List<AlertRow> rows, long total) {
    }

    AlertRows open(Set<UUID> creditorScope, int offset, int limit);

    /** Contagem para "Minhas pendências"; {@code singleId} = o devedor do único alerta. */
    PendingWorkCount pending(Set<UUID> creditorScope);
}
