-- =============================================================================
-- Devolução de produto alegada pelo devedor, fase A (decisões 1850–1858): o devedor contesta no portal com o motivo
-- "Produto ou serviço com problema" e informa os dados estruturados (nota fiscal, data do recebimento, o que pede e
-- valor afetado). O relato livre continua sendo a observação do pedido (fica só no portal).
-- =============================================================================

alter table portal.service_request
    drop constraint ck_service_request_dispute_type,
    add constraint ck_service_request_dispute_type check (dispute_type is null
        or (reason = 'DISPUTE' and dispute_type in ('NOT_RECOGNIZED', 'ALREADY_PAID', 'WRONG_AMOUNT',
                                                    'PRODUCT_OR_SERVICE', 'OTHER')));

alter table portal.service_request
    add column product_invoice_encrypted    varchar(512),
    add column product_received_on date,
    add column product_request     varchar(20),
    add column product_amount      numeric(19, 2);

alter table portal.service_request
    add constraint ck_service_request_product check (
        (product_invoice_encrypted is null and product_received_on is null and product_request is null and product_amount is null)
        or (dispute_type = 'PRODUCT_OR_SERVICE' and product_request in ('RETURN', 'EXCHANGE', 'REPAIR', 'DISCOUNT')
            and (product_amount is null or product_amount > 0)));
