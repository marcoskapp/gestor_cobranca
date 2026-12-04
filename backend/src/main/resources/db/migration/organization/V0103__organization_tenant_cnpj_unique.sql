-- =============================================================================
-- Organization: CNPJ único entre as assessorias (decisão 1801).
--
-- A plataforma passa a corrigir o CNPJ da assessoria (correção de cadastro, não troca de titular); duas assessorias
-- com o mesmo CNPJ seriam a mesma empresa contratante. O provisionamento e a correção conferem antes de gravar
-- (409 tenant.cnpj_taken); o índice garante na corrida. A coluna continua varchar(14), sem check só numérico
-- (compatível com o CNPJ alfanumérico da Receita Federal).
--
-- Com CNPJ repetido ou fora do formato já gravado, a migration para com a lista dos identificadores: a correção é manual (decidir qual
-- assessoria fica com o CNPJ), nunca automática.
-- =============================================================================
do $$
declare
    duplicated text;
    malformed  text;
begin
    -- CNPJ fora do formato (ex.: CPF gravado antes do SEG-20261204-30): correção manual, como o repetido
    select string_agg(slug, ', ' order by slug) into malformed from organization.tenant where length(cnpj) <> 14;
    if malformed is not null then
        raise exception 'CNPJ da assessoria fora do formato (identificadores: %). Corrija o cadastro antes de aplicar a V0103.',
            malformed;
    end if;
    select string_agg(slugs, '; ')
      into duplicated
      from (select string_agg(slug, ', ' order by slug) as slugs
              from organization.tenant
             group by cnpj
            having count(*) > 1) d;
    if duplicated is not null then
        raise exception 'CNPJ repetido entre assessorias (identificadores: %). Corrija o cadastro antes de aplicar a V0103.',
            duplicated;
    end if;
end
$$;

create unique index uk_tenant_cnpj on organization.tenant (cnpj);
-- 14 caracteres, sem check só numérico (compatível com o CNPJ alfanumérico)
alter table organization.tenant add constraint ck_tenant_cnpj_length check (length(cnpj) = 14);
