package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyQualificationState;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Estado guardado da qualificação (RLS por assessoria; F2.3c-1, ADR 0021). */
public interface CompanyQualificationStateRepository {

    CompanyQualificationState save(CompanyQualificationState state);

    Optional<CompanyQualificationState> findByDebtorId(UUID debtorId);

    List<CompanyQualificationState> findByDebtorIdIn(Collection<UUID> debtorIds);

    /**
     * Devedores a reconferir (até {@code limit}, por id depois de {@code afterId}): estado calculado com outro mês ativo,
     * com automática de carga descartada ou apagada pela retenção, com outra versão da regra, antes do registro da base
     * legal vigente (estado congelado enquanto ela estava retirada) ou com a insolvência diferente da raiz atual (raiz
     * atribuída depois, unidade anonimizada), e devedores PJ com verificação ou marcador de insolvência ainda
     * sem estado (preenchimento inicial). Parte da tabela do estado, das verificações e dos processos ativos, nunca do
     * cadastro inteiro. {@code discardedLoads} nunca vazio (use um id nulo).
     */
    List<UUID> findStale(LocalDate activeSnapshot, Collection<UUID> discardedLoads, short calculatorVersion,
                         Instant legalBasisSince, UUID afterId, int limit);

    /** Anonimização. @return linhas apagadas */
    long deleteByDebtorId(UUID debtorId);
}
