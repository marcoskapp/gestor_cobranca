-- =============================================================================
-- Devolução de produto B2B, fase C1 (decisões 1876–1882): a pessoa do credor informa, no portal, se recebeu (ou não) o
-- produto devolvido numa contestação que aguarda a devolução. A declaração não tem efeito (decisão 1861: encerrar a
-- espera é sempre uma pessoa da assessoria): vira pendência, e a pessoa confirma (encerra a espera com a data
-- declarada) ou recusa com um motivo que o credor vê. Nova declaração substitui a aberta (SUPERSEDED); o registro
-- direto da devolução pela assessoria também. A observação do credor e o motivo da recusa ficam cifrados.
-- =============================================================================

-- início da espera: limite inferior da data declarada (esperas abertas antes desta versão usam a abertura da contestação)
alter table collection.dispute
    add column return_awaited_on date;

create table collection.dispute_return_report (
    id                       uuid         not null primary key,
    tenant_id                uuid         not null references organization.tenant (id),
    version                  bigint       not null,
    created_at               timestamptz  not null,
    created_by               uuid,
    updated_at               timestamptz  not null,
    updated_by               uuid,
    dispute_id               uuid         not null references collection.dispute (id),
    creditor_id              uuid         not null,
    outcome                  varchar(20)  not null,
    reported_on              date,
    reported_at              timestamptz  not null,
    reported_by              uuid         not null,
    note_encrypted           varchar(8000),
    -- prazo da espera quando o credor declarou: espera prorrogada ou encerrada depois não aceita a confirmação
    return_due_date          date         not null,
    status                   varchar(20)  not null,
    decided_at               timestamptz,
    decided_by               uuid,
    decline_reason_encrypted varchar(4000),
    constraint ck_dispute_return_report_outcome check (outcome in ('RECEIVED', 'NOT_RECEIVED')),
    -- a data do recebimento existe só em "recebi"
    constraint ck_dispute_return_report_reported_on check ((outcome = 'RECEIVED') = (reported_on is not null)),
    constraint ck_dispute_return_report_status check (status in ('OPEN', 'CONFIRMED', 'DECLINED', 'SUPERSEDED')),
    constraint ck_dispute_return_report_decided check ((status = 'OPEN') = (decided_at is null)
        and (decided_at is null) = (decided_by is null)),
    constraint ck_dispute_return_report_decline check ((status = 'DECLINED') = (decline_reason_encrypted is not null))
);
-- nunca duas declarações abertas na mesma contestação
create unique index uq_dispute_return_report_open on collection.dispute_return_report (tenant_id, dispute_id)
    where status = 'OPEN';
-- pendência da assessoria (declarações a confirmar)
create index ix_dispute_return_report_pending on collection.dispute_return_report (tenant_id, reported_at)
    where status = 'OPEN';
create index ix_dispute_return_report_dispute on collection.dispute_return_report (tenant_id, dispute_id, reported_at);
select shared.enable_tenant_rls('collection.dispute_return_report');

-- o que o credor declarou é imutável; só a decisão muda, uma vez
create or replace function collection.dispute_return_report_guard() returns trigger
    language plpgsql as
$$
begin
    if tg_op = 'DELETE' then
        raise exception 'collection.dispute_return_report não admite exclusão' using errcode = '42501';
    end if;
    if old.status <> 'OPEN' then
        raise exception 'declaração de recebimento já decidida não pode ser alterada' using errcode = '42501';
    end if;
    if new.dispute_id <> old.dispute_id or new.creditor_id <> old.creditor_id or new.outcome <> old.outcome
        or new.reported_on is distinct from old.reported_on or new.reported_at <> old.reported_at
        or new.reported_by <> old.reported_by or new.note_encrypted is distinct from old.note_encrypted
        or new.return_due_date <> old.return_due_date then
        raise exception 'conteúdo da declaração de recebimento é imutável' using errcode = '42501';
    end if;
    return new;
end
$$;
create trigger trg_dispute_return_report_guard before update or delete on collection.dispute_return_report
    for each row execute function collection.dispute_return_report_guard();

-- origem do encerramento da espera: "declarado pelo credor, confirmado por <pessoa>"
alter table collection.dispute
    add column return_closed_report_id uuid references collection.dispute_return_report (id),
    add constraint ck_dispute_return_closed_report check (return_closed_report_id is null
        or return_status in ('RECEIVED', 'NOT_RETURNED'));

grant select, insert, update on collection.dispute_return_report to app_runtime;
revoke delete on collection.dispute_return_report from app_runtime;
