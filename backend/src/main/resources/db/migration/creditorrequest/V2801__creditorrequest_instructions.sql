-- =============================================================================
-- creditorrequest, Portal 3 corte mínimo (instruções do credor à assessoria; ADR 0018; docs/tecnico/desenho/
-- creditorrequest.md §Portal 3). Expand na mesma tabela da fase C2: a conversa da contestação (DISPUTE_MESSAGE) segue
-- igual e as colunas novas ficam nulas nela (checks de coerência abaixo).
--
-- Contexto: TITLE, CASE (o caso ativo do título; o credor nunca recebe o id do caso), PORTFOLIO e CREDITOR. Tema
-- (theme): o que o credor escolheu, imutável — SUSPEND, RESUME, INFORMATION, DEBTOR_SITUATION e OTHER; routed_theme:
-- o tema em que a assessoria trata (muda só na reclassificação, entre RESUME, INFORMATION e OTHER). Efeito (effect):
-- INFORMATION (registro + "Ciente"), IMMEDIATE (suspensão do título ou do caso, vale na hora; o pedido nasce fechado
-- como IMMEDIATE_APPLIED e pendente de "Ciente"), OPERATIONAL (uma pessoa executa um fluxo existente) e RULE (mudança
-- de regra: suspender a carteira ou o credor). Situação para o credor, derivada: Recebido = OPEN + RECEIVED; Em análise
-- = OPEN + IN_ANALYSIS; Concluído = CLOSED + COMPLETED/ACKNOWLEDGED/IMMEDIATE_APPLIED; Recusado = CLOSED + DECLINED;
-- Encerrado = CONTEXT_CLOSED/ANONYMIZED.
--
-- Nada do texto do credor vai para colunas de busca: o número do título nunca é copiado (context_reference fica só na
-- contestação; a referência do título é lida na hora pelo debt). Protocolo aleatório (PC-XXXX-XXXX, base32 de
-- Crockford), único por assessoria; motivo da suspensão sempre codificado (SEG-20261205-68).
-- =============================================================================
alter table creditorrequest.request
    drop constraint ck_request_context_type,
    drop constraint ck_request_theme,
    drop constraint ck_request_closed_reason,
    alter column context_reference drop not null,
    alter column closed_reason type varchar(20),
    add column protocol          varchar(14),
    add column routed_theme      varchar(30),
    add column effect            varchar(15),
    add column stage             varchar(15),
    add column assignee_user_id  uuid,
    add column acknowledged_at   timestamptz,
    add column acknowledged_by   uuid,
    add column reason_code       varchar(30),
    add column effect_reference  varchar(80),
    -- título de origem (TITLE: o próprio; CASE: o título a partir do qual o credor pediu) e o caso (CASE: o próprio;
    -- TITLE: o caso ativo do título na abertura, para o "responsável do caso"); nunca expostos ao credor além do título
    add column title_id          uuid,
    add column case_id           uuid,
    add constraint ck_request_context_type check (context_type in ('DISPUTE', 'TITLE', 'CASE', 'PORTFOLIO', 'CREDITOR')),
    add constraint ck_request_theme check (theme in ('DISPUTE_MESSAGE', 'SUSPEND', 'RESUME', 'INFORMATION',
                                                     'DEBTOR_SITUATION', 'OTHER')),
    add constraint ck_request_closed_reason check (closed_reason is null or closed_reason in (
        'CONTEXT_CLOSED', 'COMPLETED', 'DECLINED', 'ACKNOWLEDGED', 'IMMEDIATE_APPLIED', 'ANONYMIZED')),
    -- a contestação continua só com a mensagem da contestação, e vice-versa
    add constraint ck_request_dispute_theme check ((context_type = 'DISPUTE') = (theme = 'DISPUTE_MESSAGE')),
    -- referência copiada só na contestação (o protocolo dela)
    add constraint ck_request_context_reference check ((context_type = 'DISPUTE') = (context_reference is not null)),
    -- colunas das instruções: nulas na contestação, preenchidas nas instruções
    add constraint ck_request_instruction check ((context_type = 'DISPUTE') = (protocol is null)
        and (context_type = 'DISPUTE') = (routed_theme is null)
        and (context_type = 'DISPUTE') = (effect is null)),
    add constraint ck_request_protocol check (protocol is null or protocol ~ '^PC-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$'),
    add constraint ck_request_routed_theme check (routed_theme is null or routed_theme in (
        'SUSPEND', 'RESUME', 'INFORMATION', 'DEBTOR_SITUATION', 'OTHER')),
    add constraint ck_request_effect check (effect is null or effect in ('INFORMATION', 'IMMEDIATE', 'OPERATIONAL', 'RULE')),
    add constraint ck_request_stage check (stage is null or stage in ('RECEIVED', 'IN_ANALYSIS')),
    -- etapa só no pedido aberto, e todo pedido aberto (fora a contestação) tem etapa
    add constraint ck_request_stage_open check (stage is null or status = 'OPEN'),
    add constraint ck_request_stage_required check (context_type = 'DISPUTE' or status = 'CLOSED' or stage is not null),
    add constraint ck_request_assignee check (assignee_user_id is null or (status = 'OPEN' and stage = 'IN_ANALYSIS')),
    add constraint ck_request_acknowledged check ((acknowledged_at is null) = (acknowledged_by is null)),
    add constraint ck_request_acknowledged_reason check (closed_reason is distinct from 'ACKNOWLEDGED'
        or acknowledged_at is not null),
    -- ação imediata: só suspensão de título ou caso, com motivo codificado, nasce aplicada (fechada)
    add constraint ck_request_immediate check ((effect = 'IMMEDIATE') = (reason_code is not null)
        and (effect is distinct from 'IMMEDIATE' or (theme = 'SUSPEND' and context_type in ('TITLE', 'CASE')
            and status = 'CLOSED' and closed_reason = 'IMMEDIATE_APPLIED'))
        and (closed_reason is distinct from 'IMMEDIATE_APPLIED' or effect = 'IMMEDIATE')),
    add constraint ck_request_reason_code check (reason_code is null or reason_code in (
        'DIRECT_NEGOTIATION', 'PAYMENT_UNDER_REVIEW', 'DEBT_UNDER_REVIEW', 'DEBTOR_SITUATION', 'COMMERCIAL_DECISION',
        'OTHER')),
    -- suspensão da carteira ou do credor é pedido de mudança de regra; a do título ou do caso, só imediata
    add constraint ck_request_suspend_rule check (theme <> 'SUSPEND'
        or (context_type in ('PORTFOLIO', 'CREDITOR') and effect = 'RULE')
        or (context_type in ('TITLE', 'CASE') and effect = 'IMMEDIATE')),
    -- situação do devedor: só título ou caso, só registro (vai ao Compliance)
    add constraint ck_request_debtor_situation check (theme <> 'DEBTOR_SITUATION'
        or (context_type in ('TITLE', 'CASE') and effect = 'INFORMATION' and routed_theme = 'DEBTOR_SITUATION')),
    add constraint ck_request_effect_reference check (effect_reference is null
        or (status = 'CLOSED' and closed_reason in ('COMPLETED', 'IMMEDIATE_APPLIED'))),
    add constraint ck_request_title_case check (
        (context_type in ('TITLE', 'CASE')) = (title_id is not null)
        and (context_type <> 'TITLE' or title_id = context_id)
        and (context_type <> 'CASE' or case_id = context_id)
        and (context_type in ('TITLE', 'CASE') or case_id is null));

