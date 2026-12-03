-- =============================================================================
-- Debt: qualificação do devedor pessoa jurídica, fase F1 (docs/negocio/qualificacao-devedor-pj.md, decisões
-- 1760–1767). O operador consulta fontes públicas no próprio navegador e registra a verificação (tipo, fonte, resultado,
-- data e observação curta); o sistema não faz nenhuma consulta externa nesta fase.
--
-- company_qualification_settings: base legal da finalidade "qualificação do devedor", por assessoria (sem registro,
-- novas verificações são recusadas). company_verification: uma linha por verificação registrada; o resumo (§4) é
-- calculado no domínio a partir da mais recente de cada tipo e do marcador de insolvência.
-- Combinações válidas de tipo × fonte × resultado conferidas no domínio (CompanyVerificationRules); aqui só os
-- catálogos. Apagadas na anonimização do devedor.
-- =============================================================================
create table debt.company_qualification_settings (
    id                        uuid         not null primary key,
    tenant_id                 uuid         not null references organization.tenant (id),
    version                   bigint       not null,
    created_at                timestamptz  not null,
    created_by                uuid,
    updated_at                timestamptz  not null,
    updated_by                uuid,
    legal_basis               varchar(30),
    legal_basis_reference     varchar(500),
    legal_basis_registered_at timestamptz,
    legal_basis_registered_by uuid,
    constraint uq_company_qualification_settings unique (tenant_id),
    constraint ck_company_qualification_basis check (legal_basis is null
                                                     or legal_basis in ('LEGITIMATE_INTEREST', 'CREDIT_PROTECTION')),
    constraint ck_company_qualification_registered check ((legal_basis is null) = (legal_basis_registered_at is null)),
    -- legítimo interesse exige a referência da avaliação (LGPD art. 10)
    constraint ck_company_qualification_reference check (legal_basis is distinct from 'LEGITIMATE_INTEREST'
                                                         or legal_basis_reference is not null)
);
select shared.enable_tenant_rls('debt.company_qualification_settings');
grant select, insert, update on debt.company_qualification_settings to app_runtime;

create table debt.company_verification (
    id               uuid          not null primary key,
    tenant_id        uuid          not null references organization.tenant (id),
    version          bigint        not null,
    created_at       timestamptz   not null,
    created_by       uuid,
    updated_at       timestamptz   not null,
    updated_by       uuid,
    debtor_id        uuid          not null references debt.debtor (id),
    kind             varchar(30)   not null,
    source           varchar(30)   not null,
    result           varchar(30)   not null,
    verified_on      date          not null,
    reputation_score numeric(3, 1),
    complaint_count  integer,
    note             varchar(280),
    constraint ck_company_verification_kind check (kind in ('REGISTRATION_STATUS', 'ADDRESS', 'PHONE',
                                                            'COMMERCIAL_PRESENCE', 'REPUTATION')),
    constraint ck_company_verification_source check (source in ('RECEITA_FEDERAL', 'COMMERCIAL_REGISTRY',
                                                                'GOOGLE_BUSINESS_PROFILE', 'COMPANY_WEBSITE',
                                                                'COMPANY_SOCIAL_PAGE', 'RECLAME_AQUI')),
    constraint ck_company_verification_result check (result in ('ACTIVE', 'CLOSED', 'UNFIT', 'SUSPENDED',
                                                                'NULL_REGISTRATION', 'MATCHES', 'DIVERGES',
                                                                'NOT_FOUND', 'FOUND', 'PERMANENTLY_CLOSED',
                                                                'RECORDED')),
    -- nota e volume só na reputação registrada (cada um conferido por si)
    constraint ck_company_verification_reputation check (
        ((kind = 'REPUTATION' and result = 'RECORDED') = (reputation_score is not null))
        and ((kind = 'REPUTATION' and result = 'RECORDED') = (complaint_count is not null))
        and (reputation_score is null or reputation_score between 0 and 10)
        and (complaint_count is null or complaint_count >= 0))
);
create index ix_company_verification_debtor on debt.company_verification (tenant_id, debtor_id, verified_on desc);
select shared.enable_tenant_rls('debt.company_verification');
grant select, insert, delete on debt.company_verification to app_runtime;
