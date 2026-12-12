package br.com.gestorcobranca.debt.infrastructure.persistence;

import br.com.gestorcobranca.debt.domain.model.CompanyQualificationState;
import br.com.gestorcobranca.debt.domain.repository.CompanyQualificationStateRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CompanyQualificationStateJpaRepository extends Repository<CompanyQualificationState, UUID>,
        CompanyQualificationStateRepository {

    @Override
    CompanyQualificationState save(CompanyQualificationState state);

    @Override
    Optional<CompanyQualificationState> findByDebtorId(UUID debtorId);

    @Override
    List<CompanyQualificationState> findByDebtorIdIn(Collection<UUID> debtorIds);

    @Override
    @Query(nativeQuery = true, value = """
            with active_units as (
                    select ip.debtor_id from debt.insolvency_proceeding ip where ip.status = 'ACTIVE'),
                 active_roots as (
                    select distinct u.document_root_hash from debt.debtor u
                      join active_units a on a.debtor_id = u.id
                     where u.document_root_hash is not null)
            select c.id from (
                select s.debtor_id as id from debt.company_qualification_state s
                  join debt.debtor sd on sd.id = s.debtor_id
                 where (cast(:afterId as uuid) is null or s.debtor_id > cast(:afterId as uuid))
                   and (s.registry_snapshot is distinct from cast(:activeSnapshot as date)
                        or s.registry_load_id in (:discardedLoads)
                        or s.calculator_version <> :calculatorVersion
                        or s.computed_at < :legalBasisSince
                        -- composição da raiz mudou (raiz atribuída depois, unidade anonimizada)
                        or s.insolvency_active <> (sd.id in (select debtor_id from active_units)
                             or coalesce(sd.document_root_hash in (select document_root_hash from active_roots),
                                         false))
                        -- automática usada apagada pela retenção das repetidas
                        or (s.registry_load_id is not null
                            and not exists (select 1 from debt.company_verification v
                                             where v.debtor_id = s.debtor_id and v.origin = 'AUTOMATIC'
                                               and v.source_load_id = s.registry_load_id)))
                union
                select v.debtor_id from debt.company_verification v
                 where (cast(:afterId as uuid) is null or v.debtor_id > cast(:afterId as uuid))
                   and not exists (select 1 from debt.company_qualification_state s where s.debtor_id = v.debtor_id)
                union
                select u.id from debt.debtor u
                 where (u.id in (select debtor_id from active_units)
                        or u.document_root_hash in (select document_root_hash from active_roots))
                   and (cast(:afterId as uuid) is null or u.id > cast(:afterId as uuid))
                   and not exists (select 1 from debt.company_qualification_state s where s.debtor_id = u.id)
            ) c
              join debt.debtor d on d.id = c.id
             where d.person_type = 'COMPANY' and d.status <> 'ANONYMIZED'
             order by c.id
             limit :limit
            """)
    List<UUID> findStale(LocalDate activeSnapshot, Collection<UUID> discardedLoads, short calculatorVersion,
                         Instant legalBasisSince, UUID afterId, int limit);

    @Override
    @Modifying
    @Query("delete from CompanyQualificationState s where s.debtorId = :debtorId")
    long deleteByDebtorId(UUID debtorId);
}
