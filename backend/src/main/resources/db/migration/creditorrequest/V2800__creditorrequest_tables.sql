-- =============================================================================
-- Módulo creditorrequest (fase C2 da devolução B2B; ADR 0016; docs/tecnico/desenho/creditorrequest.md): pedidos e
-- mensagens da pessoa do credor com a assessoria, por contexto. Na C2 o único contexto é a contestação (DISPUTE) e o
-- único tema é a mensagem da contestação (DISPUTE_MESSAGE); o modelo já guarda o contexto e o tema para o Portal 3.
-- Faixa nova V2800–V2899 (docs/arquitetura/visao-geral.md §8).
--
-- Dados pessoais: o texto da mensagem e o nome do arquivo podem trazer dado do devedor — ficam cifrados (*_encrypted) e
-- saem na anonimização do devedor (texto → nulo com anonymized_at; documento não juntado → REMOVED, arquivo apagado).
-- Sem delete para o papel da aplicação: mensagens e documentos são histórico (só a anonimização muda o conteúdo).
-- Sem chave estrangeira para a contestação nem para o devedor (o contexto é de outro módulo e o grafo só desce);
-- o credor vem sempre do contexto, nunca do cliente.
-- =============================================================================
create schema if not exists creditorrequest;
grant usage on schema creditorrequest to app_runtime;

create table creditorrequest.request (
    id                       uuid          not null primary key,
    tenant_id                uuid          not null references organization.tenant (id),
    version                  bigint        not null,
    created_at               timestamptz   not null,
    created_by               uuid,
    updated_at               timestamptz   not null,
    updated_by               uuid,
    creditor_id              uuid          not null references organization.creditor (id),
    context_type             varchar(20)   not null,
    context_id               uuid,
    -- referência exibida do contexto (o protocolo da contestação), copiada do dono na abertura: a fila não lê o collection
    context_reference        varchar(20)   not null,
    theme                    varchar(30)   not null,
    -- só para a anonimização do devedor (nunca exposto)
    debtor_id                uuid,
    status                   varchar(10)   not null,
    closed_reason            varchar(20),
    closed_at                timestamptz,
    -- última mensagem do credor sem resposta da assessoria (pendência e fila) e o lembrete em dias úteis
    awaiting_agency_since    timestamptz,
    agency_due_on            date,
    -- reservado ao pedido com prazo ao credor (Portal 3); nulo na C2
    awaiting_creditor_since  timestamptz,
    creditor_due_on          date,
    last_message_at          timestamptz   not null,
    last_sequence            integer       not null,
    opened_by                uuid          not null,
    constraint ck_request_context_type check (context_type in ('DISPUTE')),
    constraint ck_request_context_id check ((context_type = 'CREDITOR') = (context_id is null)),
    constraint ck_request_theme check (theme in ('DISPUTE_MESSAGE')),
    constraint ck_request_status check (status in ('OPEN', 'CLOSED')),
    constraint ck_request_closed_reason check (closed_reason is null or closed_reason in ('CONTEXT_CLOSED')),
    constraint ck_request_closed check ((status = 'CLOSED') = (closed_at is not null and closed_reason is not null)),
    constraint ck_request_awaiting_agency check ((awaiting_agency_since is null) = (agency_due_on is null)),
    constraint ck_request_awaiting_creditor check ((awaiting_creditor_since is null) = (creditor_due_on is null)),
    constraint ck_request_closed_not_awaiting check (status = 'OPEN'
        or (awaiting_agency_since is null and awaiting_creditor_since is null)),
    constraint ck_request_sequence check (last_sequence >= 0),
    -- alvo das chaves compostas das filhas: mensagem e documento sempre do mesmo credor da conversa (AQ-05)
    constraint uq_request_creditor unique (id, creditor_id)
);
-- uma conversa aberta por contexto
create unique index uq_request_open_context on creditorrequest.request (tenant_id, context_type, context_id)
    where status = 'OPEN';
