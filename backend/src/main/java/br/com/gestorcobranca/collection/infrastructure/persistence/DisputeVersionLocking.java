package br.com.gestorcobranca.collection.infrastructure.persistence;

import br.com.gestorcobranca.collection.domain.model.Dispute;

/** Fragmento do {@link DisputeJpaRepository}: incremento de versão de uma contestação já carregada. */
interface DisputeVersionLocking {

    void forceVersionIncrement(Dispute dispute);

    void lockForShare(Dispute dispute);
}