-- uma conversa aberta por contestação (C2); as instruções podem repetir tema e local (aviso de duplicado na tela)
drop index creditorrequest.uq_request_open_context;
create unique index uq_request_open_context on creditorrequest.request (tenant_id, context_type, context_id)
    where status = 'OPEN' and context_type = 'DISPUTE';
create unique index uq_request_protocol on creditorrequest.request (tenant_id, protocol) where protocol is not null;
-- fila e pendências por tema encaminhado
create index ix_request_queue on creditorrequest.request (tenant_id, routed_theme, status, agency_due_on)
    where routed_theme is not null;
-- suspensões imediatas pendentes de "Ciente"
create index ix_request_to_acknowledge on creditorrequest.request (tenant_id, routed_theme, created_at)
    where effect = 'IMMEDIATE' and acknowledged_at is null;
-- tetos diários da ação imediata (por credor e por pessoa), contados sob a trava do credor
create index ix_request_immediate_creditor on creditorrequest.request (tenant_id, creditor_id, theme, created_at)
    where effect = 'IMMEDIATE';
create index ix_request_immediate_person on creditorrequest.request (tenant_id, opened_by, created_at)
    where effect = 'IMMEDIATE';
-- aviso de duplicado e retomadas: pedidos do mesmo local
create index ix_request_title on creditorrequest.request (tenant_id, title_id, theme) where title_id is not null;
create index ix_request_case on creditorrequest.request (tenant_id, case_id) where case_id is not null;

-- identidade do pedido imutável (AQ-05, revista para o Portal 3): credor, contexto, tema escolhido, efeito, protocolo,
-- motivo codificado, título e caso nunca mudam; tema encaminhado, etapa e responsável só enquanto aberto; "Ciente" uma
-- vez; fechado não reabre nem muda o motivo do fechamento; a referência da mudança é gravada uma vez.
create or replace function creditorrequest.request_guard() returns trigger
    language plpgsql as
$$
begin
    if tg_op = 'DELETE' then
        raise exception 'creditorrequest.request não admite exclusão' using errcode = '42501';
    end if;
    if new.tenant_id <> old.tenant_id or new.creditor_id <> old.creditor_id or new.context_type <> old.context_type
        or new.context_id is distinct from old.context_id
        or new.context_reference is distinct from old.context_reference
        or new.theme <> old.theme or new.debtor_id is distinct from old.debtor_id or new.opened_by <> old.opened_by
        or new.created_at <> old.created_at or new.protocol is distinct from old.protocol
        or new.effect is distinct from old.effect or new.reason_code is distinct from old.reason_code
        or new.title_id is distinct from old.title_id or new.case_id is distinct from old.case_id then
        raise exception 'identidade da conversa do credor é imutável' using errcode = '42501';
    end if;
    if old.status = 'CLOSED' and new.status <> 'CLOSED' then
        raise exception 'conversa do credor encerrada não reabre' using errcode = '42501';
    end if;
    if old.status = 'CLOSED' and (new.closed_reason is distinct from old.closed_reason
        or new.closed_at is distinct from old.closed_at) then
        raise exception 'encerramento do pedido do credor não muda' using errcode = '42501';
    end if;
    if old.status <> 'OPEN' and (new.routed_theme is distinct from old.routed_theme
        or new.stage is distinct from old.stage or new.assignee_user_id is distinct from old.assignee_user_id) then
        raise exception 'tema, etapa e responsável do pedido do credor só mudam com o pedido aberto' using errcode = '42501';
    end if;
    if old.acknowledged_at is not null and (new.acknowledged_at is distinct from old.acknowledged_at
        or new.acknowledged_by is distinct from old.acknowledged_by) then
        raise exception '"Ciente" do pedido do credor é gravado uma vez' using errcode = '42501';
    end if;
    if old.effect_reference is not null and new.effect_reference is distinct from old.effect_reference then
        raise exception 'referência da mudança do pedido do credor não muda' using errcode = '42501';
    end if;
    return new;
end
$$;
