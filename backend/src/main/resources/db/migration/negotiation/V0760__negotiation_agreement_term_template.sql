-- =============================================================================
-- Modelo do termo de acordo por credor (decisões do responsável de 08/12/2026). Uma linha por versão, como a
-- política: rascunho editável, publicada imutável (só a vigência pode ser encurtada) e aposentada. O texto do
-- credor só acrescenta título, abertura, cláusulas, foro e cidade; as seções de condições são da plataforma.
-- Quatro olhos: quem editou o rascunho (drafted_by) não publica — vale também para o administrador — e a
-- publicação registra a revisão jurídica e o SHA-256 do texto que o revisor viu.
-- =============================================================================

create table negotiation.agreement_term_template (
    id                 uuid          not null primary key,
    tenant_id          uuid          not null references organization.tenant (id),
    version            bigint        not null,
    created_at         timestamptz   not null,
    created_by         uuid,
    updated_at         timestamptz   not null,
    updated_by         uuid,
    creditor_id        uuid          not null references organization.creditor (id),
    template_version   integer       not null,
    status             varchar(20)   not null,
    effective_from     date,
    effective_to       date,
    title              varchar(120),
    preamble           varchar(4000),
    clauses            varchar(10000),
    forum              varchar(600),
    signing_city       varchar(80),
    debtor_document    varchar(10)   not null,
    content_sha256     varchar(64)   not null,
    drafted_by         uuid[]        not null,
    published_at       timestamptz,
    published_by       uuid,
    legal_review_note  varchar(500),
    retired_at         timestamptz,
    retired_by         uuid,
    constraint uk_agreement_term_template_version unique (tenant_id, creditor_id, template_version),
    constraint ck_agreement_term_template_status check (status in ('DRAFT', 'PUBLISHED', 'RETIRED')),
    constraint ck_agreement_term_template_document check (debtor_document in ('MASKED', 'FULL')),
    constraint ck_agreement_term_template_version check (template_version > 0),
    constraint ck_agreement_term_template_sha check (content_sha256 ~ '^[0-9a-f]{64}$'),
    constraint ck_agreement_term_template_drafted check (cardinality(drafted_by) > 0),
    constraint ck_agreement_term_template_period check (effective_to is null or effective_from is null
                                                        or effective_to >= effective_from - 1),
    constraint ck_agreement_term_template_published check (status = 'DRAFT' or (effective_from is not null
                                                           and published_at is not null and published_by is not null
                                                           and legal_review_note is not null)),
    constraint ck_agreement_term_template_segregation check (published_by is null
                                                             or not (published_by = any (drafted_by))),
    constraint ck_agreement_term_template_retired check (status <> 'RETIRED' or (effective_to is not null
                                                         and retired_at is not null))
);
create unique index uk_agreement_term_template_draft on negotiation.agreement_term_template (tenant_id, creditor_id)
    where status = 'DRAFT';
create index ix_agreement_term_template_effective on negotiation.agreement_term_template (tenant_id, creditor_id,
                                                                                          status, effective_from);
select shared.enable_tenant_rls('negotiation.agreement_term_template');

create or replace function negotiation.agreement_term_template_guard() returns trigger
    language plpgsql
as $$
begin
    if tg_op = 'DELETE' then
        if old.status <> 'DRAFT' then
            raise exception 'Modelo de termo publicado não pode ser removido' using errcode = 'insufficient_privilege';
        end if;
        return old;
    end if;
    if old.status <> 'DRAFT' and (new.title is distinct from old.title
                                  or new.preamble is distinct from old.preamble
                                  or new.clauses is distinct from old.clauses
                                  or new.forum is distinct from old.forum
                                  or new.signing_city is distinct from old.signing_city
                                  or new.debtor_document <> old.debtor_document
                                  or new.content_sha256 <> old.content_sha256
                                  or new.drafted_by <> old.drafted_by
                                  or new.creditor_id <> old.creditor_id
                                  or new.template_version <> old.template_version
                                  or new.effective_from is distinct from old.effective_from
                                  or new.published_at is distinct from old.published_at
                                  or new.published_by is distinct from old.published_by
                                  or new.legal_review_note is distinct from old.legal_review_note
                                  or new.status = 'DRAFT'
                                  or (old.status = 'RETIRED' and new.status <> 'RETIRED')) then
        raise exception 'Versão publicada do modelo de termo é imutável' using errcode = 'insufficient_privilege';
    end if;
    if old.status <> 'DRAFT' and old.effective_to is not null
       and (new.effective_to is null or new.effective_to > old.effective_to) then
        raise exception 'A vigência de uma versão publicada só pode ser encurtada' using errcode = 'insufficient_privilege';
    end if;
    return new;
end
$$;
create trigger trg_agreement_term_template_guard before update or delete on negotiation.agreement_term_template
    for each row execute function negotiation.agreement_term_template_guard();

-- o rascunho pode ser descartado; a publicada, não (gatilho acima)
grant select, insert, update, delete on negotiation.agreement_term_template to app_runtime;
