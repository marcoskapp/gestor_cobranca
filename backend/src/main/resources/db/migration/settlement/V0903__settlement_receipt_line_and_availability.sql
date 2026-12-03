-- Transparência da prestação de contas e arquivo de baixas do portal do credor (02/12/2026; ADR 0013).
--
-- receipt_line: movimento × título de cada recebimento, gravado no mesmo lançamento do recebimento e imutável. É a
-- fonte da ficha "O que entrou neste demonstrativo" e do arquivo de baixas (layout v1, docs/negocio/layout-baixas-credor.md):
--   PAYMENT            parte do pagamento aplicada ao título (avulso: decomposição do PaymentConfirmed; acordo:
--                      distribuição do negotiation), com os componentes quando conhecidos;
--   REVERSAL           estorno da linha de pagamento (rateio calculado uma vez e gravado, reverses_line_id);
--   DISCOUNT           desconto concedido ao título pelo pagamento que quitou o acordo (ligado ao recebimento desse
--                      pagamento: herda o demonstrativo e a disponibilidade);
--   DISCOUNT_REVERSAL  estorno do desconto junto com o estorno do pagamento que o concedeu (decisão do responsável de
--                      02/12/2026, item 4);
--   WRITE_OFF          reservado (perdão do saldo: não ocorre hoje).
-- Valores positivos em PAYMENT/DISCOUNT/WRITE_OFF e negativos nos estornos. Sem dado pessoal: a referência do título
-- no credor é lida do debt na hora do arquivo (debt :: references, displayExternalId) e nunca gravada aqui.
create table settlement.receipt_line (
    id                     uuid           not null primary key,
    tenant_id              uuid           not null references organization.tenant (id),
    version                bigint         not null,
    created_at             timestamptz    not null,
    created_by             uuid,
    updated_at             timestamptz    not null,
    updated_by             uuid,
    receipt_id             uuid           not null references settlement.receipt (id),
    creditor_id            uuid           not null,
    kind                   varchar(20)    not null,
    reverses_line_id       uuid           references settlement.receipt_line (id),
    title_id               uuid           not null,
    agreement_id           uuid,
    installment_numbers    integer[],
    principal              numeric(19, 2),
    interest               numeric(19, 2),
    fine                   numeric(19, 2),
    fees                   numeric(19, 2),
    honorarium             numeric(19, 2),
    total                  numeric(19, 2) not null,
    components_known       boolean        not null,
    title_status_after     varchar(20),
    agreement_status_after varchar(20),
    occurred_on            date           not null,
    constraint ck_receipt_line_kind check (kind in ('PAYMENT', 'REVERSAL', 'DISCOUNT', 'DISCOUNT_REVERSAL', 'WRITE_OFF')),
    constraint ck_receipt_line_sign check (
        (kind in ('PAYMENT', 'DISCOUNT', 'WRITE_OFF') and total > 0 and reverses_line_id is null)
        or (kind in ('REVERSAL', 'DISCOUNT_REVERSAL') and total < 0 and reverses_line_id is not null)),
    constraint ck_receipt_line_components check (
        (components_known and principal is not null and interest is not null and fine is not null and fees is not null
            and honorarium is not null and total = principal + interest + fine + fees + honorarium)
        or (not components_known and principal is null and interest is null and fine is null and fees is null
            and honorarium is null)),
    constraint ck_receipt_line_title_status check (title_status_after is null
        or title_status_after in ('OPEN', 'SETTLED', 'CANCELLED', 'SUSPENDED', 'RETURNED')),
    constraint ck_receipt_line_agreement_status check (agreement_status_after is null
        or agreement_status_after in ('FORMALIZED', 'IN_PAYMENT', 'SETTLED', 'BROKEN', 'CANCELLED', 'RENEGOTIATED'))
);
create unique index uk_receipt_line on settlement.receipt_line (tenant_id, receipt_id, title_id, kind);
-- o desconto é estornado uma única vez (junto com o primeiro estorno do pagamento que o concedeu)
create unique index uk_receipt_line_discount_reversal on settlement.receipt_line (tenant_id, reverses_line_id)
    where kind = 'DISCOUNT_REVERSAL';
create index ix_receipt_line_reverses on settlement.receipt_line (tenant_id, reverses_line_id)
    where reverses_line_id is not null;
select shared.enable_tenant_rls('settlement.receipt_line');
create trigger trg_receipt_line_append_only before update or delete on settlement.receipt_line
    for each row execute function shared.forbid_mutation();

-- Conciliação bancária do pagamento (PaymentReconciled do payment; uma por pagamento, só inclusão). A disponibilidade
-- do movimento no arquivo de baixas é calculada a partir dela quando a carteira exige conciliação (decisão 106).
create table settlement.payment_reconciliation (
    id            uuid        not null primary key,
    tenant_id     uuid        not null references organization.tenant (id),
    version       bigint      not null,
    created_at    timestamptz not null,
    created_by    uuid,
    updated_at    timestamptz not null,
    updated_by    uuid,
    payment_id    uuid        not null,
    creditor_id   uuid        not null,
    reconciled_at timestamptz not null
);
create unique index uk_payment_reconciliation on settlement.payment_reconciliation (tenant_id, payment_id);
select shared.enable_tenant_rls('settlement.payment_reconciliation');
create trigger trg_payment_reconciliation_append_only before update or delete on settlement.payment_reconciliation
    for each row execute function shared.forbid_mutation();

-- Data em que o recebimento (e as linhas dele) passa a sair no arquivo de baixas ("período" do arquivo = esta data):
--   NOT_REQUIRED      carteira sem exigência de conciliação → data do registro (apuração);
--   CREDITOR_RECEIVED pago diretamente ao credor → data do registro;
--   RECONCILED        carteira com exigência → data da conciliação;
--   REVERSAL          estorno → data do registro, só depois do original disponível.
-- Uma por recebimento, só inclusão.
create table settlement.receipt_availability (
    id           uuid        not null primary key,
    tenant_id    uuid        not null references organization.tenant (id),
    version      bigint      not null,
    created_at   timestamptz not null,
    created_by   uuid,
    updated_at   timestamptz not null,
    updated_by   uuid,
    receipt_id   uuid        not null references settlement.receipt (id),
    creditor_id  uuid        not null,
    available_on date        not null,
    basis        varchar(20) not null,
    constraint ck_receipt_availability_basis check (basis in ('NOT_REQUIRED', 'RECONCILED', 'CREDITOR_RECEIVED',
                                                              'REVERSAL'))
);
create unique index uk_receipt_availability on settlement.receipt_availability (tenant_id, receipt_id);
create index ix_receipt_availability_period on settlement.receipt_availability (tenant_id, creditor_id, available_on,
                                                                               receipt_id);
select shared.enable_tenant_rls('settlement.receipt_availability');
create trigger trg_receipt_availability_append_only before update or delete on settlement.receipt_availability
    for each row execute function shared.forbid_mutation();

-- recebimentos de um pagamento (a conciliação chega por pagamento, não por alocação)
create index ix_receipt_payment on settlement.receipt (tenant_id, payment_id) where payment_id is not null;
-- estornos de um recebimento (disponibilidade em cascata e rateio do estorno)
create index ix_receipt_reverses on settlement.receipt (tenant_id, reverses_receipt_id)
    where reverses_receipt_id is not null;

grant select, insert on settlement.receipt_line, settlement.payment_reconciliation, settlement.receipt_availability
    to app_runtime;
revoke update, delete on settlement.receipt_line, settlement.payment_reconciliation, settlement.receipt_availability
    from app_runtime;
