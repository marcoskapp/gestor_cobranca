#!/bin/bash
# =============================================================================
# Funções comuns dos scripts do sandbox de demonstração (docs/tecnico/operacao/sandbox.md).
# =============================================================================

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
readonly REPO_ROOT
readonly COMPOSE_FILE="${REPO_ROOT}/infra/docker/sandbox/compose.yml"
readonly COMPOSE_PROJECT=gestor-cobranca-sandbox
readonly APP_PORT="${SANDBOX_APP_PORT:-58080}"
readonly MAIL_PORT="${SANDBOX_MAIL_PORT:-58025}"
readonly DB_PORT="${SANDBOX_DB_PORT:-55432}"
readonly APP_URL="http://localhost:${APP_PORT}"

# Mapa chave → valor compatível com o Bash 3.2 do macOS (sem `declare -A`): cada chave vira a variável
# KV_<chave normalizada>. Chaves usadas: assessoria, pessoa e tipo de id (letras, números e ':').
kv_set() { printf -v "KV_${1//[^a-zA-Z0-9]/_}" '%s' "$2"; }
kv_get() { local name="KV_${1//[^a-zA-Z0-9]/_}"; printf '%s' "${!name:-}"; }

log() { printf '%s [%s] %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "${1}" "${2}" >&2; }
die() { log ERRO "$1"; exit 1; }

require_cmd() {
  local c
  for c in "$@"; do
    command -v "${c}" >/dev/null 2>&1 || die "comando obrigatório ausente: ${c}"
  done
}

require_docker() {
  require_cmd docker curl
  docker info >/dev/null 2>&1 || die "o Docker não está acessível (daemon parado ou sem permissão)"
  docker compose version >/dev/null 2>&1 || die "Docker Compose v2 ausente (comando 'docker compose')"
}

readonly APP_IMAGE=gestor-cobranca-sandbox/app:local

# Endereço público https do túnel em uso (gravado por tunnel.sh, apagado por tunnel.sh --stop, down.sh e reset.sh).
# Enquanto existe, a aplicação sobe com ele em APP_BASE_URL: os links enviados por e-mail (portal do devedor, canal com o
# credor, ativação) saem em https e abrem de qualquer aparelho. Fica fora do git (.gitignore).
readonly PUBLIC_URL_FILE="${REPO_ROOT}/.sandbox-public-url"

# Só aceita o formato que o tunnel.sh grava; qualquer outro conteúdo é tratado como "sem túnel".
public_url() {
  local url
  url="$(head -n 1 "${PUBLIC_URL_FILE}" 2>/dev/null || true)"
  if [[ "${url}" =~ ^https://[a-z0-9-]+\.trycloudflare\.com$ ]]; then
    printf '%s' "${url}"
  fi
}

# Domínio local em https em uso (gravado por https-local.sh, apagado por https-local.sh --stop, down.sh e reset.sh):
# o sandbox abre em https://<domínio> nesta máquina (o domínio aponta para 127.0.0.1 no arquivo hosts), por um proxy
# local com certificado gerado aqui (.sandbox-tls/). Enquanto existe, a aplicação sobe com esse endereço em APP_BASE_URL.
# Arquivo e certificados ficam fora do git (.gitignore). Túnel e domínio local não convivem (um endereço por vez).
readonly LOCAL_HOST_FILE="${REPO_ROOT}/.sandbox-local-host"
readonly TLS_DIR="${REPO_ROOT}/.sandbox-tls"
readonly HTTPS_PORT="${SANDBOX_HTTPS_PORT:-443}"

# Nome DNS válido (minúsculas), com ao menos um ponto, que não seja do túnel nem localhost.
valid_local_host() {
  [[ "$1" =~ ^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$ ]] \
    && [[ "$1" != *.trycloudflare.com && "$1" != localhost* && ! "$1" =~ ^[0-9.]+$ && ${#1} -le 253 ]]
}

# Domínio local registrado (só se tiver formato válido; qualquer outro conteúdo é tratado como "sem domínio local").
local_host() {
  local host
  host="$(head -n 1 "${LOCAL_HOST_FILE}" 2>/dev/null || true)"
  if valid_local_host "${host}"; then
    printf '%s' "${host}"
  fi
}

# https://<domínio local>[:porta] do domínio registrado (vazio sem registro).
local_url() {
  local host
  host="$(local_host)"
  [[ -n "${host}" ]] || return 0
  if [[ "${HTTPS_PORT}" == 443 ]]; then printf 'https://%s' "${host}"; else printf 'https://%s:%s' "${host}" "${HTTPS_PORT}"; fi
}

compose() {
  local url
  url="$(public_url)"
  [[ -n "${url}" ]] || url="$(local_url)"
  SANDBOX_PUBLIC_URL="${url}" SANDBOX_LOCAL_HOST="$(local_host)" SANDBOX_TLS_DIR="${TLS_DIR}" \
    docker compose -p "${COMPOSE_PROJECT}" -f "${COMPOSE_FILE}" "$@"
}

forget_public_url() { rm -f "${PUBLIC_URL_FILE}"; }
forget_local_host() { rm -f "${LOCAL_HOST_FILE}"; }

# Contêiner do proxy HTTPS local em execução.
https_running() { [[ -n "$(compose --profile https ps -q --status running https 2>/dev/null)" ]]; }

# Contêiner do túnel em execução.
tunnel_running() { [[ -n "$(compose --profile tunnel ps -q --status running tunnel 2>/dev/null)" ]]; }

# Último endereço publicado pelo túnel (logs do contêiner atual).
tunnel_logged_url() {
  compose --profile tunnel logs tunnel 2>/dev/null | grep -Eo 'https://[a-z0-9-]+\.trycloudflare\.com' \
    | grep -v '^https://api\.' | tail -1 || true
}

# Espera a aplicação ficar pronta (aplicação no ar e carga de dados fictícios concluída): wait_ready <segundos>.
wait_ready() {
  local deadline=$(( $(date +%s) + $1 )) last_phase="" body phase
  while true; do
    body="$(readiness_json)"
    if [[ "${body}" == *'"status":"UP"}' ]]; then   # situação geral (fim do JSON), não a de um componente
      return 0
    fi
    phase="$(sed -n 's/.*"phase":"\([^"]*\)".*/\1/p' <<<"${body}")"
    if [[ -n "${phase}" && "${phase}" != "${last_phase}" ]]; then
      log INFO "carga do sandbox: ${phase}"
      last_phase="${phase}"
    fi
    if [[ "${body}" == *'"state":"FAILED"'* ]]; then
      compose logs --tail 80 app >&2 || true
      die "a carga de dados do sandbox falhou (detalhes acima; logs completos: docker compose -p ${COMPOSE_PROJECT} logs app)"
    fi
    if [[ "$(compose ps --status exited --services 2>/dev/null)" == *app* ]]; then
      compose logs --tail 80 app >&2 || true
      die "o contêiner da aplicação parou (logs acima)"
    fi
    (( $(date +%s) < deadline )) || die "tempo esgotado aguardando a prontidão; acompanhe com: docker compose -p ${COMPOSE_PROJECT} logs -f app"
    sleep 5
  done
}

# Imagem da aplicação (infra/docker/app/Dockerfile). Construída com `docker build` (e não `compose build`) para
# aceitar SANDBOX_BUILD_NETWORK=host sem exigir permissões extras do Buildx em ambientes com proxy local.
build_app_image() {
  local network=()
  if [[ -n "${SANDBOX_BUILD_NETWORK:-}" && "${SANDBOX_BUILD_NETWORK}" != default ]]; then
    network=(--network "${SANDBOX_BUILD_NETWORK}")
  fi
  docker build ${network[@]+"${network[@]}"} -f "${REPO_ROOT}/infra/docker/app/Dockerfile" \
    --build-arg "NODE_IMAGE=${SANDBOX_NODE_IMAGE:-node:22-bookworm-slim}" \
    --build-arg "MAVEN_IMAGE=${SANDBOX_MAVEN_IMAGE:-maven:3.9-eclipse-temurin-21}" \
    --build-arg "JRE_IMAGE=${SANDBOX_JRE_IMAGE:-eclipse-temurin:21-jre-noble}" \
    -t "${APP_IMAGE}" "${REPO_ROOT}"
}

# Linhas (sem comentários) do arquivo de tokens de demonstração da API pública, lido de dentro do contêiner:
# token_id, assessoria, credor, nome, escopos, token — separados por tabulação.
sandbox_tokens() {
  compose exec -T app cat /sandbox-data/api-tokens.txt 2>/dev/null | grep -v '^#' | grep -v '^$'
}

# Cofre do autenticador das pessoas do credor de demonstração (gerado pela ativação, volume do sandbox, permissão 600):
# assessoria, e-mail, perfil, segredo Base32, chave hexadecimal — separados por tabulação. Nunca imprima nem grave
# fora de um arquivo temporário 600; quem chama decide o destino.
sandbox_creditor_mfa() {
  compose exec -T app cat /sandbox-data/creditor-mfa.txt </dev/null 2>/dev/null | grep -v '^#' | grep -v '^$'
}

# totp_code <chave hexadecimal> <passo> → código de 6 dígitos (RFC 6238, HMAC-SHA1), com o OpenSSL (macOS sem base32).
totp_code() {
  local hex="$1" step="$2" mac offset word
  mac="$(printf '%016x' "${step}" | xxd -r -p | openssl dgst -sha1 -mac HMAC -macopt "hexkey:${hex}" -binary | xxd -p -c 64)"
  offset=$(( 16#${mac:39:1} ))
  word=$(( 16#${mac:$((offset * 2)):8} & 0x7fffffff ))
  printf '%06d' $(( word % 1000000 ))
}

# Passo TOTP atual (30 s) e segundos até o próximo.
totp_step() { printf '%d' $(( $(date +%s) / 30 )); }
totp_seconds_left() { printf '%d' $(( 30 - $(date +%s) % 30 )); }

# Índice dos PDFs fictícios de demonstração da Importação PDF (gerados pela carga no volume do sandbox):
# assessoria, credor, carteira, arquivo, finalidade — separados por tabulação.
sandbox_pdf_index() {
  compose exec -T app cat /sandbox-data/pdfs/index.tsv 2>/dev/null | grep -v '^#' | grep -v '^$'
}

# sandbox_pdf <assessoria> <arquivo> → conteúdo do PDF de demonstração (stdout, binário). Sem stdin (</dev/null): o
# `exec` consumiria a entrada de quem chama em laço (while read … <<< índice).
sandbox_pdf() {
  compose exec -T app cat "/sandbox-data/pdfs/$1/$2" </dev/null
}

# Estado de prontidão (UP só depois da carga de dados fictícios) e detalhes da carga, se publicados.
readiness_json() {
  # sem -f: em 503 (fora de prontidão) o corpo traz a etapa e a falha da carga
  curl -sS --max-time 5 "${APP_URL}/actuator/health/readiness" 2>/dev/null || true
}

print_summary() {
  local tunnel_line="" url
  url="$(public_url)"
  if [[ -n "${url}" ]]; then
    tunnel_line=$'\n'"  Túnel (https) .... ${url}  (links dos e-mails saem com este endereço)"
  elif [[ -n "$(local_url)" ]]; then
    tunnel_line=$'\n'"  Domínio local .... $(local_url)  (só nesta máquina; links dos e-mails saem com este endereço)"
  fi
  cat >&2 <<EOF

  Sandbox do Gestor de Cobrança no ar (dados FICTÍCIOS)

  Aplicação ........ ${APP_URL}${tunnel_line}
  Swagger (API) .... ${APP_URL}/swagger-ui/index.html  (aberto sem login no sandbox; chamadas pedem token)
  Mailpit (e-mails)  http://localhost:${MAIL_PORT}
  PostgreSQL ....... localhost:${DB_PORT} (banco cobranca; somente para inspeção)

  Assessorias (campo "Assessoria" do login): aurora, boreal   |   plataforma: plataforma
  Usuários: <perfil>@<assessoria>.exemplo.test (ex.: gestor@aurora.exemplo.test)
            administrador da plataforma: admin@plataforma.exemplo.test
  Senha de demonstração: ${SANDBOX_DEMO_PASSWORD:-Sandbox@2026!}

  API pública: tokens de demonstração em ./scripts/sandbox/tokens.sh · docs em ${APP_URL}/public-api/docs
  Importação PDF: PDFs fictícios de demonstração em ./scripts/sandbox/pdfs.sh (copia para ./sandbox-pdfs/)
  Portal do credor: ${APP_URL}/credor/aurora/entrar  (hzn-financeiro@credor.exemplo.test, mesma senha;
            código do autenticador: ./scripts/sandbox/credor-codigo.sh aurora hzn-financeiro)
  Lista completa de usuários e roteiro de demonstração: docs/tecnico/operacao/sandbox.md
EOF
}
