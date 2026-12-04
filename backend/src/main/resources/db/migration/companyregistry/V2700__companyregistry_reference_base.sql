-- =============================================================================
-- Módulo companyregistry: base aberta do CNPJ da Receita Federal (ADR 0014; desenho em
-- docs/tecnico/desenho/companyregistry.md). Tabela GLOBAL de referência, sem tenant_id e sem RLS
-- (exceção explícita à ADR 0002): o dado é público, não tem vínculo com assessoria e nenhuma tabela
-- guarda quem consultou. Colunas mínimas (decisão 1769); para pessoa natural (natureza 2135, grupo
-- 4xxx ou desconhecida; decisões 1773c e 1834) só situação, data e natureza.
--
-- Papéis: app_runtime só lê a visão establishment_current e snapshot; a carga usa app_reference_loader
-- (scripts/db/bootstrap-roles.sql), com grants só neste schema. Grants explícitos por objeto, nunca
-- "on all tables" (SEG-20261204-48).
-- =============================================================================
do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'app_reference_loader') then
        raise exception 'papel app_reference_loader ausente: execute scripts/db/bootstrap-roles.sql (idempotente) antes desta migration';
    end if;
end
$$;

create schema if not exists companyregistry;
grant usage on schema companyregistry to app_runtime, app_reference_loader;

-- -----------------------------------------------------------------------------
-- Snapshot: um por mês da Receita, com estado retomável e contagens (só números). PURGED = mês que já
-- foi ativo e cuja tabela foi reaproveitada por uma carga posterior (não dá mais para voltar a ele).
-- -----------------------------------------------------------------------------
create table companyregistry.snapshot (
    id               uuid         not null primary key,
    reference_month  date         not null,
    target_table     varchar(1)   not null,
    status           varchar(20)  not null,
    step_failures    smallint     not null default 0,
    load_cursor      varchar(2),
    stats            jsonb        not null default '{}'::jsonb,
    loaded_rows      bigint,
    failure_step     varchar(20),
    failure_code     varchar(40),
    created_at       timestamptz  not null,
    updated_at       timestamptz  not null,
    discovered_at    timestamptz  not null,
    downloaded_at    timestamptz,
    staged_at        timestamptz,
    loaded_at        timestamptz,
    validated_at     timestamptz,
    activated_at     timestamptz,
    retired_at       timestamptz,
    constraint uk_companyregistry_snapshot_month unique (reference_month),
    constraint ck_companyregistry_snapshot_month check (extract(day from reference_month) = 1),
    constraint ck_companyregistry_snapshot_target check (target_table in ('A', 'B')),
    constraint ck_companyregistry_snapshot_status check (status in ('DISCOVERED', 'DOWNLOADED', 'STAGED', 'LOADED',
        'VALIDATED', 'ACTIVE', 'RETIRED', 'PURGED', 'REJECTED', 'FAILED')),
    constraint ck_companyregistry_snapshot_failures check (step_failures >= 0),
    constraint ck_companyregistry_snapshot_cursor check (load_cursor is null or load_cursor ~ '^[0-9A-Z]{2}$'),
    constraint ck_companyregistry_snapshot_failure_code check (failure_code is null or failure_code ~ '^[A-Z_]{1,40}$'),
    constraint ck_companyregistry_snapshot_stats check (jsonb_typeof(stats) = 'object')
);
create unique index uk_companyregistry_snapshot_active on companyregistry.snapshot ((true)) where status = 'ACTIVE';

