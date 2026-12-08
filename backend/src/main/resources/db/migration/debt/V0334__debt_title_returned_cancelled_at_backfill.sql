-- =============================================================================
-- Debt: preenchimento de returned_at/cancelled_at e validação dos checks da V0333 (decisão 2021; debt.md §22).
-- Parte 2 de 2, em transação própria: o UPDATE só trava as linhas devolvidas ou canceladas (quem regravar uma delas
-- espera o tempo do preenchimento) e o VALIDATE usa SHARE UPDATE EXCLUSIVE, que não bloqueia leituras nem gravações
-- dos títulos. Por isso o preenchimento fica aqui e não na V0333, cuja trava exclusiva do ALTER TABLE duraria o UPDATE
-- inteiro.
--
-- Fonte do instante (SEG-20261208-23): a auditoria da transição — `debt_title.returned` e `debt_title.cancelled`
-- (DebtTitleService; os únicos caminhos que levam o título a RETURNED ou CANCELLED, desde a primeira versão do módulo).
-- updated_at só como reserva, para título sem o registro (ex.: trilha expurgada pela retenção): nesse caso o dia pode
-- ser posterior ao real, se o título foi regravado depois da transição. A trilha e o título têm RLS forçado: o
-- preenchimento anda assessoria por assessoria (decisão 849). A tabela não tem gatilho de updated_at: o preenchimento
-- não o altera.
-- =============================================================================
set local lock_timeout = '5s';

do $$
declare
    t record;
begin
    for t in select id from organization.tenant loop
        perform set_config('app.tenant_id', t.id::text, true);
        update debt.debt_title d
           set returned_at = coalesce((select max(a.occurred_at)
                                         from shared.audit_event a
                                        where a.tenant_id = d.tenant_id
                                          and a.entity_type = 'debt_title'
                                          and a.entity_id = d.id
                                          and a.action = 'debt_title.returned'), d.updated_at)
         where d.tenant_id = t.id and d.status = 'RETURNED' and d.returned_at is null;
        update debt.debt_title d
           set cancelled_at = coalesce((select max(a.occurred_at)
                                          from shared.audit_event a
                                         where a.tenant_id = d.tenant_id
                                           and a.entity_type = 'debt_title'
                                           and a.entity_id = d.id
                                           and a.action = 'debt_title.cancelled'), d.updated_at)
         where d.tenant_id = t.id and d.status = 'CANCELLED' and d.cancelled_at is null;
    end loop;
    perform set_config('app.tenant_id', '', true);
end
$$;

alter table debt.debt_title validate constraint ck_debt_title_returned_at;
alter table debt.debt_title validate constraint ck_debt_title_cancelled_at;
