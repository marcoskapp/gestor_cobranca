-- Portal do credor, Portal 2 (ficha do título, "Pagamentos que você informou"; decisão 1920): ligação do informe do
-- credor (canal CREDITOR_PORTAL) aos títulos que ele cobre, por id. O informe guarda os números em texto
-- (creditor_title_numbers, V0812), e a ficha precisava procurar o número na janela dos últimos informes; com a ligação,
-- a consulta por título é indexada e completa.
--
-- Gravada no informe (CreditorPaymentService#report), com os títulos já resolvidos na conferência — nunca a partir do
-- pedido. Append-only: o informe não muda de títulos. Sem dado pessoal: só ids.
create table payment.creditor_report_title (
    id         uuid        not null primary key,
    tenant_id  uuid        not null references organization.tenant (id),
    version    bigint      not null,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    payment_id uuid        not null references payment.payment (id),
    title_id   uuid        not null,
    constraint uq_creditor_report_title unique (payment_id, title_id)
);
-- informes de um título (ficha do título no portal do credor)
create index ix_creditor_report_title_title on payment.creditor_report_title (tenant_id, title_id);
select shared.enable_tenant_rls('payment.creditor_report_title');
revoke update, delete on payment.creditor_report_title from app_runtime;

-- Informes já gravados: os números do informe casados com os títulos do mesmo credor. payment tem RLS forçada e o
-- Flyway roda como app_owner: o preenchimento percorre as assessorias com o tenant da transação (decisão 849). Número
-- que não casa (título anonimizado depois do informe) fica sem ligação, como o informe já mostrava.
do $$
declare
    t record;
begin
    for t in select id from organization.tenant loop
        perform set_config('app.tenant_id', t.id::text, true);
        insert into payment.creditor_report_title (id, tenant_id, version, created_at, updated_at, payment_id, title_id)
        select gen_random_uuid(), p.tenant_id, 0, p.created_at, p.created_at, p.id, d.id
          from payment.payment p
          cross join lateral unnest(string_to_array(p.creditor_title_numbers, ',')) as n(number)
          join debt.debt_title d
            on d.tenant_id = p.tenant_id and d.creditor_id = p.creditor_id and d.external_id = n.number
         where p.informed_channel = 'CREDITOR_PORTAL' and p.creditor_title_numbers is not null
        on conflict (payment_id, title_id) do nothing;
    end loop;
    perform set_config('app.tenant_id', '', true);
end
$$;
