-- Desconto concedido uma única vez por componente (RC-01 da revisão do arquivo de baixas, decisão 1725): o desconto
-- fica concedido enquanto o pagamento que o concedeu não for estornado; o estorno de outra parcela não o desfaz, e a
-- nova quitação do título não o concede de novo (antes, o razão recusava o segundo DISCOUNT e o job ia para DEAD).
alter table negotiation.agreement_bucket add column discount_granted boolean not null default false;

-- desconto já concedido = há pagamento aplicado (não estornado) do acordo que lançou o desconto deste título e
-- componente (o mesmo que o LedgerPostingJob levou ao razão). Componente com desconto de 100% (payable = 0) num acordo
-- em curso NÃO está concedido: o desconto só sai na quitação do título inteiro. agreement_bucket tem RLS forçada:
-- preenchimento por assessoria (mesmo padrão da V0902 do settlement)
do $$
declare
    t record;
begin
    for t in select id from organization.tenant loop
        perform set_config('app.tenant_id', t.id::text, true);
        update negotiation.agreement_bucket b
        set discount_granted = true
        where b.discount > 0
          and exists (select 1
                        from negotiation.agreement_payment p
                        cross join lateral jsonb_array_elements(p.ledger_postings) l
                       where p.agreement_id = b.agreement_id
                         and p.status = 'APPLIED'
                         and (l ->> 'titleId')::uuid = b.title_id
                         and l ->> 'part' = b.part
                         and (l ->> 'discount')::numeric > 0);
    end loop;
    perform set_config('app.tenant_id', '', true);
end
$$;
