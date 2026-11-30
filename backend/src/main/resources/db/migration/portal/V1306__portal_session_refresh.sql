-- =============================================================================
-- Renovação da sessão do portal do devedor ao recarregar a página (decisão 1683, substitui a 138 no ponto do token):
--   * o token de acesso continua só em memória no navegador; a sessão é retomada por um token de renovação opaco
--     (~256 bits) num cookie HttpOnly, SameSite=Strict, de sessão (sem Max-Age), com o caminho do portal;
--   * o servidor guarda só o SHA-256 do token atual e do anterior: cada renovação gira o token, e o anterior
--     apresentado de novo é reuso (a sessão é revogada);
--   * encerrar a sessão (saída, gestão, limite, anonimização, expiração) apaga os dois hashes.
-- A RLS da tabela continua valendo; nenhum grant novo (o app_runtime já lê e altera portal_session).
-- =============================================================================

alter table portal.portal_session
    add column refresh_token_hash          varchar(64),
    add column previous_refresh_token_hash varchar(64),
    add column refreshed_at                timestamptz;

create unique index ux_portal_session_refresh_token_hash
    on portal.portal_session (refresh_token_hash) where refresh_token_hash is not null;
create unique index ux_portal_session_previous_refresh_token_hash
    on portal.portal_session (previous_refresh_token_hash) where previous_refresh_token_hash is not null;

alter table portal.portal_session
    add constraint ck_portal_session_refresh_active check (
        status = 'ACTIVE' or (refresh_token_hash is null and previous_refresh_token_hash is null));
