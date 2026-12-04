-- =============================================================================
-- Debt: nova passada da troca dos identificadores de título e contrato de titulares anonimizados (issue #41,
-- decisão 1778). Desde a fatia A, Document.maskIfDocument também reconhece o CNPJ alfanumérico embutido no
-- identificador; titulares anonimizados antes disso podem ter ficado com ele em claro. O job já existente
-- (debt.external-id-anonymization, V0316) é idempotente: só troca o que ainda não foi trocado. Uma vez por assessoria.
-- =============================================================================
insert into shared.processing_job (id, tenant_id, type, payload, status, priority, run_at, attempts, dedup_key, created_at)
select gen_random_uuid(), t.id, 'debt.external-id-anonymization', '{}'::jsonb, 'PENDING', 0, now(), 0,
       'debt.external-id-anonymization:v2', now()
  from organization.tenant t;
