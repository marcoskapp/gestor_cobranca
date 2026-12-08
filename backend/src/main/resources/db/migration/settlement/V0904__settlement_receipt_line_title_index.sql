-- Portal do credor, Portal 2 (consulta de títulos; ADR 0017): os movimentos de um título na ficha do título
-- (CreditorSettlementUseCases#titleMovements) — linhas do título no credor, da mais recente à mais antiga.
-- O índice é na linha (receipt_line.title_id é sempre preenchido; receipt.title_id fica nulo nos recebimentos de
-- acordo, decisão 1909). Tabela append-only e pequena antes da produção: criação simples, sem concurrently.
create index ix_receipt_line_title on settlement.receipt_line (tenant_id, title_id, creditor_id, occurred_on desc);
