-- =============================================================================
-- Reconferência do titular anonimizado no encerramento do lote da carga (SEG-20261130-05, decisão 1625): o ingestion
-- pede ao debt os títulos do credor cujos devedores foram anonimizados desde o início do lote (com folga). Índice
-- parcial só dos anonimizados, por assessoria e data da anonimização — a consulta roda a cada lote encerrado.
-- =============================================================================

create index ix_debtor_anonymized_at on debt.debtor (tenant_id, anonymized_at) where status = 'ANONYMIZED';
