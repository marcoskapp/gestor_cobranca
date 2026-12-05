-- =============================================================================
-- Motivo padronizado do cancelamento do título (decisão 1856): código além do texto livre, para indicadores e
-- relatórios. Só classificação — sem efeito em comissão ou repasse. Cancelamentos anteriores ficam sem código.
-- =============================================================================

alter table debt.debt_title
    add column cancellation_reason_code varchar(30);

alter table debt.debt_title
    add constraint ck_debt_title_cancellation_reason check (cancellation_reason_code is null
        or (status = 'CANCELLED' and cancellation_reason_code in ('PRODUCT_RETURN', 'PAID_TO_CREDITOR',
                                                                  'REGISTRATION_ERROR', 'CREDITOR_AGREEMENT',
                                                                  'DISPUTE_UPHELD', 'OTHER'))) not valid;
-- validado na V0325, em transação própria (debt_title é grande: o check aqui não varre a tabela sob lock exclusivo)
