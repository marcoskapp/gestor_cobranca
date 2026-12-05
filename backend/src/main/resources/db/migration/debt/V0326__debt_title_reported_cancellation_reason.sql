-- =============================================================================
-- Motivo do cancelamento informado pelo credor na carga (devolução B2B fase B3, decisão 1870): coluna opcional
-- `motivo_cancelamento` do layout, gravada no título suspenso por "credor informou cancelamento"
-- (suspension_reason_code = 'CREDITOR_REPORTED_CANCELLED') e limpa com as demais colunas da suspensão. Mesmos códigos
-- do motivo padronizado do cancelamento (decisão 1856). Só classificação, sem efeito financeiro.
--
-- Expand/contract como a V0314: o check só confere os valores. A coerência com a suspensão (motivo só com
-- CREDITOR_REPORTED_CANCELLED) fica no domínio — uma instância antiga, que não conhece a coluna, ao tirar o título da
-- suspensão limpa suspension_reason_code mas não esta coluna, e teria a transação recusada; a leitura sempre parte do
-- motivo da suspensão.
-- =============================================================================

alter table debt.debt_title
    add column reported_cancellation_reason_code varchar(30);

alter table debt.debt_title
    add constraint ck_debt_title_reported_cancellation_reason check (reported_cancellation_reason_code is null
        or reported_cancellation_reason_code in ('PRODUCT_RETURN', 'PAID_TO_CREDITOR', 'REGISTRATION_ERROR',
                                                 'CREDITOR_AGREEMENT', 'DISPUTE_UPHELD', 'OTHER')) not valid;
-- validado na V0327, em transação própria (debt_title é grande: o check aqui não varre a tabela sob lock exclusivo)
