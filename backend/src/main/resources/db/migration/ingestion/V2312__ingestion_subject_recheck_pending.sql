-- =============================================================================
-- Reconferência adiada pendente (SEG-20261202-18, decisão 1790): o lote encerrado como falho sem a reconferência do
-- titular anonimizado (decisão 1626) guarda desde quando espera por ela; o job que a faz limpa a marca. A varredura
-- diária de rearme enfileira job novo para o lote marcado cujo job esgotou as tentativas. Índice parcial, quase vazio
-- (só os lotes com a reconferência pendente), por assessoria (RLS) e ordenado pela data.
-- =============================================================================

alter table ingestion.import_batch
    add column subject_recheck_pending_since timestamptz,
    add constraint ck_import_batch_subject_recheck_pending
        check (subject_recheck_pending_since is null or status = 'FAILED');

create index ix_import_batch_subject_recheck_pending
    on ingestion.import_batch (tenant_id, subject_recheck_pending_since)
    where subject_recheck_pending_since is not null;
