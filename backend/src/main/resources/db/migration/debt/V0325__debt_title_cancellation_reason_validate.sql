-- =============================================================================
-- Valida o check do motivo padronizado do cancelamento criado NOT VALID na migration anterior (decisão 1856), em
-- transação própria: a varredura usa lock que não bloqueia leituras nem gravações dos títulos.
-- =============================================================================
alter table debt.debt_title validate constraint ck_debt_title_cancellation_reason;