-- Manifesto dos arquivos baixados (nome da lista fechada, tamanho e ETag da origem, SHA-256, chave no S3).
create table companyregistry.snapshot_file (
    snapshot_id   uuid          not null references companyregistry.snapshot (id),
    name          varchar(40)   not null,
    size_bytes    bigint        not null,
    source_etag   varchar(128)  not null,
    sha256        varchar(64),
    storage_key   varchar(200)  not null,
    status        varchar(20)   not null,
    downloaded_at timestamptz,
    constraint pk_companyregistry_snapshot_file primary key (snapshot_id, name),
    constraint ck_companyregistry_file_name check (name ~ '^(Empresas|Estabelecimentos)[0-9]\.zip$'),
    constraint ck_companyregistry_file_size check (size_bytes > 0),
    constraint ck_companyregistry_file_etag check (source_etag ~ '^[A-Za-z0-9"\-:/]{1,128}$'),
    constraint ck_companyregistry_file_sha check (sha256 is null or sha256 ~ '^[0-9a-f]{64}$'),
    constraint ck_companyregistry_file_status check (status in ('PENDING', 'DOWNLOADED')),
    constraint ck_companyregistry_file_done check ((status = 'DOWNLOADED') = (sha256 is not null and downloaded_at is not null))
);

-- -----------------------------------------------------------------------------
-- Duas tabelas fixas (o mês ativo e o anterior); a carga escreve sempre na inativa. CNPJ com collation "C":
-- a carga anda por faixas de prefixo em ordem de bytes, usando o índice.
-- -----------------------------------------------------------------------------
create table companyregistry.establishment_a (
    cnpj                 varchar(14)  collate "C" not null,
    registration_status  smallint     not null,
    status_date          date,
    status_reason        smallint,
    special_status       varchar(20),
    special_status_date  date,
    legal_nature         smallint,
    opened_on            date,
    main_cnae            integer,
    constraint pk_companyregistry_establishment_a primary key (cnpj),
    constraint ck_companyregistry_establishment_a_cnpj check (cnpj ~ '^[0-9A-Z]{12}[0-9]{2}$'),
    constraint ck_companyregistry_establishment_a_status check (registration_status in (1, 2, 3, 4, 8)),
    constraint ck_companyregistry_establishment_a_special check (special_status is null or special_status in
        ('JUDICIAL_RECOVERY', 'BANKRUPTCY', 'LIQUIDATION', 'INTERVENTION', 'OTHER')),
    constraint ck_companyregistry_establishment_a_special_date check (special_status is not null or special_status_date is null),
    constraint ck_companyregistry_establishment_a_nature check (legal_nature is null or legal_nature between 1000 and 9999),
    -- pessoa natural (2135, grupo 4 ou natureza desconhecida): só situação, data e natureza (decisões 1769, 1773c e 1834)
    constraint ck_companyregistry_establishment_a_natural_person check (
        (legal_nature is not null and legal_nature <> 2135 and legal_nature not between 4000 and 4999)
        or (status_reason is null and special_status is null and special_status_date is null
            and opened_on is null and main_cnae is null))
);

create table companyregistry.establishment_b (
    cnpj                 varchar(14)  collate "C" not null,
    registration_status  smallint     not null,
    status_date          date,
    status_reason        smallint,
    special_status       varchar(20),
    special_status_date  date,
    legal_nature         smallint,
    opened_on            date,
    main_cnae            integer,
    constraint pk_companyregistry_establishment_b primary key (cnpj),
    constraint ck_companyregistry_establishment_b_cnpj check (cnpj ~ '^[0-9A-Z]{12}[0-9]{2}$'),
    constraint ck_companyregistry_establishment_b_status check (registration_status in (1, 2, 3, 4, 8)),
    constraint ck_companyregistry_establishment_b_special check (special_status is null or special_status in
        ('JUDICIAL_RECOVERY', 'BANKRUPTCY', 'LIQUIDATION', 'INTERVENTION', 'OTHER')),
    constraint ck_companyregistry_establishment_b_special_date check (special_status is not null or special_status_date is null),
    constraint ck_companyregistry_establishment_b_nature check (legal_nature is null or legal_nature between 1000 and 9999),
    constraint ck_companyregistry_establishment_b_natural_person check (
        (legal_nature is not null and legal_nature <> 2135 and legal_nature not between 4000 and 4999)
        or (status_reason is null and special_status is null and special_status_date is null
            and opened_on is null and main_cnae is null))
);

-- Staging UNLOGGED com as colunas mínimas já tipadas; esvaziado ao fim da carga (SEG-20261204-42).
create unlogged table companyregistry.stg_company (
    cnpj_base     varchar(8)  collate "C" not null,
    legal_nature  smallint    not null
);
create index ix_companyregistry_stg_company on companyregistry.stg_company (cnpj_base);

