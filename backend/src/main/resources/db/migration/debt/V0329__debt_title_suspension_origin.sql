-- Portal do credor, Portal 2 (consulta de títulos; decisão 1904): quem pediu a suspensão do título, codificado, para a
-- situação "Suspenso a pedido do credor" × "Cobrança suspensa pela assessoria" sem ler o texto do motivo.
--
-- Gravada pelo debt na transição para SUSPENDED a partir do tipo do ator (DebtTitleService#suspensionOrigin): carga do
-- credor (sistema) → CREDITOR_IMPORT, API pública (integração) → CREDITOR_API, pessoa da assessoria → AGENCY;
-- CREDITOR_PORTAL fica reservado à suspensão pelo credor no portal (Portal 3). Toda saída de SUSPENDED a limpa.
--
-- Títulos já suspensos: com o motivo codificado da carga (suspension_reason_code, V0314) → CREDITOR_IMPORT; os demais →
-- AGENCY. O texto do motivo nunca é convertido em código (como na V0314, decisão 1579): a suspensão antiga pela carga
-- sem motivo codificado (situação "suspenso"/"contestado") aparece ao credor como suspensa pela assessoria até sair de
-- SUSPENDED — o sistema não está em produção e o sandbox é recriado.
--
-- Expand/contract (como a V0314): coluna anulável e check só dos valores; a coerência com o status fica para uma
-- migration de contract depois que todas as instâncias gravarem a origem. A leitura filtra pelo status.
alter table debt.debt_title
    add column suspension_origin varchar(20),
    add constraint ck_debt_title_suspension_origin
        check (suspension_origin is null
            or suspension_origin in ('CREDITOR_IMPORT', 'CREDITOR_API', 'AGENCY', 'CREDITOR_PORTAL'));

-- debt_title tem RLS forçada e o Flyway roda como app_owner: sem app.tenant_id o update não enxerga nenhuma linha. O
-- preenchimento percorre as assessorias definindo o tenant da transação, como a V0304 (decisão 849).
do $$
declare
    t record;
begin
    for t in select id from organization.tenant loop
        perform set_config('app.tenant_id', t.id::text, true);
        update debt.debt_title
           set suspension_origin = case when suspension_reason_code is not null then 'CREDITOR_IMPORT' else 'AGENCY' end
         where status = 'SUSPENDED';
    end loop;
    perform set_config('app.tenant_id', '', true);
end
$$;
