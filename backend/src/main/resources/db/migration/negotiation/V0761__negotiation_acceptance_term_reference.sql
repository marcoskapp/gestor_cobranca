-- =============================================================================
-- Evidência do aceite: qual modelo de termo foi aplicado e o que o devedor leu.
--   term_model            rótulo do modelo ("PLATFORM:1" ou "CREDITOR:<versão>")
--   term_template_id      versão do modelo do credor (nula = padrão da plataforma)
--   term_template_sha256  SHA-256 do texto do modelo publicado
--   term_layout_version   versão do leiaute das seções da plataforma
--   term_content_digest   SHA-256 do conteúdo lido na prévia (modelo + condições), conferido no aceite
--   term_delivery         como o devedor teve acesso ao termo antes do aceite
-- Aceites anteriores a esta mudança ficam sem essas informações (termo padrão da época).
-- =============================================================================

alter table negotiation.proposal
    add column term_model            varchar(60),
    add column term_template_id      uuid,
    add column term_template_sha256  varchar(64),
    add column term_layout_version   integer,
    add column term_content_digest   varchar(64),
    add column term_delivery         varchar(30);

alter table negotiation.agreement
    add column term_model            varchar(60),
    add column term_template_id      uuid,
    add column term_template_sha256  varchar(64),
    add column term_layout_version   integer,
    add column term_content_digest   varchar(64),
    add column term_delivery         varchar(30);

alter table negotiation.proposal
    add constraint ck_proposal_term_template_sha check (term_template_sha256 is null
                                                        or term_template_sha256 ~ '^[0-9a-f]{64}$'),
    add constraint ck_proposal_term_content_digest check (term_content_digest is null
                                                          or term_content_digest ~ '^[0-9a-f]{64}$');
alter table negotiation.agreement
    add constraint ck_agreement_term_template_sha check (term_template_sha256 is null
                                                         or term_template_sha256 ~ '^[0-9a-f]{64}$'),
    add constraint ck_agreement_term_content_digest check (term_content_digest is null
                                                           or term_content_digest ~ '^[0-9a-f]{64}$');

alter table negotiation.proposal
    add constraint ck_proposal_term_delivery check (term_delivery is null
                                                    or term_delivery in ('PORTAL', 'READING_LINK', 'PRESENTED_BY_AGENT'));
alter table negotiation.agreement
    add constraint ck_agreement_term_delivery check (term_delivery is null
                                                     or term_delivery in ('PORTAL', 'READING_LINK', 'PRESENTED_BY_AGENT'));

alter table negotiation.proposal
    add constraint fk_proposal_term_template foreign key (term_template_id)
        references negotiation.agreement_term_template (id),
    add constraint ck_proposal_term_model check (term_model is null or term_model ~ '^(PLATFORM|CREDITOR):[0-9]+$');
alter table negotiation.agreement
    add constraint fk_agreement_term_template foreign key (term_template_id)
        references negotiation.agreement_term_template (id),
    add constraint ck_agreement_term_model check (term_model is null or term_model ~ '^(PLATFORM|CREDITOR):[0-9]+$');
