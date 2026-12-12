-- =============================================================================
-- Collection — critério de fila pela situação da empresa devedora (F2.3c-2; decisões 2051 e 2059–2064;
-- docs/tecnico/desenho/collection.md §3.1; SEG-20261209-04 a -13):
--  * debtor_company_status: cópia do resumo guardado da qualificação do devedor PJ (debt, ADR 0021), relida pela
--    porta do debt depois do evento DebtorQualificationChanged; nula para pessoa física, sem base legal, antes da
--    primeira conferência e em caso encerrado. Só o roteamento lê (nunca vai para CaseView, eventos ou analytics);
--  * queue_restricted: o caso está numa fila com o critério (fila restrita): a fila e o caso não aparecem a quem não
--    tem DEBTOR_QUALIFY_VIEW;
--  * queue.company_statuses: resumos aceitos pela fila, separados por vírgula (nulo = não restringe).
-- Sem preenchimento aqui: o collection relê tudo quando o debt avisa que o resumo passou a valer (primeira
-- conferência diária da assessoria).
-- =============================================================================

alter table collection.collection_case
    add column debtor_company_status varchar(20),
    add column queue_restricted      boolean not null default false,
    add constraint ck_case_debtor_company_status
        check (debtor_company_status in ('ALERT', 'VERIFIED', 'PARTIAL', 'NOT_VERIFIED'));

alter table collection.queue
    add column company_statuses varchar(60),
    add constraint ck_queue_company_statuses check (company_statuses is null or company_statuses
        ~ '^(ALERT|VERIFIED|PARTIAL|NOT_VERIFIED)(,(ALERT|VERIFIED|PARTIAL|NOT_VERIFIED)){0,3}$');
