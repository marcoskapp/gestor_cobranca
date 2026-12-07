-- =============================================================================
-- Debt: verificação automática da situação cadastral pela base aberta do CNPJ (qualificação do devedor PJ, F2.2;
-- docs/tecnico/desenho/debt.md §17, decisões 1769, 1772, 1773 e 1830).
--
-- company_verification: origem (MANUAL/AUTOMATIC) e, só na automática, o mês da base (source_snapshot, primeiro dia
-- do mês) e os campos mínimos da Receita. Pessoa natural (MEI, empresário individual, natureza desconhecida) leva só
-- situação, data e natureza (decisão 1769). Uma automática por devedor e mês da base (SEG-20261204-49).
--
-- company_registry_check_usage: limite da consulta sob demanda por pessoa (por minuto e por dia) e por assessoria,
-- valendo entre instâncias (SEG-20261204-54); linhas com mais de 7 dias são apagadas pelo job diário.
--
-- company_registry_watermark: último mês da base em que a carteira ativa da assessoria foi requalificada por inteiro
-- (decisão 1830: sem evento; o job diário compara o mês ativo com esta marca).
-- =============================================================================
alter table debt.company_verification
    -- padrão MANUAL: as linhas da F1 e qualquer escrita sem origem são registro de pessoa
    add column origin              varchar(10) not null default 'MANUAL',
    add column source_snapshot     date,
    add column status_date         date,
    add column special_status      varchar(20),
    add column special_status_date date,
    add column legal_nature        integer,
    add column natural_person      boolean,
    add column opened_on           date,
    add column main_cnae           integer;

alter table debt.company_verification
    add constraint ck_company_verification_origin check (origin in ('MANUAL', 'AUTOMATIC')),
    add constraint ck_company_verification_special_status check (special_status is null or special_status in (
        'JUDICIAL_RECOVERY', 'BANKRUPTCY', 'LIQUIDATION', 'INTERVENTION', 'OTHER')),
    -- automática: só situação cadastral da Receita, com o mês da base como data do fato e sem observação
    add constraint ck_company_verification_automatic check (origin = 'MANUAL' or (
        kind = 'REGISTRATION_STATUS' and source = 'RECEITA_FEDERAL' and source_snapshot is not null
        and extract(day from source_snapshot) = 1 and verified_on = source_snapshot and natural_person is not null
        and note is null)),
    -- manual: nenhum campo da Receita
    add constraint ck_company_verification_manual check (origin = 'AUTOMATIC' or (
        source_snapshot is null and status_date is null and special_status is null and special_status_date is null
        and legal_nature is null and natural_person is null and opened_on is null and main_cnae is null)),
    -- pessoa natural: só situação, data e natureza (decisão 1769)
    add constraint ck_company_verification_natural_person check (natural_person is not true or (
        special_status is null and special_status_date is null and opened_on is null and main_cnae is null)),
    add constraint ck_company_verification_special_date check (special_status is not null
                                                               or special_status_date is null),
    add constraint ck_company_verification_legal_nature check (legal_nature is null
                                                               or legal_nature between 1000 and 9999),
    -- "não encontrado" nunca vira situação (SEG-20261204-49/-60)
    add constraint ck_company_verification_automatic_result check (origin = 'MANUAL' or result in (
        'ACTIVE', 'CLOSED', 'UNFIT', 'SUSPENDED', 'NULL_REGISTRATION'));

create unique index uq_company_verification_automatic
    on debt.company_verification (tenant_id, debtor_id, source_snapshot)
    where origin = 'AUTOMATIC';

-- varredura diária dos candidatos do job (AQ-01): só os devedores PJ ativos da assessoria, em ordem de id
create index ix_debtor_registry_candidate on debt.debtor (tenant_id, id)
    where person_type = 'COMPANY' and status = 'ACTIVE' and document_encrypted is not null;

create table debt.company_registry_watermark (
    id              uuid        not null primary key,
    tenant_id       uuid        not null references organization.tenant (id),
    version         bigint      not null,
    created_at      timestamptz not null,
    created_by      uuid,
    updated_at      timestamptz not null,
    updated_by      uuid,
    reference_month date        not null,
    completed_at    timestamptz not null,
    constraint uq_company_registry_watermark unique (tenant_id),
    constraint ck_company_registry_watermark_month check (extract(day from reference_month) = 1)
);
select shared.enable_tenant_rls('debt.company_registry_watermark');
grant select, insert, update on debt.company_registry_watermark to app_runtime;

create table debt.company_registry_check_usage (
    tenant_id    uuid        not null references organization.tenant (id),
    actor_id     uuid        not null,
    day          date        not null,
    day_count    integer     not null,
    minute_start timestamptz not null,
    minute_count integer     not null,
    primary key (tenant_id, actor_id, day),
    constraint ck_company_registry_check_usage_counts check (day_count >= 1 and minute_count >= 1)
);
create index ix_company_registry_check_usage_day on debt.company_registry_check_usage (tenant_id, day);
select shared.enable_tenant_rls('debt.company_registry_check_usage');
grant select, insert, update, delete on debt.company_registry_check_usage to app_runtime;