create unlogged table companyregistry.stg_establishment (
    cnpj                 varchar(14)  collate "C" not null,
    registration_status  smallint     not null,
    status_date          date,
    status_reason        smallint,
    special_status       varchar(20),
    special_status_date  date,
    opened_on            date,
    main_cnae            integer
);
create index ix_companyregistry_stg_establishment on companyregistry.stg_establishment (cnpj);

-- -----------------------------------------------------------------------------
-- Proteção da base ativa no banco (SEG-20261204-41): nenhuma escrita ou TRUNCATE na tabela que é o
-- alvo do snapshot ACTIVE. A troca e a volta ao mês anterior tomam a mesma trava consultiva antes do
-- UPDATE em snapshot, então a conferência e a troca nunca se cruzam.
-- -----------------------------------------------------------------------------
create function companyregistry.forbid_write_on_active() returns trigger
    language plpgsql
as $$
begin
    perform pg_advisory_xact_lock(27000001);
    if exists (select 1 from companyregistry.snapshot s
               where s.status = 'ACTIVE'
                 and s.target_table = case tg_table_name when 'establishment_a' then 'A' else 'B' end) then
        raise exception 'escrita na base ativa do CNPJ recusada' using errcode = 'insufficient_privilege';
    end if;
    return null;
end
$$;
revoke all on function companyregistry.forbid_write_on_active() from public;

create trigger tg_companyregistry_establishment_a_truncate before truncate on companyregistry.establishment_a
    for each statement execute function companyregistry.forbid_write_on_active();
create trigger tg_companyregistry_establishment_a_insert before insert on companyregistry.establishment_a
    for each statement execute function companyregistry.forbid_write_on_active();
create trigger tg_companyregistry_establishment_b_truncate before truncate on companyregistry.establishment_b
    for each statement execute function companyregistry.forbid_write_on_active();
create trigger tg_companyregistry_establishment_b_insert before insert on companyregistry.establishment_b
    for each statement execute function companyregistry.forbid_write_on_active();

-- -----------------------------------------------------------------------------
-- Visão da base ativa. O filtro de cada braço é uma subconsulta escalar (InitPlan + One-Time Filter):
-- só o índice da tabela ativa é lido; nunca reescrever como join. SEM security_invoker de propósito:
-- app_runtime só tem grant na visão, não nas tabelas físicas.
-- -----------------------------------------------------------------------------
create view companyregistry.establishment_current as
select e.cnpj, e.registration_status, e.status_date, e.status_reason, e.special_status, e.special_status_date,
       e.legal_nature, e.opened_on, e.main_cnae,
       (select s.reference_month from companyregistry.snapshot s where s.status = 'ACTIVE') as reference_month
from companyregistry.establishment_a e
where (select s.target_table from companyregistry.snapshot s where s.status = 'ACTIVE') = 'A'
union all
select e.cnpj, e.registration_status, e.status_date, e.status_reason, e.special_status, e.special_status_date,
       e.legal_nature, e.opened_on, e.main_cnae,
       (select s.reference_month from companyregistry.snapshot s where s.status = 'ACTIVE') as reference_month
from companyregistry.establishment_b e
where (select s.target_table from companyregistry.snapshot s where s.status = 'ACTIVE') = 'B';

-- -----------------------------------------------------------------------------
-- Grants explícitos por objeto.
-- -----------------------------------------------------------------------------
grant select on companyregistry.establishment_current to app_runtime;
grant select on companyregistry.snapshot to app_runtime;

grant select, insert, update on companyregistry.snapshot to app_reference_loader;
grant select, insert, update on companyregistry.snapshot_file to app_reference_loader;
grant select, insert, truncate on companyregistry.establishment_a to app_reference_loader;
grant select, insert, truncate on companyregistry.establishment_b to app_reference_loader;
grant select, insert, truncate on companyregistry.stg_company to app_reference_loader;
grant select, insert, truncate on companyregistry.stg_establishment to app_reference_loader;
