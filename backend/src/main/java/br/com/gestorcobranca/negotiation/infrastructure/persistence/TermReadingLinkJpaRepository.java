package br.com.gestorcobranca.negotiation.infrastructure.persistence;

import br.com.gestorcobranca.negotiation.domain.model.term.TermReadingLink;
import br.com.gestorcobranca.negotiation.domain.repository.TermReadingLinkRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface TermReadingLinkJpaRepository extends JpaRepository<TermReadingLink, UUID>, TermReadingLinkRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from TermReadingLink l where l.id = :id")
    Optional<TermReadingLink> findForOpening(@Param("id") UUID id);

    @Override
    @Query("select l from TermReadingLink l where l.proposalId = :proposalId order by l.createdAt desc")
    List<TermReadingLink> findByProposal(@Param("proposalId") UUID proposalId);

    @Override
    @Query("select l from TermReadingLink l where l.debtorId = :debtorId")
    List<TermReadingLink> findByDebtor(@Param("debtorId") UUID debtorId);

    @Override
    Optional<TermReadingLink> findByMessageId(UUID messageId);

    @Override
    @Query("""
            select l from TermReadingLink l
            where l.fileKey is not null and (l.expiresAt < :before or l.revokedAt is not null)
            """)
    List<TermReadingLink> findFileExpired(@Param("before") Instant before);
}
