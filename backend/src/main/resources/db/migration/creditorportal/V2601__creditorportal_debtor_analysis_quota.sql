-- =============================================================================
-- Módulo creditorportal: ficha "Devedor" do portal do credor (ADR 0020; decisão do responsável de 08/12/2026), na faixa
-- V2600–V2699 (docs/arquitetura/visao-geral.md §8).
--
-- Cada abertura da ficha gasta uma vaga da cota diária da pessoa (usage_quota, quota DEBTOR_ANALYSIS) e uma da cota
-- diária do credor (creditor_usage_quota, nova): as duas na mesma transação curta, cada uma com o teto na própria
-- instrução (insert … on conflict do update … where used < :teto returning used). Sem vaga em qualquer uma, nada é
-- contado. Sem dado pessoal: só a pessoa ou o credor (ids), a cota, o dia de negócio (America/Sao_Paulo) e o total
-- usado. Linhas com mais de 35 dias são apagadas pelo job de retenção (o mesmo da V2600); o log de acesso
-- (SENSITIVE_DATA_VIEWED, resource=debtor_analysis) continua sendo o registro de quem abriu o quê.
-- =============================================================================
alter table creditorportal.usage_quota
    drop constraint ck_usage_quota_quota,
    add constraint ck_usage_quota_quota check (quota in ('DEBTOR_NAME', 'DEBTOR_ANALYSIS'));

create table creditorportal.creditor_usage_quota (
    tenant_id    uuid        not null references organization.tenant (id),
    creditor_id  uuid        not null references organization.creditor (id),
    quota        varchar(30) not null,
    business_day date        not null,
    used         integer     not null,
    constraint pk_creditor_usage_quota primary key (tenant_id, creditor_id, quota, business_day),
    constraint ck_creditor_usage_quota_quota check (quota in ('DEBTOR_ANALYSIS')),
    constraint ck_creditor_usage_quota_used check (used >= 0)
);
-- limpeza por dia (job de retenção)
create index ix_creditor_usage_quota_day on creditorportal.creditor_usage_quota (tenant_id, business_day);
select shared.enable_tenant_rls('creditorportal.creditor_usage_quota');

grant select, insert, update, delete on creditorportal.creditor_usage_quota to app_runtime;
