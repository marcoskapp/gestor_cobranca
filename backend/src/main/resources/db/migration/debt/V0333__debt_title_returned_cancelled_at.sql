-- =============================================================================
-- Debt: instante da devolução e do cancelamento do título (ficha "Devedor" do portal do credor, ADR 0020;
-- docs/tecnico/desenho/debt.md §22, decisão 2021). Parte 1 de 2 (expand).
--
-- A ficha corta os fatos no dia da devolução quando todos os títulos do devedor foram devolvidos ao credor, e mostra o
-- dia do cancelamento e da devolução na linha do tempo. Até aqui o único dado era updated_at, que qualquer gravação
-- posterior (anonimização, correção de cadastro, carga) empurra: o corte andaria para frente e mostraria fatos de
-- depois da devolução. As colunas novas são gravadas só pela transição (DebtTitle#returnToCreditor/#cancel) e nunca
-- mudam depois (os dois status são finais).
--
-- Expand/contract: só colunas anuláveis e checks de IMPLICAÇÃO (a data só existe no status final), que a versão
-- anterior da aplicação — que não conhece as colunas e devolve ou cancela sem preenchê-las — não viola. A igualdade
-- (status final ⇒ data preenchida) fica para a migration de contract, depois da troca concluída (pendência em
-- debt.md §22). Até lá a leitura usa coalesce(returned_at, updated_at) / coalesce(cancelled_at, updated_at).
--
-- Os checks entram NOT VALID (só valem para as gravações novas; nada a varrer aqui): o preenchimento das linhas
-- existentes e o VALIDATE ficam na V0334, em transação própria, para que a trava exclusiva do ALTER TABLE desta
-- migration dure só o tempo do catálogo. lock_timeout: se a tabela estiver ocupada, a migration falha logo (e a
-- implantação é repetida) em vez de enfileirar todas as leituras e gravações dos títulos atrás dela.
-- =============================================================================
set local lock_timeout = '5s';

alter table debt.debt_title
    add column returned_at timestamptz,
    add column cancelled_at timestamptz,
    add constraint ck_debt_title_returned_at check (returned_at is null or status = 'RETURNED') not valid,
    add constraint ck_debt_title_cancelled_at check (cancelled_at is null or status = 'CANCELLED') not valid;