-- pendência e fila: conversas que aguardam a assessoria
create index ix_request_awaiting_agency on creditorrequest.request (tenant_id, creditor_id, awaiting_agency_since)
    where awaiting_agency_since is not null;
create index ix_request_context on creditorrequest.request (tenant_id, context_type, context_id);
create index ix_request_creditor on creditorrequest.request (tenant_id, creditor_id, last_message_at);
create index ix_request_debtor on creditorrequest.request (tenant_id, debtor_id) where debtor_id is not null;
select shared.enable_tenant_rls('creditorrequest.request');
grant select, insert, update on creditorrequest.request to app_runtime;

-- identidade da conversa imutável: credor, contexto, devedor e quem abriu nunca mudam (AQ-05)
create or replace function creditorrequest.request_guard() returns trigger
    language plpgsql as
$$
begin
    if tg_op = 'DELETE' then
        raise exception 'creditorrequest.request não admite exclusão' using errcode = '42501';
    end if;
    if new.tenant_id <> old.tenant_id or new.creditor_id <> old.creditor_id or new.context_type <> old.context_type
        or new.context_id is distinct from old.context_id or new.context_reference <> old.context_reference
        or new.theme <> old.theme or new.debtor_id is distinct from old.debtor_id or new.opened_by <> old.opened_by
        or new.created_at <> old.created_at then
        raise exception 'identidade da conversa do credor é imutável' using errcode = '42501';
    end if;
    if old.status = 'CLOSED' and new.status <> 'CLOSED' then
        raise exception 'conversa do credor encerrada não reabre' using errcode = '42501';
    end if;
    return new;
end
$$;
create trigger trg_request_guard before update or delete on creditorrequest.request
    for each row execute function creditorrequest.request_guard();

create table creditorrequest.request_message (
    id                 uuid          not null primary key,
    tenant_id          uuid          not null references organization.tenant (id),
    version            bigint        not null,
    created_at         timestamptz   not null,
    created_by         uuid,
    updated_at         timestamptz   not null,
    updated_by         uuid,
    request_id         uuid          not null,
    -- credor da conversa (repetido do pedido: tetos diários por credor contados por índice; a chave composta garante
    -- que é o mesmo da conversa)
    creditor_id        uuid          not null,
    sequence_number    integer       not null,
    kind               varchar(25)   not null,
    author_type        varchar(10)   not null,
    author_id          uuid,
    body_encrypted     text,
    anonymized_at      timestamptz,
    -- pedido formal da assessoria no collection (sem FK: outro módulo)
    formal_request_id  uuid,
    constraint fk_request_message_request foreign key (request_id, creditor_id)
        references creditorrequest.request (id, creditor_id),
    constraint uq_request_message_request unique (id, request_id),
    constraint uq_request_message_sequence unique (request_id, sequence_number),
    constraint ck_request_message_kind check (kind in ('TEXT', 'FORMAL_REQUEST_SENT')),
    constraint ck_request_message_author check (author_type in ('CREDITOR', 'USER', 'SYSTEM')),
    constraint ck_request_message_author_id check ((author_type = 'SYSTEM') = (author_id is null)),
    constraint ck_request_message_text check (kind <> 'TEXT' or author_type in ('CREDITOR', 'USER')),
    constraint ck_request_message_body check (kind <> 'TEXT' or anonymized_at is not null or body_encrypted is not null),
    constraint ck_request_message_anonymized check (anonymized_at is null or body_encrypted is null),
    constraint ck_request_message_formal check ((kind = 'FORMAL_REQUEST_SENT')
        = (formal_request_id is not null and author_type = 'SYSTEM')),
    constraint ck_request_message_sequence check (sequence_number > 0)
);
create index ix_request_message on creditorrequest.request_message (tenant_id, request_id, created_at);
-- tetos diários do credor (mensagens por credor e por dia)
create index ix_request_message_creditor_day on creditorrequest.request_message (tenant_id, creditor_id, created_at)
    where author_type = 'CREDITOR';
