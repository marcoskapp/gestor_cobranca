-- Prévia do termo de acordo no portal antes do "Li e aceito" (decisão do responsável de 08/12/2026): cada prévia gera
-- um PDF na hora, então a sessão tem limite de prévias (TERM_PREVIEW, chave = SHA-256 do id da sessão; sem dado
-- pessoal), no mesmo mecanismo persistido do acesso.
alter table portal.access_throttle drop constraint ck_access_throttle_type;
alter table portal.access_throttle
    add constraint ck_access_throttle_type check (key_type in ('DOCUMENT', 'IP', 'REP_DEBTOR', 'REP_IP', 'TERM_PREVIEW'));
-- o tipo novo tem 12 caracteres
alter table portal.access_throttle alter column key_type type varchar(20);
