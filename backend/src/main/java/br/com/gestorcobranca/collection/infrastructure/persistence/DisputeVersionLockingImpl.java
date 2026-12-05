package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.collection.domain.model.Dispute;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

class DisputeVersionLockingImpl implements DisputeVersionLocking {

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * {@code lock} na entidade gerenciada (a consulta com o modo de trava não o aplica a uma entidade que já está no
     * contexto de persistência): a versão sobe no commit, conferindo a lida.
     */
    @Override
    public void forceVersionIncrement(Dispute dispute) {
        entityManager.lock(dispute, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
    }
}
