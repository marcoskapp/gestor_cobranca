package br.com.gestorcobranca.debt.application.port.out;

import java.util.UUID;

/**
 * Trava do estado guardado da qualificação por devedor, na transação de quem chama (SEG-20261207-30): dois recálculos
 * do mesmo devedor (verificação, insolvência, conferência) se enfileiram em vez de competir pela linha.
 */
public interface QualificationStateLock {

    void lock(UUID debtorId);
}
