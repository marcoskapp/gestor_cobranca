-- =============================================================================
-- Mensagens do credor na contestação, fase C2 (módulo creditorrequest, ADR 0016): o documento que a pessoa do credor
-- manda numa mensagem só vira evidência quando o analista aceita a juntada (D5). A evidência guarda a origem — o id do
-- documento no creditorrequest, sem chave estrangeira (o collection nunca conhece o creditorrequest; o schema dele é
-- criado depois) — e um documento vira no máximo uma evidência (a juntada repetida devolve a mesma).
-- =============================================================================
alter table collection.dispute_evidence
    add column creditor_message_document_id uuid;

create unique index uq_dispute_evidence_creditor_message_document
    on collection.dispute_evidence (tenant_id, creditor_message_document_id)
    where creditor_message_document_id is not null;
