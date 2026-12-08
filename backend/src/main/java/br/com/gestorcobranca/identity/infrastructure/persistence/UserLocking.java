package br.com.gestorcobranca.identity.infrastructure.persistence;

import br.com.gestorcobranca.identity.domain.model.User;

/** Fragmento do repositório de usuários com a releitura sob trava (Spring Data: implementação em {@code *Impl}). */
interface UserLocking {

    User lockAndRefresh(User user);
}
