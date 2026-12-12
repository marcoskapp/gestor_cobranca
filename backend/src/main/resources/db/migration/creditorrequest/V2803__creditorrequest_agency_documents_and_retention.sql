-- =============================================================================
-- Revisão das decisões 1892 e 1893 (docs/tecnico/desenho/creditorrequest.md):
-- - a resposta da assessoria passa a ter documentos (mesma tabela request_document, mensagem com author_type = 'USER');
--   os tetos diários da assessoria são por usuário e dia (documentos e bytes): índice das mensagens da assessoria;
-- - a anonimização do devedor mantém a conversa da contestação e o apagamento passa a ser pela retenção
--   CREDITOR_REQUESTS (compliance), contada do encerramento: índice dos pedidos encerrados.
-- Sem mudança de tabela, gatilho nem grant: o apagamento pela retenção usa as mesmas colunas da anonimização
-- (texto → nulo com anonymized_at; documento → REMOVED com o arquivo apagado; nome → nulo).
-- =============================================================================
create index ix_request_message_agency_day on creditorrequest.request_message (tenant_id, author_id, created_at)
    where author_type = 'USER';
create index ix_request_closed_retention on creditorrequest.request (tenant_id, closed_at)
    where status = 'CLOSED';
