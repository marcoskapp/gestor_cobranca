-- =============================================================================
-- Portal do credor, Portal 3 (instruções do credor; ADR 0018; decisões 1935 e 1958): suspensão do título pedida pela
-- pessoa do credor no portal (suspension_origin = CREDITOR_PORTAL) e a retomada pela assessoria.
--
-- creditor_suspension_*: o pedido de origem no creditorrequest (sem chave estrangeira: o debt nunca conhece o
-- creditorrequest), quando e o motivo codificado da suspensão em vigor — os três juntos, só no título suspenso com
-- origem CREDITOR_PORTAL; limpos em toda saída de SUSPENDED. O creditorrequest confere por eles que o efeito foi
-- gravado antes de registrar o pedido, e a tela da assessoria mostra a origem e o link para o pedido.
--
-- creditor_released_*: a última retomada pela assessoria dessa suspensão — quando, o motivo codificado (obrigatório) e
-- o pedido de origem retomado, para a reação do creditorrequest escrever ao credor exatamente nesse pedido ("A
-- assessoria retomou a cobrança: <motivo>"), sem evento novo. Os três juntos ou nenhum; ficam até a retomada seguinte
-- (a reação é assíncrona: uma suspensão nova antes dela não pode apagar o aviso ao credor).
-- Listas fechadas: nunca o texto do credor nem o da assessoria.
-- =============================================================================
alter table debt.debt_title
    add column creditor_suspension_request_id uuid,
    add column creditor_suspended_at          timestamptz,
    add column creditor_suspension_reason     varchar(30),
    add column creditor_released_at           timestamptz,
    add column creditor_release_reason        varchar(30),
    add column creditor_released_request_id   uuid,
    add constraint ck_debt_title_creditor_suspension check (
        (creditor_suspension_request_id is null and creditor_suspended_at is null and creditor_suspension_reason is null)
        or (creditor_suspension_request_id is not null and creditor_suspended_at is not null
            and creditor_suspension_reason is not null and status = 'SUSPENDED'
            and suspension_origin = 'CREDITOR_PORTAL')),
    add constraint ck_debt_title_creditor_suspension_reason check (creditor_suspension_reason is null
        or creditor_suspension_reason in ('DIRECT_NEGOTIATION', 'PAYMENT_UNDER_REVIEW', 'DEBT_UNDER_REVIEW',
                                          'DEBTOR_SITUATION', 'COMMERCIAL_DECISION', 'OTHER')),
    add constraint ck_debt_title_creditor_release check (
        (creditor_released_at is null and creditor_release_reason is null and creditor_released_request_id is null)
        or (creditor_released_at is not null and creditor_release_reason is not null
            and creditor_released_request_id is not null)),
    add constraint ck_debt_title_creditor_release_reason check (creditor_release_reason is null
        or creditor_release_reason in ('CREDITOR_ASKED', 'SITUATION_RESOLVED', 'SUSPENDED_BY_MISTAKE', 'CREDITOR_SYSTEM'));
