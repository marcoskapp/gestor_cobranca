-- =============================================================================
-- Valida o check do motivo do cancelamento informado pelo credor, criado NOT VALID na migration anterior (devolução
-- B2B fase B3), em transação própria: a varredura usa lock que não bloqueia leituras nem gravações dos títulos.
-- =============================================================================
alter table debt.debt_title validate constraint ck_debt_title_reported_cancellation_reason;
