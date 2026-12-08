-- =============================================================================
-- Módulo creditorportal (Portal 2, consulta de títulos; ADR 0017; docs/tecnico/desenho/portal-credor.md): primeira
-- tabela própria do portal do credor, na faixa V2600–V2699 (docs/arquitetura/visao-geral.md §8).
--
-- usage_quota: cota diária por pessoa do credor (hoje só "Mostrar nome" do devedor na ficha do título). Contador
-- atômico no banco — vale entre instâncias, ao contrário dos limites por minuto em memória — com o teto na própria
-- instrução (insert … on conflict do update … where used < :teto returning used): duas chamadas no limite nunca passam
-- as duas. Sem dado pessoal: só a pessoa (id), a cota, o dia de negócio (America/Sao_Paulo) e o total usado.
-- Linhas com mais de 35 dias são apagadas pelo job de retenção (ShedLock); o log de acesso (SENSITIVE_DATA_VIEWED)
-- continua sendo o registro de quem viu o quê.
-- =============================================================================
create schema if not exists creditorportal;
grant usage on schema creditorportal to app_runtime;

create table creditorportal.usage_quota (
    tenant_id        uuid        not null references organization.tenant (id),
    creditor_user_id uuid        not null references identity.creditor_user (id),
    quota            varchar(30) not null,
    business_day     date        not null,
    used             integer     not null,
    constraint pk_usage_quota primary key (tenant_id, creditor_user_id, quota, business_day),
    constraint ck_usage_quota_quota check (quota in ('DEBTOR_NAME')),
    constraint ck_usage_quota_used check (used >= 0)
);
-- limpeza por dia (job de retenção)
create index ix_usage_quota_day on creditorportal.usage_quota (tenant_id, business_day);
select shared.enable_tenant_rls('creditorportal.usage_quota');

grant select, insert, update, delete on creditorportal.usage_quota to app_runtime;