select shared.enable_tenant_rls('creditorrequest.request_message');
grant select, insert on creditorrequest.request_message to app_runtime;
-- só a anonimização muda a mensagem
grant update (body_encrypted, anonymized_at, version, updated_at, updated_by)
    on creditorrequest.request_message to app_runtime;

-- mensagem é imutável; única exceção: a anonimização (texto → nulo com anonymized_at, uma vez; o resto igual)
create or replace function creditorrequest.request_message_guard() returns trigger
    language plpgsql as
$$
declare
    volatile_columns text[] := array ['body_encrypted', 'anonymized_at', 'version', 'updated_at', 'updated_by'];
begin
    if tg_op = 'DELETE' then
        raise exception 'creditorrequest.request_message não admite exclusão' using errcode = '42501';
    end if;
    if old.anonymized_at is null and new.anonymized_at is not null and new.body_encrypted is null
        and (to_jsonb(new) - volatile_columns) = (to_jsonb(old) - volatile_columns) then
        return new;
    end if;
    raise exception 'mensagem do credor é imutável (só a anonimização a altera)' using errcode = '42501';
end
$$;
create trigger trg_request_message_guard before update or delete on creditorrequest.request_message
    for each row execute function creditorrequest.request_message_guard();

create table creditorrequest.request_document (
    id                    uuid          not null primary key,
    tenant_id             uuid          not null references organization.tenant (id),
    version               bigint        not null,
    created_at            timestamptz   not null,
    created_by            uuid,
    updated_at            timestamptz   not null,
    updated_by            uuid,
    request_id            uuid          not null,
    message_id            uuid          not null,
    creditor_id           uuid          not null,
    -- nulo depois de recusado, removido ou com a verificação esgotada (conteúdo apagado)
    file_key              varchar(512),
    -- o nome do arquivo pode trazer nome ou CPF: cifrado; nulo depois da anonimização
    file_name_encrypted   text,
    content_type          varchar(30)   not null,
    size_bytes            bigint        not null,
    sha256                varchar(64)   not null,
    status                varchar(15)   not null,
    verdict               varchar(15),
    engine                varchar(30),
    signature             varchar(200),
    attempts              integer       not null default 0,
    scanned_at            timestamptz,
    attached_evidence_id  uuid,
    attached_at           timestamptz,
    attached_by           uuid,
    constraint fk_request_document_request foreign key (request_id, creditor_id)
        references creditorrequest.request (id, creditor_id),
    constraint fk_request_document_message foreign key (message_id, request_id)
        references creditorrequest.request_message (id, request_id),
    constraint ck_request_document_type check (content_type in ('application/pdf', 'image/png', 'image/jpeg')),
    constraint ck_request_document_size check (size_bytes > 0),
    constraint ck_request_document_status check (status in ('PENDING_SCAN', 'AVAILABLE', 'REJECTED', 'FAILED',
                                                             'REMOVED')),
    constraint ck_request_document_verdict check (verdict is null or verdict in ('CLEAN', 'NOT_SCANNED', 'INFECTED')),
    constraint ck_request_document_pending check (status <> 'PENDING_SCAN' or (file_key is not null and verdict is null)),
    constraint ck_request_document_available check (status <> 'AVAILABLE'
        or (file_key is not null and verdict in ('CLEAN', 'NOT_SCANNED'))),
    constraint ck_request_document_rejected check (status <> 'REJECTED' or (file_key is null and verdict = 'INFECTED')),
    constraint ck_request_document_no_file check (status not in ('FAILED', 'REMOVED') or file_key is null),
    constraint ck_request_document_attached check ((attached_evidence_id is null) = (attached_at is null)
        and (attached_at is null) = (attached_by is null)),
    constraint ck_request_document_attached_available check (attached_evidence_id is null
        or status in ('AVAILABLE', 'REMOVED'))
);
create unique index uq_request_document_evidence on creditorrequest.request_document (tenant_id, attached_evidence_id)
    where attached_evidence_id is not null;
