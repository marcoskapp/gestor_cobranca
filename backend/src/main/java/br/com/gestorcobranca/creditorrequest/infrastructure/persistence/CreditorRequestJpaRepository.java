package br.com.gestorcobranca.creditorrequest.infrastructure.persistence;

import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.repository.CreditorRequestRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

interface CreditorRequestJpaRepository extends JpaRepository<CreditorRequest, UUID>, CreditorRequestRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CreditorRequest r where r.id = :id")
    Optional<CreditorRequest> findByIdForUpdate(UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from CreditorRequest r
             where r.contextType = :contextType and r.contextId = :contextId
               and r.status = br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Status.OPEN
            """)
    Optional<CreditorRequest> findOpenForUpdate(ContextType contextType, UUID contextId);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CreditorRequest r where r.debtorId = :debtorId order by r.id")
    java.util.List<CreditorRequest> findByDebtorIdForUpdate(UUID debtorId);

    @Override
    @Query("select r.contextId from CreditorRequest r where r.id = :id")
    Optional<UUID> findContextIdById(UUID id);
}
