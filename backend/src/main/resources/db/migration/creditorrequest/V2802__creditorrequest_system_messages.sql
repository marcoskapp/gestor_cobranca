-- =============================================================================
-- creditorrequest, Portal 3 (ADR 0018): registros automáticos na conversa do pedido, do autor SYSTEM e sem texto:
--   ACTION_APPLIED    — a suspensão imediata do título ou do caso foi gravada (code = o motivo codificado);
--   RECLASSIFIED      — a assessoria mudou o tema em que trata o pedido (code = o tema novo);
--   SITUATION_CHANGED — a situação do pedido mudou (code = IN_ANALYSIS, COMPLETED, DECLINED, ACKNOWLEDGED) ou a
--                       assessoria retomou a cobrança suspensa pelo credor (code = RESUMED:<motivo codificado>).
-- O código (system_code) é sempre de lista fechada (nunca texto livre nem dado pessoal); a tela o traduz.
-- =============================================================================
alter table creditorrequest.request_message
    drop constraint ck_request_message_kind,
    add column system_code varchar(60),
    add constraint ck_request_message_kind check (kind in ('TEXT', 'FORMAL_REQUEST_SENT', 'ACTION_APPLIED',
                                                           'RECLASSIFIED', 'SITUATION_CHANGED')),
    add constraint ck_request_message_system check ((kind in ('ACTION_APPLIED', 'RECLASSIFIED', 'SITUATION_CHANGED'))
        = (system_code is not null)
        and (system_code is null or (author_type = 'SYSTEM' and body_encrypted is null
            and system_code ~ '^[A-Z_]{1,30}(:[A-Z_]{1,29})?$')));
