package br.com.gestorcobranca.negotiation.domain.repository;

import br.com.gestorcobranca.negotiation.domain.model.term.AgreementTermTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Versões do modelo do termo de acordo por credor. */
public interface AgreementTermTemplateRepository {

    AgreementTermTemplate save(AgreementTermTemplate template);

    Optional<AgreementTermTemplate> findById(UUID id);

    void delete(AgreementTermTemplate template);

    /** Versões do credor, da mais recente para a mais antiga. */
    List<AgreementTermTemplate> findByCreditor(UUID creditorId);

    /** Versões publicadas ou aposentadas do credor (candidatas a vigência), da mais recente para a mais antiga. */
    List<AgreementTermTemplate> findEffectiveCandidates(UUID creditorId);

    int maxVersion(UUID creditorId);

    /** Versões dos credores informados (nulo = todos), para o resumo por credor. */
    List<AgreementTermTemplate> findByCreditors(Collection<UUID> creditorIds);
}
