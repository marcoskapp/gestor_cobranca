package br.com.gestorcobranca.creditorportal.application.port.out;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Cotas diárias por pessoa do credor ({@code creditorportal.usage_quota}, ADR 0017). O contador é atômico no banco e
 * vale entre instâncias: o teto fica na própria instrução, então duas chamadas no limite nunca passam as duas.
 * <p>
 * A espera pela linha da cota é curta ({@code lock_timeout} de
 * {@value br.com.gestorcobranca.shared.persistence.ShortLockWait#SECONDS} s, SEG-20261207-61, decisão 1930): quem
 * não consegue recebe {@link br.com.gestorcobranca.shared.domain.RetryLaterException} {@value #BUSY_CODE} (429 com
 * {@code Retry-After}) em vez de prender a conexão. O chamador abre uma transação curta só para a cota — nunca com a
 * leitura do dado nem com a gravação do log de acesso dentro.
 */
public interface UsageQuotas {

    String BUSY_CODE = "creditor_portal.busy";

    /**
     * Conta um uso no dia, se ainda houver vaga. Precisa de transação (a do chamador, curta e só da cota).
     *
     * @param quota hoje só {@code DEBTOR_NAME}
     * @return o total usado no dia já com este uso; vazio quando o teto já foi alcançado (nada é contado)
     * @throws br.com.gestorcobranca.shared.domain.RetryLaterException {@value #BUSY_CODE} quando a linha da cota fica
     *                                                                 presa além do {@code lock_timeout}
     */
    Optional<Integer> consume(UUID tenantId, UUID creditorUserId, String quota, LocalDate businessDay, int limit);

    /**
     * Devolve um uso contado no dia (o dado não chegou a ser mostrado: titular anonimizado ou leitura com falha). Nunca
     * deixa o contador negativo. Precisa de transação (a do chamador, curta e só da cota); mesma espera curta de
     * {@link #consume}.
     *
     * @return se havia uso para devolver
     */
    boolean refund(UUID tenantId, UUID creditorUserId, String quota, LocalDate businessDay);

    /** Apaga as linhas de dias anteriores a {@code before} da assessoria corrente; devolve quantas. */
    int purgeBefore(LocalDate before);
}
