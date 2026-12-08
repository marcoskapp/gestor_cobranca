-- =============================================================================
-- Base do CNPJ: operação pela plataforma (qualificação PJ, F2.3a; companyregistry.md §7, ADR 0019; decisões 1966-1970;
-- SEG-20261207-10 a -14).
--
-- 1. Mês descartado (DISCARDED, terminal): o mês que saiu pela volta ao anterior nunca volta a ser ativado; a
--    republicação do mesmo mês pela Receita entra como carga nova (linha nova, id novo). Por isso a unicidade do mês
--    passa a valer só para os não descartados.
-- 2. A visão da base ativa expõe também o id da carga (load_id), pela mesma subconsulta escalar: dado e carga vêm do
--    mesmo comando, e o debt guarda a carga de cada verificação automática (AQ-02).
-- 3. Pedido de operação da plataforma (operation_request): a requisição (app_runtime, só insert e select) grava o
--    pedido já com a nova verificação do MFA conferida; o executor do job (app_reference_loader) aplica com as travas e
--    as reconferências (SEG-20261207-11/-13). Tabela global, sem tenant (extensão da exceção da ADR 0014 §3): só ids,
--    códigos fechados e instantes — a justificativa fica só na auditoria do tenant da plataforma.
-- =============================================================================

alter table companyregistry.snapshot add column discarded_at timestamptz;

alter table companyregistry.snapshot drop constraint ck_companyregistry_snapshot_status;
alter table companyregistry.snapshot add constraint ck_companyregistry_snapshot_status check (status in ('DISCOVERED',
    'DOWNLOADED', 'STAGED', 'LOADED', 'VALIDATED', 'ACTIVE', 'RETIRED', 'PURGED', 'REJECTED', 'FAILED', 'DISCARDED'));
alter table companyregistry.snapshot add constraint ck_companyregistry_snapshot_discarded check (
    (status = 'DISCARDED') = (discarded_at is not null));

alter table companyregistry.snapshot drop constraint uk_companyregistry_snapshot_month;
create unique index uk_companyregistry_snapshot_month on companyregistry.snapshot (reference_month)
    where status <> 'DISCARDED';

-- mesma visão da V2700 com a coluna nova no fim (create or replace só acrescenta colunas no fim)
create or replace view companyregistry.establishment_current as
select e.cnpj, e.registration_status, e.status_date, e.status_reason, e.special_status, e.special_status_date,
       e.legal_nature, e.opened_on, e.main_cnae,
       (select s.reference_month from companyregistry.snapshot s where s.status = 'ACTIVE') as reference_month,
       (select s.id from companyregistry.snapshot s where s.status = 'ACTIVE') as load_id
from companyregistry.establishment_a e
where (select s.target_table from companyregistry.snapshot s where s.status = 'ACTIVE') = 'A'
union all
select e.cnpj, e.registration_status, e.status_date, e.status_reason, e.special_status, e.special_status_date,
       e.legal_nature, e.opened_on, e.main_cnae,
       (select s.reference_month from companyregistry.snapshot s where s.status = 'ACTIVE') as reference_month,
       (select s.id from companyregistry.snapshot s where s.status = 'ACTIVE') as load_id
from companyregistry.establishment_b e
where (select s.target_table from companyregistry.snapshot s where s.status = 'ACTIVE') = 'B';

create table companyregistry.operation_request (
    id                   uuid         not null primary key,
    action               varchar(10)  not null,
    snapshot_id          uuid         not null references companyregistry.snapshot (id),
    expected_updated_at  timestamptz  not null,
    requested_by         uuid         not null,
    requested_at         timestamptz  not null,
    mfa_verified_at      timestamptz  not null,
    expires_at           timestamptz  not null,
    status               varchar(10)  not null,
    result_code          varchar(40),
    applied_at           timestamptz,
    constraint ck_companyregistry_operation_action check (action in ('RELEASE', 'ROLLBACK', 'RETRY')),
    constraint ck_companyregistry_operation_status check (status in ('PENDING', 'APPLIED', 'REFUSED')),
    constraint ck_companyregistry_operation_result check (result_code is null or result_code ~ '^[A-Z_]{1,40}$'),
    constraint ck_companyregistry_operation_done check ((status = 'PENDING') = (applied_at is null and result_code is null)),
    constraint ck_companyregistry_operation_expiry check (expires_at > requested_at)
);
-- um pedido pendente por vez, de qualquer ação (voltar e tentar de novo nunca ficam pendentes juntos)
create unique index uk_companyregistry_operation_pending on companyregistry.operation_request ((true))
    where status = 'PENDING';
create index ix_companyregistry_operation_recent on companyregistry.operation_request (requested_at desc);

grant select, insert on companyregistry.operation_request to app_runtime;
grant select on companyregistry.operation_request to app_reference_loader;
grant update (status, result_code, applied_at) on companyregistry.operation_request to app_reference_loader;
