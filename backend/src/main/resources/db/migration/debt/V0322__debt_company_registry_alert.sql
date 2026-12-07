-- =============================================================================
-- Debt: alertas da Receita como pendência prioritária (qualificação do devedor PJ, F2.2b; docs/tecnico/desenho/debt.md
-- §17.2, decisões 1772, 1837, 1838 e 1840).
--
-- Um alerta por devedor e tipo enquanto aberto: REGISTRATION (situação baixada, inapta, suspensa ou nula) ou
-- INSOLVENCY (recuperação judicial ou falência na situação especial). branch_only: filial com a matriz ativa na base
-- (só conferência, sem sugerir devolução; decisão 1838). Nada é suspenso automaticamente (decisão 1761); o alerta fecha
-- por dispensa com motivo, registro do marcador de insolvência, devedor sem título em cobrança, situação que mudou na
-- Receita ou mês da base descartado. A dispensa é lembrada pela situação (status/situação especial e data): o mesmo
-- fato não reabre o alerta. Só ids, enums e datas; nenhum CNPJ nem nome. Apagado na anonimização.
-- =============================================================================
create table debt.company_registry_alert (
    id                  uuid         not null primary key,
    tenant_id           uuid         not null references organization.tenant (id),
    version             bigint       not null,
    created_at          timestamptz  not null,
    created_by          uuid,
    updated_at          timestamptz  not null,
    updated_by          uuid,
    debtor_id           uuid         not null references debt.debtor (id),
    kind                varchar(20)  not null,
    situation           varchar(20)  not null,
    situation_date      date,
    branch_only         boolean      not null,
    source_snapshot     date         not null,
    status              varchar(10)  not null,
    closed_reason       varchar(30),
    closed_at           timestamptz,
    closed_by           uuid,
    dismiss_note        varchar(280),
    constraint ck_company_registry_alert_kind check (kind in ('REGISTRATION', 'INSOLVENCY')),
    constraint ck_company_registry_alert_situation check (
        (kind = 'REGISTRATION' and situation in ('CLOSED', 'UNFIT', 'SUSPENDED', 'NULL_REGISTRATION'))
        or (kind = 'INSOLVENCY' and situation in ('JUDICIAL_RECOVERY', 'BANKRUPTCY'))),
    -- recuperação judicial e falência valem para a empresa inteira: nunca só conferência de filial
    constraint ck_company_registry_alert_branch check (kind = 'REGISTRATION' or not branch_only),
    constraint ck_company_registry_alert_month check (extract(day from source_snapshot) = 1),
    constraint ck_company_registry_alert_status check (status in ('OPEN', 'CLOSED')),
    constraint ck_company_registry_alert_closed check ((status = 'CLOSED') = (closed_reason is not null and closed_at is not null)),
    constraint ck_company_registry_alert_reason check (closed_reason is null or closed_reason in (
        'DISMISSED', 'INSOLVENCY_REGISTERED', 'NO_ACTIVE_TITLES', 'SITUATION_CHANGED', 'MONTH_DISCARDED')),
    -- motivo só (e sempre) na dispensa, com quem dispensou
    constraint ck_company_registry_alert_dismiss check (
        (closed_reason is distinct from 'DISMISSED' or (dismiss_note is not null and closed_by is not null))
        and (closed_reason = 'DISMISSED' or dismiss_note is null))
);
create unique index uq_company_registry_alert_open on debt.company_registry_alert (tenant_id, debtor_id, kind)
    where status = 'OPEN';
create index ix_company_registry_alert_debtor on debt.company_registry_alert (tenant_id, debtor_id, kind, closed_at desc);
create index ix_company_registry_alert_open on debt.company_registry_alert (tenant_id, created_at) where status = 'OPEN';
select shared.enable_tenant_rls('debt.company_registry_alert');
grant select, insert, update, delete on debt.company_registry_alert to app_runtime;
