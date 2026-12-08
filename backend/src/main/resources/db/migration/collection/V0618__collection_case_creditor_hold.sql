-- =============================================================================
-- Portal do credor, Portal 3 (instruções do credor; ADR 0018; decisão 1934): suspensão do caso pedida pela pessoa do
-- credor no portal, como marca própria do caso — não a retenção SUSPENDED, que se perderia na ida ao jurídico ou na
-- retenção da assessoria. Com a marca, o caso fica inelegível (CREDITOR_SUSPENDED): sai da fila e da régua.
--
-- creditor_hold_*: quando, quem (a pessoa do credor), o motivo codificado (lista fechada; nunca texto do credor) e o
-- pedido de origem no creditorrequest (sem chave estrangeira: o collection nunca conhece o creditorrequest). Os quatro
-- juntos ou nenhum. A retomada pela assessoria limpa a marca e guarda quando, o motivo codificado da retomada e o pedido
-- de origem retomado (creditor_hold_released_*, os três juntos; decisão 1958), lidos pela reação do creditorrequest para
-- a mensagem ao credor exatamente nesse pedido.
-- Caso encerrado leva a marca; caso novo nasce sem.
-- =============================================================================
alter table collection.collection_case
    add column creditor_hold_since          timestamptz,
    add column creditor_hold_by             uuid,
    add column creditor_hold_reason         varchar(30),
    add column creditor_hold_request_id     uuid,
    add column creditor_hold_released_at    timestamptz,
    add column creditor_hold_release_reason varchar(30),
    add column creditor_hold_released_request_id uuid,
    add constraint ck_case_creditor_hold check (
        (creditor_hold_since is null and creditor_hold_by is null and creditor_hold_reason is null
            and creditor_hold_request_id is null)
        or (creditor_hold_since is not null and creditor_hold_by is not null and creditor_hold_reason is not null
            and creditor_hold_request_id is not null)),
    add constraint ck_case_creditor_hold_reason check (creditor_hold_reason is null or creditor_hold_reason in (
        'DIRECT_NEGOTIATION', 'PAYMENT_UNDER_REVIEW', 'DEBT_UNDER_REVIEW', 'DEBTOR_SITUATION', 'COMMERCIAL_DECISION',
        'OTHER')),
    add constraint ck_case_creditor_hold_released check (
        (creditor_hold_released_at is null and creditor_hold_release_reason is null
            and creditor_hold_released_request_id is null)
        or (creditor_hold_released_at is not null and creditor_hold_release_reason is not null
            and creditor_hold_released_request_id is not null)),
    add constraint ck_case_creditor_hold_release_reason check (creditor_hold_release_reason is null
        or creditor_hold_release_reason in ('CREDITOR_ASKED', 'SITUATION_RESOLVED', 'SUSPENDED_BY_MISTAKE',
                                            'CREDITOR_SYSTEM'));

-- teto diário do credor e "Suspenso a seu pedido": casos com a marca
create index ix_case_creditor_hold on collection.collection_case (tenant_id, creditor_id)
    where creditor_hold_since is not null;
