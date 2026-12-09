-- =============================================================================
-- Debt: estado guardado da qualificação do devedor PJ (F2.3c-1; ADR 0021; decisões 2050–2058; docs/tecnico/desenho/
-- debt.md §17.3). Fonte única do resumo para fila, segmento, indicadores e portal do credor: gravado só pelo
-- CompanyQualificationCalculator, no debt, na mesma transação de cada verificação e de cada mudança do marcador de
-- insolvência, e pela conferência diária (mês ativo da base, carga descartada e preenchimento inicial).
--
-- company_qualification_state: uma linha por devedor PJ com verificação ou marcador de insolvência; linha ausente vale
-- "não verificada". stale_from = dia em que alguma verificação usada passa de 180 dias (o aviso é calculado na leitura,
-- sem job de expiração). registry_snapshot/registry_load_id = mês ativo e carga da automática usados (a conferência
-- recalcula quando mudam). Só enums, datas e ids; nada do documento nem do nome. Apagado na anonimização.
--
-- company_qualification_transition: histórico das mudanças de resumo, situação cadastral ou insolvência (para o
-- cumprimento de acordos pelo resumo da data do acordo; decisão 2050). Mesma guarda das verificações.
-- =============================================================================
create table debt.company_qualification_state (
    id                  uuid         not null primary key,
    tenant_id           uuid         not null references organization.tenant (id),
    version             bigint       not null,
    created_at          timestamptz  not null,
    created_by          uuid,
    updated_at          timestamptz  not null,
    updated_by          uuid,
    debtor_id           uuid         not null references debt.debtor (id),
    status              varchar(15)  not null,
    registration_result varchar(20),
    insolvency_active   boolean      not null,
    divergent           boolean      not null,
    natural_person      boolean      not null,
    stale_from          date,
    registry_snapshot   date,
    registry_load_id    uuid,
    computed_at         timestamptz  not null,
    calculator_version  smallint     not null,
    constraint ck_company_qualification_state_status check (status in ('ALERT', 'VERIFIED', 'PARTIAL', 'NOT_VERIFIED')),
    constraint ck_company_qualification_state_registration check (registration_result is null
        or registration_result in ('ACTIVE', 'CLOSED', 'UNFIT', 'SUSPENDED', 'NULL_REGISTRATION')),
    constraint ck_company_qualification_state_month check (registry_snapshot is null
        or extract(day from registry_snapshot) = 1)
);
create unique index uq_company_qualification_state_debtor on debt.company_qualification_state (tenant_id, debtor_id);
create index ix_company_qualification_state_status on debt.company_qualification_state (tenant_id, status);
select shared.enable_tenant_rls('debt.company_qualification_state');
grant select, insert, update, delete on debt.company_qualification_state to app_runtime;

create table debt.company_qualification_transition (
    id                  uuid         not null primary key,
    tenant_id           uuid         not null references organization.tenant (id),
    version             bigint       not null,
    created_at          timestamptz  not null,
    created_by          uuid,
    updated_at          timestamptz  not null,
    updated_by          uuid,
    debtor_id           uuid         not null references debt.debtor (id),
    from_status         varchar(15),
    to_status           varchar(15)  not null,
    registration_result varchar(20),
    insolvency_active   boolean      not null,
    trigger             varchar(30)  not null,
    changed_at          timestamptz  not null,
    constraint ck_company_qualification_transition_from check (from_status is null
        or from_status in ('ALERT', 'VERIFIED', 'PARTIAL', 'NOT_VERIFIED')),
    constraint ck_company_qualification_transition_to check (to_status in ('ALERT', 'VERIFIED', 'PARTIAL', 'NOT_VERIFIED')),
    constraint ck_company_qualification_transition_registration check (registration_result is null
        or registration_result in ('ACTIVE', 'CLOSED', 'UNFIT', 'SUSPENDED', 'NULL_REGISTRATION')),
    constraint ck_company_qualification_transition_trigger check (trigger in ('MANUAL_VERIFICATION',
        'AUTOMATIC_VERIFICATION', 'INSOLVENCY_CHANGED', 'REGISTRY_RECONCILIATION'))
);
create index ix_company_qualification_transition_debtor on debt.company_qualification_transition
    (tenant_id, debtor_id, changed_at);
select shared.enable_tenant_rls('debt.company_qualification_transition');
-- histórico só de acréscimo: sem update (o delete é da anonimização)
grant select, insert, delete on debt.company_qualification_transition to app_runtime;
