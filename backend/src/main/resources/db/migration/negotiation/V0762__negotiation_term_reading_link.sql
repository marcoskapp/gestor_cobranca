-- =============================================================================
-- Link de leitura do termo de acordo, enviado ao devedor pelo assistente ou pelo atendente antes do aceite
-- (decisão do responsável de 08/12/2026). O token (256 bits) só existe na URL, no fragmento; o banco guarda o
-- SHA-256. O PDF de leitura (documento sempre mascarado) é gerado na emissão, por quem tem alçada sobre a proposta,
-- e guardado (FileStorage, categoria TERM_READING); a página pública troca o token por esse arquivo. O arquivo é
-- apagado quando o link é revogado ou vence (expurgo diário) e na anonimização do devedor.
--   term_reading_link        o link (RLS por assessoria)
--   term_reading_link_route  rota global token → assessoria (sem RLS: o link chega sem assessoria), só com o hash,
--                            ids e a validade — sem dado pessoal (precedente: collection.dispute_link_route)
-- =============================================================================

create table negotiation.term_reading_link (
    id                 uuid          not null primary key,
    tenant_id          uuid          not null references organization.tenant (id),
    version            bigint        not null,
    created_at         timestamptz   not null,
    created_by         uuid,
    updated_at         timestamptz   not null,
    updated_by         uuid,
    proposal_id        uuid          not null references negotiation.proposal (id),
    creditor_id        uuid          not null references organization.creditor (id),
    debtor_id          uuid          not null,
    token_hash         varchar(64)   not null,
    term_model         varchar(60)   not null,
    term_template_id   uuid          references negotiation.agreement_term_template (id),
    term_digest        varchar(64)   not null,
    file_key           varchar(300),
    file_sha256        varchar(64),
    origin             varchar(20)   not null,
    issued_by_type     varchar(20)   not null,
    issued_by_id       uuid          not null,
    expires_at         timestamptz   not null,
    channel            varchar(20),
    message_id         uuid,
    dispatched_at      timestamptz,
    dispatch_status    varchar(20),
    open_count         integer       not null default 0,
    last_opened_at     timestamptz,
    revoked_at         timestamptz,
    revoke_reason      varchar(30),
    constraint uk_term_reading_link_token unique (token_hash),
    constraint ck_term_reading_link_token check (token_hash ~ '^[0-9a-f]{64}$'),
    constraint ck_term_reading_link_digest check (term_digest ~ '^[0-9a-f]{64}$'),
    constraint ck_term_reading_link_file check (file_sha256 is null or file_sha256 ~ '^[0-9a-f]{64}$'),
    constraint ck_term_reading_link_origin check (origin in ('ASSISTANT', 'AGENT')),
    constraint ck_term_reading_link_issuer check (issued_by_type in ('USER', 'ASSISTANT')),
    constraint ck_term_reading_link_model check (term_model ~ '^(PLATFORM|CREDITOR):[0-9]+$'),
    constraint ck_term_reading_link_channel check (channel is null or channel in ('WHATSAPP', 'EMAIL', 'SMS', 'CHAT')),
    constraint ck_term_reading_link_dispatch check (dispatch_status is null
                                                    or dispatch_status in ('QUEUED', 'SENT', 'FAILED')),
    constraint ck_term_reading_link_dispatched check ((dispatched_at is null) = (dispatch_status is null)),
    constraint ck_term_reading_link_opens check (open_count >= 0),
    constraint ck_term_reading_link_revoke check ((revoked_at is null) = (revoke_reason is null)),
    constraint ck_term_reading_link_reason check (revoke_reason is null or revoke_reason in (
        'REISSUED', 'DISPATCH_FAILED', 'TERM_CHANGED', 'PROPOSAL_CLOSED', 'DEBTOR_ANONYMIZED'))
);
create index ix_term_reading_link_proposal on negotiation.term_reading_link (tenant_id, proposal_id, created_at);
create index ix_term_reading_link_debtor on negotiation.term_reading_link (tenant_id, debtor_id);
create index ix_term_reading_link_expiry on negotiation.term_reading_link (tenant_id, expires_at);
-- uma mensagem de envio pertence a um só link (a situação da entrega é aplicada por message_id)
create unique index uk_term_reading_link_message on negotiation.term_reading_link (tenant_id, message_id)
    where message_id is not null;
select shared.enable_tenant_rls('negotiation.term_reading_link');

create table negotiation.term_reading_link_route (
    token_hash   varchar(64)  not null primary key,
    tenant_id    uuid         not null references organization.tenant (id),
    link_id      uuid         not null,
    expires_at   timestamptz  not null,
    created_at   timestamptz  not null
);
create index ix_term_reading_link_route_expiry on negotiation.term_reading_link_route (expires_at);

grant select, insert, update, delete on negotiation.term_reading_link to app_runtime;
grant select, insert, delete on negotiation.term_reading_link_route to app_runtime;
