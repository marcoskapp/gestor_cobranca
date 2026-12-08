package br.com.gestorcobranca.collection.application.port.out;

import java.util.UUID;

/**
 * Exclusão mútua por (tenant, devedor) dentro da transação corrente: serializa as alterações dos
 * casos do devedor feitas por consumidores de eventos (consumidos em paralelo) e por comandos de
 * usuários, para que dois eventos de títulos não abram o mesmo caso duas vezes e para que um
 * consumo e um comando simultâneos não colidam no lock otimista. Deve ser obtido <b>antes</b> de
 * carregar o caso. Liberado ao fim da transação.
 */
public interface DebtorCaseLock {

    void lock(UUID tenantId, UUID debtorId);

    /**
     * O mesmo lock com espera curta ({@code ShortLockWait}, decisão 1959): para comandos de quem está fora da operação
     * (a pessoa do credor no portal), que não seguram a conexão atrás de um lote longo do devedor.
     *
     * @throws br.com.gestorcobranca.shared.domain.RetryLaterException espera esgotada (429 {@code case.busy})
     */
    void lockShortWait(UUID tenantId, UUID debtorId);
}
