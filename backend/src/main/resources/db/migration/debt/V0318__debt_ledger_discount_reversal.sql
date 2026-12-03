-- Estorno do desconto junto com o estorno do pagamento que o concedeu (decisão do responsável de 02/12/2026, item 4):
-- novo tipo de lançamento DISCOUNT_REVERSAL (débito ao devedor, positivo), que espelha o DISCOUNT referenciado ao
-- pagamento do acordo. O saldo do título volta inteiro.
alter table debt.title_ledger_entry drop constraint ck_title_ledger_type;
alter table debt.title_ledger_entry add constraint ck_title_ledger_type
    check (entry_type in ('OPENING', 'CHARGE', 'ADJUSTMENT', 'DISCOUNT', 'WRITE_OFF', 'PAYMENT', 'REVERSAL',
                          'DISCOUNT_REVERSAL'));
alter table debt.title_ledger_entry drop constraint ck_title_ledger_sign;
alter table debt.title_ledger_entry add constraint ck_title_ledger_sign check (
    (entry_type in ('OPENING', 'CHARGE', 'REVERSAL', 'DISCOUNT_REVERSAL') and amount > 0)
    or (entry_type in ('DISCOUNT', 'WRITE_OFF', 'PAYMENT') and amount < 0)
    or (entry_type = 'ADJUSTMENT' and amount <> 0));
