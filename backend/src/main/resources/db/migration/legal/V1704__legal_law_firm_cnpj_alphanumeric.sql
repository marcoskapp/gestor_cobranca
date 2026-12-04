-- =============================================================================
-- Legal: CNPJ do escritório parceiro aceita o formato alfanumérico (issue #41, decisão 1778; Receita, desde
-- 31/07/2026). A forma gravada é a canônica do Document: 12 caracteres [0-9A-Z] em maiúsculas e 2 dígitos
-- verificadores. CNPJs numéricos já gravados continuam válidos.
-- =============================================================================
alter table legal.law_firm drop constraint ck_law_firm_cnpj;
alter table legal.law_firm add constraint ck_law_firm_cnpj check (cnpj ~ '^[0-9A-Z]{12}[0-9]{2}$');
