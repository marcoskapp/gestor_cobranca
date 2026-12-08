package br.com.gestorcobranca.identity.domain.repository;

import br.com.gestorcobranca.identity.domain.model.User;
import br.com.gestorcobranca.identity.domain.model.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface UserRepository {

    User save(User user);

    Optional<User> findById(UUID id);

    /** Recarrega o usuário já lido travando a linha (acerto da nova verificação do MFA, para gravar o passo usado). */
    User lockAndRefresh(User user);

    /** Leitura com lock pessimista: serializa tentativas de login concorrentes da mesma conta. */
    Optional<User> findByEmailForUpdate(String email);

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    List<User> findAllByIdIn(Collection<UUID> ids);

    long countActiveWithRole(UUID roleId);

    /** Usuários com o perfil, em qualquer situação (inclusive pendentes de ativação e desativados). */
    long countWithRole(UUID roleId);

    /** Usuários com o perfil e na situação informada, do mais antigo ao mais recente. */
    List<User> findWithRoleAndStatus(UUID roleId, UserStatus status);

    List<User> findActiveByRoleIds(Collection<UUID> roleIds);

    /** Usuários nas situações informadas. */
    List<User> findByStatusIn(Collection<UserStatus> statuses);

    /** Usuários com algum dos perfis e numa das situações informadas. */
    List<User> findByRoleIdsAndStatusIn(Collection<UUID> roleIds, Collection<UserStatus> statuses);

    /**
     * @param withinCreditors nulo = sem restrição; senão só usuários sem "todos os credores" e cujos
     *                        credores estão todos neste conjunto
     */
    Page<User> search(String text, UserStatus status, UUID roleId, UUID businessUnitId, Set<UUID> withinCreditors,
                      Pageable pageable);
}
