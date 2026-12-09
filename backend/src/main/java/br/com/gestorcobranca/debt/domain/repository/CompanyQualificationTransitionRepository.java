package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyQualificationTransition;

import java.util.List;
import java.util.UUID;

/** Histórico das mudanças do estado guardado da qualificação (RLS por assessoria; decisão 2050). */
public interface CompanyQualificationTransitionRepository {

    CompanyQualificationTransition save(CompanyQualificationTransition transition);

    /** Do mais antigo ao mais recente. */
    List<CompanyQualificationTransition> findByDebtorIdOrderByChangedAtAscCreatedAtAsc(UUID debtorId);

    /** Anonimização. @return linhas apagadas */
    long deleteByDebtorId(UUID debtorId);
}
