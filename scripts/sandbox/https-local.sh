#!/bin/bash
# =============================================================================
# Abre o sandbox em https://<domínio> só nesta máquina, para uma demonstração com o endereço da assessoria: o domínio
# aponta para 127.0.0.1 no arquivo hosts e um proxy local (serviço https do Compose, perfil https) termina o TLS com um
# certificado gerado aqui. Ver docs/tecnico/operacao/sandbox.md §2d.
#
#   ./scripts/sandbox/https-local.sh <domínio>   sobe o proxy e recria a aplicação com os links em https://<domínio>
#   ./scripts/sandbox/https-local.sh --stop      derruba o proxy (a aplicação volta a http://localhost:58080)
#
# O certificado sai de uma autoridade certificadora (AC) local criada para esse domínio e RESTRITA a ele (name
# constraints: só esse nome DNS, nenhum endereço IP): mesmo confiada no Chaves (macOS), ela não serve para outro site.
# A chave da AC é apagada logo depois de assinar o certificado do servidor (a AC não assina mais nada); AC e
# certificado valem 90 dias e são refeitos juntos. Certificados em .sandbox-tls/ (fora do Git; chave do servidor com
# permissão 600). A confiança na AC é um passo seu (o script mostra o comando); sem ela o navegador alerta "conexão não
# particular".
#
# Porta: 443 (SANDBOX_HTTPS_PORT, no shell — não no .env do Compose). Túnel (tunnel.sh) e domínio local não convivem:
# um endereço por vez. Nada vai para a internet: o proxy publica só em 127.0.0.1 e o domínio só resolve nesta máquina.
# =============================================================================
set -Eeuo pipefail

# shellcheck source=lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage() { die "uso: $0 <domínio> | --stop"; }

recreate_app() {
  log INFO "recriando a aplicação com os links dos e-mails em $1 (cerca de 1 min; os dados ficam)"
  compose up -d --no-build app
  wait_ready 900
}