create index ix_request_document_request on creditorrequest.request_document (tenant_id, request_id, created_at);
create index ix_request_document_message on creditorrequest.request_document (tenant_id, message_id);
-- tetos diários do credor (documentos e bytes por credor e por dia)
create index ix_request_document_creditor_day on creditorrequest.request_document (tenant_id, creditor_id, created_at);
select shared.enable_tenant_rls('creditorrequest.request_document');
grant select, insert, update on creditorrequest.request_document to app_runtime;

-- metadados do documento são imutáveis; a situação só avança; a juntada vai de nula a preenchida uma vez
create or replace function creditorrequest.request_document_guard() returns trigger
    language plpgsql as
$$
begin
    if tg_op = 'DELETE' then
        raise exception 'creditorrequest.request_document não admite exclusão' using errcode = '42501';
    end if;
    if new.request_id <> old.request_id or new.message_id <> old.message_id or new.creditor_id <> old.creditor_id
        or new.content_type <> old.content_type or new.size_bytes <> old.size_bytes or new.sha256 <> old.sha256
        or new.tenant_id <> old.tenant_id or new.created_at <> old.created_at then
        raise exception 'metadados do documento do credor são imutáveis' using errcode = '42501';
    end if;
    -- o veredito da verificação, uma vez gravado, não muda (AQ-05)
    if (old.verdict is not null and new.verdict is distinct from old.verdict)
        or (old.engine is not null and new.engine is distinct from old.engine)
        or (old.signature is not null and new.signature is distinct from old.signature)
        or (old.scanned_at is not null and new.scanned_at is distinct from old.scanned_at) then
        raise exception 'veredito do documento do credor é imutável' using errcode = '42501';
    end if;
    -- disponível, o arquivo liberado não é trocado (só sai com a remoção)
    if old.status = 'AVAILABLE' and new.status = 'AVAILABLE' and new.file_key is distinct from old.file_key then
        raise exception 'arquivo do documento disponível é imutável' using errcode = '42501';
    end if;
    -- o nome só pode sair (anonimização), nunca mudar
    if new.file_name_encrypted is distinct from old.file_name_encrypted and new.file_name_encrypted is not null then
        raise exception 'nome do documento do credor é imutável' using errcode = '42501';
    end if;
    if old.status <> new.status and not (
        (old.status = 'PENDING_SCAN' and new.status in ('AVAILABLE', 'REJECTED', 'FAILED', 'REMOVED'))
            or (old.status in ('AVAILABLE', 'REJECTED', 'FAILED') and new.status = 'REMOVED')) then
        raise exception 'situação do documento do credor só avança' using errcode = '42501';
    end if;
    if old.attached_evidence_id is not null and (new.attached_evidence_id is distinct from old.attached_evidence_id
        or new.attached_at is distinct from old.attached_at or new.attached_by is distinct from old.attached_by) then
        raise exception 'juntada do documento do credor não muda' using errcode = '42501';
    end if;
    return new;
end
$$;
create trigger trg_request_document_guard before update or delete on creditorrequest.request_document
    for each row execute function creditorrequest.request_document_guard();

-- devedores já anonimizados (gravado pela reação ao DebtorAnonymized): o portal recusa mensagem nova numa contestação
-- de devedor anonimizado (decisão 1899). Só o id: nenhum dado pessoal.
create table creditorrequest.anonymized_debtor (
    tenant_id        uuid          not null references organization.tenant (id),
    debtor_id        uuid          not null,
    anonymized_at    timestamptz   not null,
    source_event_id  uuid          not null,
    primary key (tenant_id, debtor_id)
);
select shared.enable_tenant_rls('creditorrequest.anonymized_debtor');
grant select, insert on creditorrequest.anonymized_debtor to app_runtime;
