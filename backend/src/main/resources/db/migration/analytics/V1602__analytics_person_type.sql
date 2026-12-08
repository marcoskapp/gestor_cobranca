-- =============================================================================
-- Corte PF/PJ dos painéis de carteira, recuperação e conversão (qualificação do devedor PJ, F2.3b-2; decisão 1983;
-- docs/negocio/indicadores.md §2–§4 e docs/tecnico/desenho/analytics.md §3).
--
-- Os snapshots ganham o tipo de pessoa do devedor no grão (INDIVIDUAL ou COMPANY; MEI conta como pessoa jurídica pelo
-- cadastro, decisão 1987). É o tipo atual do cadastro (no caso, o espelho mantido pelo collection): o histórico é
-- reclassificado a cada refresh. Nulo = não informado: na prática, recebimento avulso sem devedor nem acordo. É uma
-- categoria do cadastro, sem nada que identifique o devedor.
--
-- As colunas são recalculadas no próximo refresh (R__analytics_contract.sql); até lá ficam nulas e os painéis mostram
-- tudo em "Não informado" (o "Dados até…" do painel continua valendo).
-- =============================================================================

alter table analytics.recovery_daily
    add column person_type varchar(20),
    add constraint ck_recovery_daily_person_type check (person_type in ('INDIVIDUAL', 'COMPANY'));

alter table analytics.agreement_cohort
    add column person_type varchar(20),
    add constraint ck_agreement_cohort_person_type check (person_type in ('INDIVIDUAL', 'COMPANY'));

alter table analytics.portfolio_position
    add column person_type varchar(20),
    add constraint ck_portfolio_position_person_type check (person_type in ('INDIVIDUAL', 'COMPANY'));

alter table analytics.case_position
    add column person_type varchar(20),
    add constraint ck_case_position_person_type check (person_type in ('INDIVIDUAL', 'COMPANY'));