case "${1:-}" in
  "") usage ;;
  --stop)
    [[ $# -eq 1 ]] || usage
    require_docker
    stopped_host="$(local_host)"
    compose --profile https rm -sf https >/dev/null
    forget_local_host
    # só recria se a aplicação está no ar com os links no domínio (parada, fica parada; com túnel, o túnel manda)
    if [[ -z "$(public_url)" && "$(compose exec -T app printenv APP_BASE_URL 2>/dev/null || true)" == https://* ]]; then
      recreate_app "${APP_URL}"
    fi
    log INFO "domínio local encerrado; o sandbox segue em ${APP_URL} (remova a linha do domínio do arquivo hosts)"
    if [[ -n "${stopped_host}" ]]; then
      log INFO "para deixar de confiar na AC local: security delete-certificate -c \"AC local do sandbox - somente ${stopped_host}\" (e rm -rf .sandbox-tls)"
    fi
    exit 0 ;;
  -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
esac
[[ $# -eq 1 ]] || usage
HOST="$(tr '[:upper:]' '[:lower:]' <<<"$1")"
valid_local_host "${HOST}" || die "domínio inválido: '${1}' (ex.: cobranca.exemplo.com.br)"

require_docker
require_cmd openssl
[[ "${HTTPS_PORT}" =~ ^[0-9]+$ ]] || die "SANDBOX_HTTPS_PORT deve ser um número de porta"
[[ -z "$(public_url)" ]] || die "o túnel público está registrado ($(public_url)): derrube com ./scripts/sandbox/tunnel.sh --stop antes"
[[ "$(readiness_json)" == *'"status":"UP"}' ]] || die "o sandbox não está pronto em ${APP_URL}: rode ./scripts/sandbox/up.sh antes"

# Falha no meio (porta ocupada, aplicação que não volta): desfaz o registro do domínio e o proxy, para o próximo
# `compose` não recriar a aplicação com links num endereço que não responde
ext=""; csr=""; COMPLETED=false
on_exit() {
  # a chave da AC nunca fica em disco, nem se a geração falhar no meio
  rm -f ${ext:+"${ext}"} ${csr:+"${csr}"} "${TLS_DIR}/ca.key" "${TLS_DIR}/ca.srl"
  if [[ "${COMPLETED}" != true && -f "${LOCAL_HOST_FILE}" ]]; then
    compose --profile https rm -sf https >/dev/null 2>&1 || true
    forget_local_host
    log AVISO "domínio local desfeito; se a aplicação ficou com os links no domínio: ./scripts/sandbox/up.sh --no-build"
  fi
}
trap on_exit EXIT

# --- certificados (AC restrita ao domínio + certificado do servidor, sempre juntos) ----------------------------------
umask 077
mkdir -p "${TLS_DIR}"
chmod 700 "${TLS_DIR}"
CA_KEY="${TLS_DIR}/ca.key"; CA_PEM="${TLS_DIR}/ca.pem"; CA_HOST="${TLS_DIR}/ca.host"
SRV_KEY="${TLS_DIR}/server.key"; SRV_PEM="${TLS_DIR}/server.pem"; OPENSSL_LOG="${TLS_DIR}/openssl.log"

# AC com a restrição completa (domínio permitido, todo IP excluído)?
ca_restricted() {
  local text
  text="$(openssl x509 -noout -text -in "${CA_PEM}" 2>/dev/null || true)"
  [[ "${text}" == *Permitted*"DNS:${HOST}"*Excluded*"IP:0.0.0.0/0.0.0.0"* \
     && "${text}" == *Excluded*"IP:0:0:0:0:0:0:0:0/0:0:0:0:0:0:0:0"* ]]
}

# sem AC ou servidor, outro domínio, AC sem a restrição completa (formato anterior), algum deles a vencer em 7 dias ou
# servidor que não confere com a AC: refaz os dois (a AC nova precisa ser confiada de novo)
if [[ ! -s "${CA_PEM}" || ! -s "${SRV_PEM}" || ! -s "${SRV_KEY}" || "$(cat "${CA_HOST}" 2>/dev/null)" != "${HOST}" ]] \
    || ! ca_restricted \
    || ! openssl x509 -checkend 604800 -noout -in "${CA_PEM}" >/dev/null 2>&1 \
    || ! openssl x509 -checkend 604800 -noout -in "${SRV_PEM}" >/dev/null 2>&1 \
    || ! openssl verify -CAfile "${CA_PEM}" "${SRV_PEM}" >/dev/null 2>&1; then
  log INFO "gerando a AC local restrita a ${HOST} e o certificado do servidor"
  rm -f "${CA_KEY}" "${CA_PEM}" "${CA_HOST}" "${SRV_KEY}" "${SRV_PEM}" "${TLS_DIR}/ca.srl"
  openssl req -x509 -newkey rsa:3072 -sha256 -days 90 -nodes -keyout "${CA_KEY}" -out "${CA_PEM}" \
    -subj "/O=Gestor de Cobranca (sandbox local)/CN=AC local do sandbox - somente ${HOST}" \
    -addext "basicConstraints=critical,CA:TRUE,pathlen:0" \
    -addext "keyUsage=critical,keyCertSign,cRLSign" \
    -addext "nameConstraints=critical,permitted;DNS:${HOST},excluded;IP:0.0.0.0/0.0.0.0,excluded;IP:0:0:0:0:0:0:0:0/0:0:0:0:0:0:0:0" \
    2>"${OPENSSL_LOG}" || die "openssl não gerou a AC (detalhes em ${OPENSSL_LOG})"
  ext="$(mktemp)"; csr="$(mktemp)"
  printf '%s\n' "basicConstraints=critical,CA:FALSE" "keyUsage=critical,digitalSignature,keyEncipherment" \
    "extendedKeyUsage=serverAuth" "subjectAltName=DNS:${HOST}" >"${ext}"
  openssl req -newkey rsa:2048 -nodes -keyout "${SRV_KEY}" -out "${csr}" -subj "/CN=${HOST}" \
    2>"${OPENSSL_LOG}" || die "openssl não gerou a chave do servidor (detalhes em ${OPENSSL_LOG})"
  openssl x509 -req -in "${csr}" -CA "${CA_PEM}" -CAkey "${CA_KEY}" -CAcreateserial -CAserial "${TLS_DIR}/ca.srl" \
    -days 89 -sha256 -extfile "${ext}" -out "${SRV_PEM}" 2>"${OPENSSL_LOG}" \
    || die "openssl não assinou o certificado do servidor (detalhes em ${OPENSSL_LOG})"
  printf '%s\n' "${HOST}" >"${CA_HOST}"
fi
ca_restricted || die "a AC local não saiu com a restrição de nome (openssl sem suporte a nameConstraints?)"
# a AC não assina mais nada: sem a chave em disco, ninguém emite outro certificado confiado por ela (vale também para
# a AC reaproveitada; o on_exit repete a limpeza se algo falhar antes daqui)
rm -f "${CA_KEY}" "${TLS_DIR}/ca.srl"
chmod 600 "${SRV_KEY}"
chmod 644 "${SRV_PEM}" "${CA_PEM}"
umask 022

# --- proxy e aplicação -------------------------------------------------------------------------------------------------
printf '%s\n' "${HOST}" >"${LOCAL_HOST_FILE}"
URL="$(local_url)"
log INFO "subindo o proxy HTTPS local em 127.0.0.1:${HTTPS_PORT} (perfil https)"
compose --profile https rm -sf https >/dev/null
compose --profile https up -d --no-build --no-deps https \
  || die "o proxy não subiu (porta ${HTTPS_PORT} ocupada? troque com SANDBOX_HTTPS_PORT)"
if [[ "$(compose exec -T app printenv APP_BASE_URL 2>/dev/null)" != "${URL}" ]]; then
  recreate_app "${URL}"
fi
[[ "$(compose exec -T app printenv APP_BASE_URL 2>/dev/null)" == "${URL}" ]] || die "a aplicação não assumiu ${URL}"

# confere pelo proxy, sem depender do arquivo hosts nem da confiança do navegador
check="$(curl -sS --max-time 20 --cacert "${CA_PEM}" --resolve "${HOST}:${HTTPS_PORT}:127.0.0.1" \
  -o /dev/null -w '%{http_code}' "${URL}/actuator/health/readiness" || true)"
[[ "${check}" == 200 ]] || die "o proxy respondeu HTTP '${check}' em ${URL} (logs: docker compose -p ${COMPOSE_PROJECT} logs https)"

if ! command -v security >/dev/null 2>&1; then
  trust="  Confie na AC local no sistema ou no navegador (fora do macOS, ex.: trust anchor \"${CA_PEM}\"; no Firefox,
  Configurações → Privacidade → Certificados → Importar)."
elif security verify-cert -c "${SRV_PEM}" -p ssl -s "${HOST}" >/dev/null 2>&1; then
  trust="  AC local já confiada nesta máquina."
else
  trust="  Falta confiar na AC local (uma vez por AC; pede a senha do Mac; vale só para TLS em ${HOST}):
    security add-trusted-cert -r trustRoot -p ssl -s ${HOST} -k ~/Library/Keychains/login.keychain-db \"${CA_PEM}\"
  Depois feche e abra o navegador. (Firefox: Configurações → Privacidade → Certificados → Importar, se ele não
  usar o Chaves do macOS.)"
fi
if grep -Eq "^[[:space:]]*127\.0\.0\.1([[:space:]]+[^[:space:]#]+)*[[:space:]]+${HOST//./\\.}([[:space:]]|#|$)" /etc/hosts 2>/dev/null; then
  hosts="  /etc/hosts já aponta ${HOST} para 127.0.0.1."
else
  hosts="  Falta o arquivo hosts: sudo sh -c 'echo \"127.0.0.1 ${HOST}\" >> /etc/hosts'"
fi

cat >&2 <<MSG

  Sandbox em ${URL}  (só nesta máquina)
${hosts}
${trust}

  Assessoria:         ${URL}/login
  Portal do credor:   ${URL}/credor/aurora/entrar  (ou o endereço próprio do credor: /credor/aurora/<slug>/entrar)
  Portal do devedor:  ${URL}/portal/aurora-banco-horizonte
  Links enviados por e-mail (Mailpit: http://localhost:${MAIL_PORT}) saem com ${URL}.

  Ao terminar: ./scripts/sandbox/https-local.sh --stop  (e remova a linha do arquivo hosts)

MSG
printf '%s\n' "${URL}"
COMPLETED=true
