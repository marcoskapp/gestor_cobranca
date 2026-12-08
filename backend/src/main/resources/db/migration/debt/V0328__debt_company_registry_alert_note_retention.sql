-- =============================================================================
-- Debt: retenção do motivo da dispensa dos alertas da Receita (SEG-20261207-03, decisão 1902; debt.md §17.2).
--
-- O motivo (texto livre) é apagado 12 meses depois da dispensa pelo agendamento diário; o alerta fechado continua com
-- a situação e a data dispensadas, que impedem o mesmo fato de reabrir o alerta (decisão 1772), e com quem dispensou.
-- dismiss_note_purged_at marca quando o motivo saiu: dispensa sempre tem o motivo ou a data em que ele foi apagado.
-- =============================================================================
alter table debt.company_registry_alert add column dismiss_note_purged_at timestamptz;

alter table debt.company_registry_alert drop constraint ck_company_registry_alert_dismiss;
alter table debt.company_registry_alert add constraint ck_company_registry_alert_dismiss check (
    (closed_reason is distinct from 'DISMISSED'
        or (closed_by is not null and ((dismiss_note is not null) <> (dismiss_note_purged_at is not null))))
    and (closed_reason = 'DISMISSED' or (dismiss_note is null and dismiss_note_purged_at is null)));

create index ix_company_registry_alert_note_retention on debt.company_registry_alert (tenant_id, closed_at)
    where dismiss_note is not null;
