-- Marca própria do credor no portal do credor (docs/tecnico/desenho/portal-credor.md, "Marca própria por credor"):
-- endereço /credor/<assessoria>/<slug>, cores e logotipo, 1:1 com o credor. Tudo sob RLS por tenant: a resolução
-- pública vai do slug da assessoria ao tenant e só então ao slug do credor, dentro do tenant (RS-142). Nada global,
-- nada de SECURITY DEFINER.

create table identity.creditor_portal_site (
    id                 uuid          not null primary key,
    tenant_id          uuid          not null references organization.tenant (id),
    version            bigint        not null,
    created_at         timestamptz   not null,
    created_by         uuid,
    updated_at         timestamptz   not null,
    updated_by         uuid,
    creditor_id        uuid          not null references organization.creditor (id),
    slug               varchar(60)   not null,
    primary_color      varchar(7),
    accent_color       varchar(7),
    logo_file_key      varchar(500),
    logo_content_type  varchar(40),
    logo_sha256        varchar(64),
    constraint uk_creditor_portal_site_creditor unique (tenant_id, creditor_id),
    constraint uk_creditor_portal_site_slug unique (tenant_id, slug),
    -- mesmo formato e tamanho do endereço do portal do devedor (V1301)
    constraint ck_creditor_portal_site_slug check (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$' and length(slug) between 3 and 60),
    -- as duas cores ou nenhuma (marca neutra), sempre #RRGGBB em maiúsculas
    constraint ck_creditor_portal_site_colors check (
        (primary_color is null and accent_color is null)
        or (primary_color ~ '^#[0-9A-F]{6}$' and accent_color ~ '^#[0-9A-F]{6}$')),
    -- chave, tipo e hash do logotipo juntos; só PNG, JPEG e WebP
    constraint ck_creditor_portal_site_logo check (
        ((logo_file_key is null) = (logo_content_type is null)) and ((logo_file_key is null) = (logo_sha256 is null))
        and (logo_content_type is null or logo_content_type in ('image/png', 'image/jpeg', 'image/webp'))
        and (logo_sha256 is null or logo_sha256 ~ '^[0-9a-f]{64}$'))
);
select shared.enable_tenant_rls('identity.creditor_portal_site');

-- Todo endereço já usado por um credor da assessoria (o atual, com retired_at nulo, e os aposentados): o único por
-- (tenant, slug) impede que outro credor reuse o endereço antigo de alguém — um convite ou favorito antigo nunca leva à
-- marca de outro credor (RS-151). O próprio credor pode voltar ao endereço antigo.
create table identity.creditor_portal_site_slug (
    id           uuid          not null primary key,
    tenant_id    uuid          not null references organization.tenant (id),
    version      bigint        not null,
    created_at   timestamptz   not null,
    created_by   uuid,
    updated_at   timestamptz   not null,
    updated_by   uuid,
    creditor_id  uuid          not null references organization.creditor (id),
    slug         varchar(60)   not null,
    retired_at   timestamptz,
    constraint uk_creditor_portal_site_slug_history unique (tenant_id, slug),
    constraint ck_creditor_portal_site_slug_history check (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$' and length(slug) between 3 and 60)
);
create index ix_creditor_portal_site_slug_creditor on identity.creditor_portal_site_slug (tenant_id, creditor_id);
select shared.enable_tenant_rls('identity.creditor_portal_site_slug');

-- a marca e o histórico de endereços nunca são apagados pela aplicação (o histórico só entra e muda a aposentadoria)
grant select, insert, update on identity.creditor_portal_site to app_runtime;
grant select, insert, update on identity.creditor_portal_site_slug to app_runtime;
