-- =============================================================================
-- Varredura de lotes parados (SEG-20261202-05, decisão 1627): lotes recebidos ou em processamento por data da última
-- atualização. Índice parcial, quase vazio (só os lotes abertos), por assessoria (RLS) e ordenado pela data.
-- =============================================================================

create index ix_import_batch_open_updated on ingestion.import_batch (tenant_id, updated_at)
    where status in ('RECEIVED', 'VALIDATING', 'PROCESSING');
