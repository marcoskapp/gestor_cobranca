-- Debt: marca da primeira conferência do estado guardado da qualificação com a base legal vigente (F2.3c-2;
-- decisões 2057 e 2059; docs/tecnico/desenho/debt.md §17.4). Sem a marca, o resumo guardado não vale como critério
-- de fila: a base legal registrada (de novo ou pela primeira vez) zera a marca e a conferência diária seguinte a
-- grava ao terminar.
alter table debt.company_qualification_settings add column states_reconciled_at timestamptz;
