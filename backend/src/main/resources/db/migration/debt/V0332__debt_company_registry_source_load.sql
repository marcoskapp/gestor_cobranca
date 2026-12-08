-- =============================================================================
-- Debt: carga da base do CNPJ de onde veio cada verificação automática e cada alerta da Receita (qualificação PJ,
-- F2.3a; docs/tecnico/desenho/debt.md §17, decisão 1967, AQ-02).
--
-- A plataforma pode voltar ao mês anterior: a carga do mês descartado nunca volta a valer, e a Receita pode republicar
-- o mesmo mês como carga nova. O mês sozinho não distingue as duas; a carga (id em companyregistry.snapshot) sim.
-- As leituras deixam de fora o que veio de carga descartada (lista viva no companyregistry, poucas linhas): nada é
-- apagado nem marcado aqui, o histórico mostra a verificação como de mês descartado.
--
-- Preenchimento das linhas existentes: até aqui cada mês tinha uma carga só (unicidade do mês em snapshot), então a
-- carga é a do mesmo mês. As tabelas têm RLS forçado: o preenchimento anda assessoria por assessoria. Em banco novo
-- esta migration roda antes da do companyregistry (faixa V27xx) e as tabelas estão vazias: nada a preencher.
-- =============================================================================
alter table debt.company_verification add column source_load_id uuid;
alter table debt.company_registry_alert add column source_load_id uuid;

do $$
declare
    t record;
begin
    if to_regclass('companyregistry.snapshot') is null then
        return;
    end if;
    for t in select id from organization.tenant loop
        perform set_config('app.tenant_id', t.id::text, true);
        update debt.company_verification v
           set source_load_id = s.id
          from companyregistry.snapshot s
         where v.tenant_id = t.id and v.origin = 'AUTOMATIC' and v.source_load_id is null
           and s.reference_month = v.source_snapshot;
        update debt.company_registry_alert a
           set source_load_id = s.id
          from companyregistry.snapshot s
         where a.tenant_id = t.id and a.source_load_id is null and s.reference_month = a.source_snapshot;
    end loop;
    perform set_config('app.tenant_id', '', true);
end
$$;

-- automática sempre com a carga; manual nunca (falha aqui se alguma linha ficou sem carga)
alter table debt.company_verification add constraint ck_company_verification_source_load check (
    (origin = 'AUTOMATIC') = (source_load_id is not null));
alter table debt.company_registry_alert alter column source_load_id set not null;

-- uma automática por devedor e carga (o mês republicado é carga nova; SEG-20261204-49)
drop index debt.uq_company_verification_automatic;
create unique index uq_company_verification_automatic
    on debt.company_verification (tenant_id, debtor_id, source_load_id)
    where origin = 'AUTOMATIC';
-- varredura dos alertas de carga descartada
create index ix_company_registry_alert_load on debt.company_registry_alert (tenant_id, source_load_id)
    where status = 'OPEN';
