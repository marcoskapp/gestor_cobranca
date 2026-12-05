-- =============================================================================
-- Devolução de produto alegada pelo devedor, fase A (decisões 1850–1858):
--  * dados estruturados da alegação na contestação "Produto ou serviço" (nota fiscal de origem, data do
--    recebimento, o que o devedor pede e valor afetado) — só nesse tipo;
--  * reincidência: contestação de produto do mesmo credor, da mesma empresa (raiz do CNPJ), julgada improcedente
--    nos últimos 90 dias (alerta ao supervisor, sem bloqueio);
--  * desfecho comercial na resposta do credor (recusa, devolução aceita, troca ou reparo, abatimento, cancelamento ou
--    nota de crédito), com o valor do abatimento e o prazo da devolução.
-- =============================================================================

alter table collection.dispute
    add column product_invoice_encrypted varchar(512),
    add column product_received_on  date,
    add column product_request      varchar(20),
    add column product_amount       numeric(19, 2),
    add column repeat_of_dispute_id uuid references collection.dispute (id);

alter table collection.dispute
    add constraint ck_dispute_product_request check (product_request is null
        or product_request in ('RETURN', 'EXCHANGE', 'REPAIR', 'DISCOUNT')),
    add constraint ck_dispute_product_amount check (product_amount is null or product_amount > 0),
    -- dados do produto só com o pedido do devedor (mesma garantia de portal.service_request)
    add constraint ck_dispute_product_needs_request check (product_request is not null
        or (product_invoice_encrypted is null and product_received_on is null and product_amount is null)),
    add constraint ck_dispute_product_type check (type = 'PRODUCT_OR_SERVICE'
        or (product_invoice_encrypted is null and product_received_on is null and product_request is null
            and product_amount is null and repeat_of_dispute_id is null));

-- supervisão: contestações abertas marcadas como reincidentes
create index ix_dispute_repeat_open on collection.dispute (tenant_id, creditor_id)
    where repeat_of_dispute_id is not null and status in ('OPEN', 'UNDER_REVIEW');
-- reincidência: improcedentes de produto por credor e data da resolução
create index ix_dispute_product_rejected on collection.dispute (tenant_id, creditor_id, resolved_at)
    where type = 'PRODUCT_OR_SERVICE' and outcome = 'REJECTED';

alter table collection.dispute_creditor_response
    add column commercial_outcome varchar(30),
    add column outcome_amount     numeric(19, 2),
    add column return_due_date    date;

alter table collection.dispute_creditor_response
    add constraint ck_dispute_response_commercial_outcome check (commercial_outcome is null
        or commercial_outcome in ('REFUSED', 'RETURN_ACCEPTED', 'EXCHANGE_OR_REPAIR', 'DISCOUNT', 'CANCELLATION')),
    add constraint ck_dispute_response_outcome_amount check (
        (commercial_outcome = 'DISCOUNT' and outcome_amount is not null and outcome_amount > 0)
        or (commercial_outcome is distinct from 'DISCOUNT' and outcome_amount is null)),
    add constraint ck_dispute_response_return_due check (return_due_date is null or commercial_outcome = 'RETURN_ACCEPTED');
