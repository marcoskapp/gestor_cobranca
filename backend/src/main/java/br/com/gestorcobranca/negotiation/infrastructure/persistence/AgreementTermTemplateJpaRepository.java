package br.com.gestorcobranca.negotiation.infrastructure.persistence;

import br.com.gestorcobranca.negotiation.domain.model.term.AgreementTermTemplate;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementTermTemplateRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface AgreementTermTemplateJpaRepository extends JpaRepository<AgreementTermTemplate, UUID>,
        AgreementTermTemplateRepository {

    @Override
    @Query("select t from AgreementTermTemplate t where t.creditorId = :creditorId order by t.templateVersion desc")
    List<AgreementTermTemplate> findByCreditor(@Param("creditorId") UUID creditorId);

    @Override
    @Query("""
            select t from AgreementTermTemplate t
            where t.creditorId = :creditorId
              and t.status <> br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateStatus.DRAFT
            order by t.templateVersion desc
            """)
    List<AgreementTermTemplate> findEffectiveCandidates(@Param("creditorId") UUID creditorId);

    @Override
    @Query("select coalesce(max(t.templateVersion), 0) from AgreementTermTemplate t where t.creditorId = :creditorId")
    int maxVersion(@Param("creditorId") UUID creditorId);

    @Query("select t from AgreementTermTemplate t order by t.creditorId, t.templateVersion desc")
    List<AgreementTermTemplate> findAllOrdered();

    @Query("""
            select t from AgreementTermTemplate t where t.creditorId in :creditorIds
            order by t.creditorId, t.templateVersion desc
            """)
    List<AgreementTermTemplate> findByCreditorIdIn(@Param("creditorIds") Collection<UUID> creditorIds);

    @Override
    default List<AgreementTermTemplate> findByCreditors(Collection<UUID> creditorIds) {
        if (creditorIds == null) {
            return findAllOrdered();
        }
        return creditorIds.isEmpty() ? List.of() : findByCreditorIdIn(creditorIds);
    }
}
