package br.com.gestorcobranca.identity.domain.repository;

import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSite;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorPortalSiteSlug;

import java.util.Optional;
import java.util.UUID;

/** Marca própria do credor no portal do credor e o histórico de endereços (sempre no tenant corrente, sob RLS). */
public interface CreditorPortalSiteRepository {

    Optional<CreditorPortalSite> findByCreditor(UUID creditorId);

    /** Endereço atual de um credor da assessoria corrente (nunca o aposentado). */
    Optional<CreditorPortalSite> findBySlug(String slug);

    /** Grava já sincronizando com o banco: o único por endereço vira 409 na mesma requisição. */
    CreditorPortalSite saveAndFlush(CreditorPortalSite site);

    Optional<CreditorPortalSiteSlug> findSlug(String slug);

    CreditorPortalSiteSlug saveAndFlushSlug(CreditorPortalSiteSlug slug);
}
