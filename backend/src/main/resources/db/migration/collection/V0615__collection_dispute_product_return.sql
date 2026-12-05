-- =============================================================================
-- Devolução de produto alegada pelo devedor, fase B (decisões 1860–1863): etapa "aguardando devolução" na
-- contestação de produto ou serviço. Depois do aceite do credor, a assessoria aguarda o produto até o prazo; vencido,
-- o sistema só sinaliza (return_overdue) e uma pessoa confirma se houve devolução antes de resolver; a desistência
-- da contestação encerra a espera (CANCELLED, decisão 1866).
-- =============================================================================

alter table collection.dispute
    add column return_status      varchar(20),
    add column return_due_date    date,
    add column return_overdue     boolean,
    add column return_received_on date,
    add column return_closed_at   timestamptz,
    add column return_closed_by   uuid;

alter table collection.dispute
    add constraint ck_dispute_return_status check (return_status is null
        or return_status in ('AWAITING', 'RECEIVED', 'NOT_RETURNED', 'CANCELLED')),
    -- etapa só na contestação de produto; prazo e sinal de vencido andam com a situação
    add constraint ck_dispute_return_type check (return_status is null or type = 'PRODUCT_OR_SERVICE'),
    add constraint ck_dispute_return_fields check (
        (return_status is null and return_due_date is null and return_overdue is null and return_received_on is null
            and return_closed_at is null and return_closed_by is null)
        or (return_status = 'AWAITING' and return_due_date is not null and return_overdue is not null
            and return_received_on is null and return_closed_at is null and return_closed_by is null)
        or (return_status = 'RECEIVED' and return_due_date is not null and return_overdue is not null
            and return_received_on is not null and return_closed_at is not null and return_closed_by is not null)
        or (return_status in ('NOT_RETURNED', 'CANCELLED') and return_due_date is not null and return_overdue is not null
            and return_received_on is null and return_closed_at is not null and return_closed_by is not null));

-- tarefa diária: devoluções aguardadas com prazo vencido ainda não sinalizadas
create index ix_dispute_return_awaiting on collection.dispute (tenant_id, return_due_date)
    where return_status = 'AWAITING' and return_overdue = false;
