# Sandbox de demonstração

Ambiente completo do Gestor de Cobrança que sobe com **um comando**, já com dados **fictícios** em todas as telas principais: duas assessorias, um usuário ativo para cada perfil e casos em vários estágios da operação. A `aurora` tem **31 credores, 85 carteiras, 20 negociadores em 4 equipes e 12 meses de histórico** (§3a), inclusive um credor B2B só com empresas devedoras (§3b); a `boreal`, três credores com quatro carteiras cada e só o presente. Serve para demonstração, treinamento e testes exploratórios. **Nunca** use com dados reais nem como base para produção.

> Tudo aqui é inventado: nomes, empresas, CPFs/CNPJs (dígitos verificadores válidos, números gerados ao acaso), e-mails no domínio reservado `exemplo.test` e telefones que só chegam aos simuladores. Nenhuma mensagem, ligação, Pix ou chamada de IA sai do ambiente.

## 1. Subir, parar e recriar

Pré-requisitos (detalhes, versões mínimas, memória, disco e portas no [README](../../../README.md#sandbox-de-demonstração)): Docker Engine 23+ com Compose v2+, `bash`, `curl` e `git` (o `verify.sh` também usa `jq`); 6 GB de memória para o Docker recomendados. Não é preciso JDK, Maven nem Node: o build acontece dentro da imagem.

```bash
./scripts/sandbox/up.sh            # constrói a imagem, sobe tudo e espera a carga terminar (1º build: alguns minutos)
./scripts/sandbox/up.sh --no-build # sobe de novo reaproveitando a imagem já construída
./scripts/sandbox/verify.sh        # verificação de fumaça: logins por perfil, volumes, isolamento entre assessorias e API pública
./scripts/sandbox/tokens.sh        # tokens de demonstração da API pública (segredos exibidos só aqui)
./scripts/sandbox/credor-codigo.sh aurora hzn-financeiro   # código do autenticador de uma pessoa do credor (§2c)
./scripts/sandbox/audit.sh         # auditoria da interface perfil a perfil (§4c)
./scripts/sandbox/down.sh          # para, mantendo os dados
./scripts/sandbox/reset.sh         # apaga os volumes do sandbox e recria do zero (pede confirmação; --yes dispensa)
```

O `up.sh` só termina quando a aplicação está no ar **e** a carga de dados foi concluída (grupo de prontidão `/actuator/health/readiness`, que inclui `sandboxSeed`). A carga leva **cerca de 6 a 7 minutos** (antes do histórico, ~45 s), dos quais ~5,5 min são o histórico de 12 meses da `aurora`; com o cache do build pronto, o `reset.sh` completo levou ~7 min; o progresso aparece no terminal (`carga do sandbox: aurora: histórico 2026-03`…) e em `docker compose -p gestor-cobranca-sandbox logs -f app`. Durante o histórico, `components.sandboxSeed.details.demoClock` mostra a data simulada. **Não use o sandbox enquanto a carga roda**: o relógio da aplicação está deslocado para o passado e um login feito nesse intervalo nasce com a data simulada (a sessão expira ao fim da carga; basta entrar de novo).

| Serviço | Endereço | Observação |
| --- | --- | --- |
| Aplicação (frontend + API) | http://localhost:58080 | frontend servido pelo backend (ADR-0007) |
| Swagger da API interna | http://localhost:58080/swagger-ui/index.html | **aberto sem login no sandbox** (decisão 643): grupos "API interna" e "API pública v1" no seletor do topo. Para executar chamadas (*Try it out*), clique em **Authorize** e cole o `accessToken` de um login (§2a) |
| Especificações OpenAPI | http://localhost:58080/v3/api-docs/interna · http://localhost:58080/v3/api-docs/public-v1 · http://localhost:58080/v3/api-docs/swagger-config | abertas sem login no sandbox (JSON) |
| Mailpit (e-mails) | http://localhost:58025 | links de ativação, alertas de segurança e e-mails aos devedores fictícios; preservados entre subidas (volume `sandbox-mail`) |
| PostgreSQL | `localhost:55432`, banco `cobranca` | só para inspeção; usuário `app_runtime_login` / `app_runtime_sandbox` (sujeito a RLS) |

O sandbox é um projeto Compose separado (`gestor-cobranca-sandbox`, arquivo [`infra/docker/sandbox/compose.yml`](../../../infra/docker/sandbox/compose.yml)), com volumes próprios e portas que não colidem com o ambiente de desenvolvimento (`infra/docker/docker-compose.yml`: 5432, 1025, 8025; backend 8080; `ng serve` 4200). As portas ficam presas a `127.0.0.1` e podem ser trocadas com `SANDBOX_APP_PORT`, `SANDBOX_MAIL_PORT` e `SANDBOX_DB_PORT`.

**Registro de imagens interno ou sem acesso ao Docker Hub.** As imagens base são parâmetros: `SANDBOX_NODE_IMAGE`, `SANDBOX_MAVEN_IMAGE`, `SANDBOX_JRE_IMAGE`, `SANDBOX_POSTGRES_IMAGE` e `SANDBOX_MAILPIT_IMAGE` (padrões: imagens oficiais `node:22-bookworm-slim`, `maven:3.9-eclipse-temurin-21`, `eclipse-temurin:21-jre-noble`, `postgres:16-alpine`, `axllent/mailpit:v1.27.10`). Atrás de proxy local, `SANDBOX_BUILD_NETWORK=host` faz o build usar a rede do host.

## 2. Acesso

Senha de demonstração de **todos** os usuários: `Sandbox@2026!` (trocável com `SANDBOX_DEMO_PASSWORD` antes da primeira subida). No login, o campo **Assessoria** recebe o identificador da assessoria (`aurora`, `boreal` ou `plataforma`).

**Administrador da plataforma** — assessoria `plataforma`, e-mail `admin@plataforma.exemplo.test`: provisiona e suspende assessorias.

Usuários das assessorias — e-mail `<usuário>@<assessoria>.exemplo.test`:

| Usuário | Perfil | Escopo de credores | Aurora Cobrança (`aurora`) | Boreal Crédito (`boreal`) |
| --- | --- | --- | --- | --- |
| `admin` | Administrador (`ADMIN`) | todos | Helena Prado | Sérgio Albuquerque |
| `gestor` | Gestor (`GESTOR`) | todos | Rafael Monteiro | Mônica Teixeira |
| `supervisor` | Supervisor (`SUPERVISOR`) | todos | Camila Torres | André Paiva |
| `operador` | Operador (`OPERADOR`), alçada **pleno** | todos | Lucas Ferraz | Juliana Costa |
| `operador2` | Operador (`OPERADOR`), alçada **júnior** | **só o 1º credor** | Bianca Nogueira | Caio Martins |
| `financeiro` | Financeiro (`FINANCEIRO`) | todos | Marcos Viana | Tereza Lima |
| `auditor` | Auditor (`AUDITOR`) | todos | Patrícia Leal | Roberto Assis |
| `juridico` | Jurídico (`JURIDICO`) | todos | Eduardo Sales | Vanessa Moura |
| `advogado` | Advogado parceiro (`ADVOGADO_PARCEIRO`) | **só o 1º credor** | Fernanda Rocha | Henrique Dias |
| `analista` | Analista de carteiras (`ANALISTA_CARTEIRA`) | todos | Gustavo Pires | Priscila Neves |
| `estrategia` | Estratégia de cobrança (`ESTRATEGIA`) | todos | Larissa Campos | Daniel Freitas |
| `qualidade` | Monitoria e qualidade (`QUALIDADE`) | todos | Renata Duarte | Simone Arruda |
| `compliance` | Compliance e privacidade (`COMPLIANCE`) | todos | Otávio Brandão | Fábio Rezende |
| `integracao` | Integrações (`INTEGRACAO`) | todos | Igor Matos | Natália Prates |

Exemplo: `gestor@aurora.exemplo.test` / `Sandbox@2026!`, assessoria `aurora`.

**MFA.** No sandbox nenhum perfil tem MFA obrigatório (`app.security.mfa.required-for-roles` vazio em `application-sandbox.yml`, decisão 633), para a demonstração entrar direto com a senha publicada. Para demonstrar o MFA: entre com qualquer usuário, vá em **Minha conta → Autenticador**, cadastre um aplicativo TOTP e, a partir daí, o login daquele usuário pede o código. O código de produção não muda; em produção a lista de perfis obrigatórios continua a de `application.yml`.

**Limites de segurança continuam valendo:** bloqueio progressivo após 5 senhas erradas (o administrador desbloqueia em Administração → Usuários), 20 logins por minuto por IP, sessão de 30 min de inatividade e senha que expira em 90 dias (se o volume do sandbox ficar mais que isso, use `reset.sh`).

### 2c. Portal do credor (pessoas do credor de demonstração)

O portal do credor (`/credor/<assessoria>/entrar`) vem liberado para o **1º credor de cada assessoria** (Banco Horizonte
na `aurora`, Coop Sertão na `boreal`), para o **2º credor da `aurora`** (Varejo Estrela) e para o **credor B2B da `aurora`** (§3b). As pessoas do credor são
convidadas pela assessoria e ativadas pela carga pelo fluxo real (link do convite no Mailpit, cadastro do autenticador
e senha de demonstração):

| Pessoa (`<pessoa>@credor.exemplo.test`) | Perfil no portal | Credor |
| --- | --- | --- |
| `hzn-gestao`, `hzn-financeiro`, `hzn-juridico`, `hzn-compliance`, `hzn-consulta` | Gestão de recuperação, Financeiro, Jurídico, Compliance, Consulta | Banco Horizonte (`aurora`) |
| `est-consulta` | Consulta | Varejo Estrela (`aurora`) |
| `b2b-gestao`, `b2b-financeiro`, `b2b-juridico` | Gestão de recuperação, Financeiro, Jurídico | credor B2B (`aurora`, §3b) |
| `csr-gestao`, `csr-financeiro`, `csr-juridico`, `csr-compliance`, `csr-consulta` | os mesmos cinco | Coop Sertão (`boreal`) |

**Como entrar:**

1. Espere o `up.sh` terminar (prontidão `UP`: a carga terminou e o relógio voltou ao tempo real). Não entre durante a carga.
2. Abra `http://localhost:58080/credor/aurora/entrar`; e-mail `hzn-financeiro@credor.exemplo.test`, senha de demonstração.
3. No terminal: `./scripts/sandbox/credor-codigo.sh aurora hzn-financeiro` — mostra o código atual e os segundos que
   faltam (se faltarem menos de 5 s, espera o próximo). Digite o código na tela.
4. Para aceitar um demonstrativo ou informar um pagamento, a tela pede um código de novo: rode o script outra vez
   **depois que o código anterior vencer** (o mesmo código não vale duas vezes para a mesma pessoa).

**O MFA do credor nunca é dispensado no sandbox** (a dispensa da decisão 633 vale só para os usuários internos): o
segredo de cada pessoa é o que a própria ativação gerou, guardado em `/sandbox-data/creditor-mfa.txt` (volume do
sandbox, permissão 600) e lido pelo script de dentro do contêiner; o código é calculado na máquina com o OpenSSL e
nunca é gravado (decisão 1564). Para cadastrar no celular de quem demonstra:
`./scripts/sandbox/credor-codigo.sh aurora hzn-financeiro --uri` (mostra o `otpauth://`; não compartilhe).

**Cuidados:** cada código vale **uma vez por pessoa** — repetir conta como erro e **5 erros bloqueiam** a pessoa. O
`verify.sh` e o `audit.sh` também entram como algumas dessas pessoas (cada um espera um código novo e encerra a sessão
ao fim). Pessoa bloqueada ou que perdeu o autenticador: como `gestor` da assessoria, ficha do credor → **Portal do
credor** → **Refazer acesso** (um convite novo chega ao Mailpit; o segredo do cofre deixa de valer até a nova ativação,
ou rode `reset.sh`). **Túnel:** suba `tunnel.sh` só depois da prontidão; os links de convite e de redefinição passam a
sair com o endereço https do túnel, e o Mailpit continua só em `127.0.0.1` (o túnel aponta só para a aplicação).

**Marca própria do credor (fictícia).** O Banco Horizonte da `aurora` tem endereço próprio
`http://localhost:58080/credor/aurora/horizonte-demo/entrar`, com cores (#1F4E79 e #0E7C66) e um logotipo **gerado por
código** (`DemoLogo`: sol e barras, sem marca real); as pessoas `hzn-*` entram por ele (o endereço da assessoria leva ao
do credor depois da entrada). O 3º credor da `aurora` (Vale Conecta, sem portal liberado) tem `sem-portal-demo`, que
responde com a marca neutra, igual a um endereço inexistente. Para mudar: `gestor` → ficha do credor → Portal do credor
→ **Configurações do portal**.

O que a carga deixa no portal do Banco Horizonte (Início com números, "Aguardando você" e "Minha atividade"):
demonstrativo enviado há 14 dias com o **prazo vencido**, demonstrativo enviado hoje e **aceito** pelo Financeiro do
credor, o seguinte só calculado (tela interna), contestação com **pedido ao credor aguardando** e outra **respondida**
pelo Jurídico do credor (com documento fictício na quarentena), pagamento **informado** pela Gestão do credor e
**recusado** pelo Financeiro da assessoria com o motivo para o credor. Como `financeiro@aurora…`, a fila de aprovação
de pagamentos e a ficha do demonstrativo mostram a origem "portal do credor".

### 2a. Documentação da API interna (Swagger)

No sandbox, a interface do Swagger e as especificações `/v3/api-docs` de **todos os grupos** abrem no navegador **sem login** (decisão 643, aprovada pelo responsável). Só a leitura da documentação é liberada: as chamadas à API continuam exigindo o token de um usuário, com as permissões do perfil dele.

```bash
# accessToken do gestor da aurora, para o botão Authorize do Swagger (ou para usar no curl)
curl -s http://localhost:58080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"tenant":"aurora","email":"gestor@aurora.exemplo.test","password":"Sandbox@2026!"}' | jq -r .accessToken
```

A liberação existe só com o perfil Spring `sandbox` **e** `app.sandbox.api-docs.public=true` (definida em `application-sandbox.yml`), e a aplicação não sobe se o perfil `sandbox` for combinado com `prod` ou se `app.environment` ≠ `sandbox` (`SandboxProfileGuard`). Nos demais ambientes nada muda: a documentação interna exige login (local/homologação) e fica desligada em produção.

### 2b. Acesso externo por túnel (Cloudflare Quick Tunnel)

Para mostrar o sandbox a quem está fora da sua máquina, sem abrir porta nem ter conta na Cloudflare:

```bash
./scripts/sandbox/tunnel.sh          # sobe o túnel e mostra https://<aleatório>.trycloudflare.com
./scripts/sandbox/tunnel.sh --stop   # derruba e volta os links para http://localhost:58080
```

O túnel é o serviço `tunnel` do próprio Compose (perfil `tunnel`, imagem `cloudflare/cloudflared` fixada em `SANDBOX_CLOUDFLARED_IMAGE`). Ele fala com a aplicação pela rede interna `edge` com IP fixo (`SANDBOX_TUNNEL_IP`, padrão `172.30.58.10`, na faixa `SANDBOX_EDGE_SUBNET`, padrão `172.30.58.0/24` — troque as duas se colidirem com a sua rede), e esse IP é um dos dois proxies confiáveis da aplicação (`APP_HTTP_TRUSTED_PROXIES`; o outro é o proxy HTTPS local do §2d). Assim a aplicação aceita o `X-Forwarded-Proto: https` e o `X-Forwarded-For` do túnel: reconhece a origem pública como a sua própria (login e renovação de sessão de mesma origem, sem liberar a origem no CORS) e registra no log de acesso e no limite de login o IP real de quem acessa (decisão 689).

**Não use um `cloudflared` rodando direto na sua máquina** (`cloudflared tunnel --url http://127.0.0.1:58080`): a conexão chega à aplicação pelo encaminhamento de porta do Docker, de um endereço que ela não trata como proxy; o cabeçalho `X-Forwarded-Proto` é ignorado, a página vem por `https://…trycloudflare.com` mas a aplicação se vê em `http://…`, e o CORS recusa o login como origem cruzada (**403, "sem permissão"**). Confiar no gateway do Docker para contornar isso deixaria qualquer processo local forjar o IP do cliente — por isso o túnel roda dentro do Compose.

**Links dos e-mails em https (decisão 1080).** O envio de link exige endereço `https://` (link de acesso a dado pessoal não trafega sem criptografia), e o endereço do túnel só é conhecido depois que ele sobe. Por isso o `tunnel.sh` grava o endereço em `.sandbox-public-url` (fora do git) e **recria a aplicação** com ele em `APP_BASE_URL` (`SANDBOX_PUBLIC_URL` no `compose.yml`; o endereço do portal herda o mesmo valor). A aplicação reinicia (cerca de 1 minuto; os dados ficam), e os links do portal do devedor, do canal com o credor e da ativação passam a sair com `https://….trycloudflare.com`, abrindo também no celular (as URLs públicas de webhook de pagamento e de telefonia, que herdam `APP_BASE_URL`, também passam a apontar para o túnel). Enquanto o arquivo existe, o `up.sh` mantém o endereço (se o túnel não estiver mais rodando, ele avisa e volta para `localhost`). O `tunnel.sh --stop`, o `down.sh` e o `reset.sh` apagam o arquivo, e o `--stop` recria a aplicação com `http://localhost:58080`. O `verify.sh` confere que o túnel registrado está rodando, que publicou esse mesmo endereço e que a aplicação monta os links com ele; sem túnel, que os links usam `http://localhost:58080`. Um contêiner de túnel parado é descartado antes de subir de novo (os logs dele guardam o endereço antigo, já morto). Sem túnel, o envio de link continua recusado ("deve ser um endereço https://"), como em produção sem certificado.

**Atenção:** com o túnel no ar, qualquer pessoa com o endereço chega ao login, e a senha de demonstração é pública. Use só com os dados fictícios e derrube ao terminar. O endereço muda a cada subida do túnel: links enviados antes deixam de abrir.

### 2d. Domínio próprio em https, só nesta máquina

Para uma apresentação com o endereço da assessoria no navegador (ex.: `https://cobranca.exemplo.com.br`) sem publicar nada na internet:

```bash
sudo sh -c 'echo "127.0.0.1 cobranca.exemplo.com.br" >> /etc/hosts'   # o domínio passa a apontar para esta máquina
./scripts/sandbox/https-local.sh cobranca.exemplo.com.br               # certificado, proxy e links em https://<domínio>
security add-trusted-cert -r trustRoot -p ssl -s cobranca.exemplo.com.br -k ~/Library/Keychains/login.keychain-db .sandbox-tls/ca.pem   # uma vez por AC (macOS)
./scripts/sandbox/https-local.sh --stop                                # ao terminar (e remova a linha do /etc/hosts)
security delete-certificate -c "AC local do sandbox - somente cobranca.exemplo.com.br"   # retire a confiança na AC (macOS)
```

- **Proxy**: serviço `https` do Compose (perfil `https`, imagem `nginx` fixada em `SANDBOX_NGINX_IMAGE`), publicado só em `127.0.0.1:443` (`SANDBOX_HTTPS_PORT` troca a porta). Ele repassa só para a aplicação (`app:8080`; o Mailpit continua em `http://localhost:58025`) e responde 421 a qualquer outro nome. Fica na rede `edge` com IP fixo (`SANDBOX_HTTPS_PROXY_IP`, padrão `172.30.58.11`), segundo proxy confiável da aplicação, pelo mesmo motivo do túnel (§2b): a aplicação vê a origem `https://<domínio>` como a própria, e o login, a renovação de sessão dos três públicos (assessoria, portal do credor e portal do devedor) e o IP do log de acesso funcionam como em produção.
- **Certificado**: o script cria uma autoridade certificadora (AC) local **restrita ao domínio informado** (*name constraints*: só esse nome DNS, nenhum endereço IP) e assina com ela o certificado do servidor; em seguida **apaga a chave da AC**, que não assina mais nada. AC e certificado ficam em `.sandbox-tls/` (fora do git; chave do servidor com permissão 600), valem 90 dias e são refeitos juntos ao trocar de domínio, perto de vencer ou quando a AC é de uma versão anterior, sem a restrição completa (aí a nova AC precisa ser confiada de novo). O passo de confiança mostrado é do macOS (`-p ssl -s <domínio>`: só TLS, só esse nome); no Firefox ou fora do macOS, importe a AC no navegador ou no sistema.
- **Portas**: `SANDBOX_HTTPS_PORT` (e as demais `SANDBOX_*_PORT`) vão no shell, não no `.env` do Compose: os scripts montam os endereços com o valor do shell.
- **Links dos e-mails**: como no túnel, o domínio fica em `.sandbox-local-host` (fora do git) e a aplicação é recriada com `APP_BASE_URL=https://<domínio>` (cerca de 1 minuto; os dados ficam): os links do portal do devedor, do canal com o credor e da ativação saem com o domínio. O `up.sh` sobe o proxy de novo enquanto o arquivo existe; `--stop`, `down.sh` e `reset.sh` apagam o arquivo. O `verify.sh` confere que o proxy está no ar, responde pelo domínio e que a aplicação monta os links com ele.
- **Um endereço por vez**: túnel (§2b) e domínio local não convivem; cada script recusa subir com o outro registrado.
- **Nome do cliente**: se a apresentação usou o nome real do cliente (§3b), ao terminar apague os valores do `.env` e rode `./scripts/sandbox/reset.sh --yes`: o nome fica no banco do sandbox, nos e-mails do Mailpit e nos PDFs fictícios até o reset.
- **HSTS**: o proxy local remove o `Strict-Transport-Security` da aplicação, então o navegador não guarda a obrigação de https para o domínio nem para os subdomínios dele (SEG-20261208-T02). Se o domínio foi aberto por uma versão anterior, apague a política em `chrome://net-internals/#hsts` (*Delete domain security policies*). Prefira um subdomínio dedicado (`cobranca.<domínio>`) ao domínio-raiz.
- **Túnel com o nome do cliente**: o `tunnel.sh` recusa subir enquanto o sandbox estiver com o nome local do credor B2B (SEG-20261208-T03).

## 3. O que vem carregado

| Área | Conteúdo |
| --- | --- |
| Assessorias | `aurora` (Banco Horizonte, Varejo Estrela, Vale Conecta + 27 credores do histórico) e `boreal` (Coop Sertão, Energia Litoral, Monte Claro), com janela de contato 8h–20h, segunda a sábado |
| Credores | `aurora`: **31** (os 3 do catálogo principal e 28 do histórico: 3 grandes, 6 médios, 18 pequenos, de bancos, varejo, saneamento, saúde, educação, energia…, e o credor B2B da §3b); `boreal`: 3. Todos com contrato de prestação de serviço (vigência desde o 1º dia de 12 meses atrás, repasse no dia 10), base legal (LGPD), política de negociação e regra de comissão publicadas |
| Carteiras | `aurora`: **85** (4 por credor do catálogo principal; de 1 a 6 nos do histórico, com 3 a 30 devedores cada, algumas chegando no meio do ano); `boreal`: 12. Ativas, carregadas pela **importação via API** (lotes visíveis em Importações) |
| Devedores e títulos | ~220 devedores, ~460 títulos e ~235 casos de cobrança por assessoria no catálogo principal (mais ~590 devedores das carteiras do histórico na `aurora`), atrasos de 10 a 720 dias **relativos ao dia em que o sandbox subiu**, valores variados, pessoas físicas e jurídicas, 10 devedores com títulos em mais de um credor, contratos com garantia de veículo (alienação fiduciária) e títulos executivos |
| Políticas de negociação | uma por credor, por segmento: juros, multa, honorários, desconto máximo por forma de pagamento, entrada mínima, parcelas máximas e escada de concessões; sobreposição de "atraso longo" no banco |
| Alçadas | operador pleno, supervisor e gestor com perfis de alçada; `operador2` no padrão júnior (propostas acima vão para a fila de aprovação) |
| Comissionamento | regras da assessoria por contrato (percentual padrão, faixa de atraso, à vista, renegociação, valor fixo por acordo, honorários) e plano de remuneração variável dos negociadores com metas do mês |
| Política de contato | por canal (WhatsApp, SMS, e-mail, telefone): janela, dias, limites por dia/semana e intervalo mínimo; o 1º credor restringe o telefone a dias úteis |
| Operação | equipe "Mesa de negociação", fila por credor (a do 1º credor em rodízio, já distribuída), tabulações padrão, ramais de telefonia; na `aurora`, mais 3 equipes (Bancos e Financeiras, Varejo, Serviços e Utilidades), 2 supervisores e 18 negociadores (`negociador01`…`negociador18`), filas dos três maiores credores do histórico (a do Banco Meridional **por nível de desempenho**) |
| Canais e provedores | WhatsApp e SMS pelo **simulador**, e-mail pelo SMTP da plataforma (**Mailpit**), Pix pelo **PSP simulado**, telefonia pelo **simulador**, assistente de IA e chat de suporte com **modelo simulado**; templates de mensagem publicados (aprovação da Meta simulada) |
| Portal do devedor | portal do 1º credor (`/portal/<assessoria>-<credor>`, ex.: `/portal/aurora-banco-horizonte`) com desafio por data de nascimento |
| Réguas | régua de atraso inicial (abertura → retomada → tarefa de ligação) e régua de lembrete de parcela de acordo, ativas no 1º credor |
| Contatos de contestação | todo credor tem `contestacoes@<credor>.exemplo.test` (principal) e `juridico@<credor>.exemplo.test` (cópia) — domínio reservado `.test`, não entregável fora do sandbox |
| Cenários (1º credor) | interações tabuladas, promessa, retorno agendado, acordo em pagamento (1ª parcela paga por Pix), acordo quitado à vista, acordo cancelado, quitação por transferência **pendente de revisão** (quebra suspensa), pagamento **estornado**, proposta **aguardando aprovação**, contestação aberta e em análise, contestação **atribuída ao operador** com pedido ao credor aguardando retorno (regra de prazo de fraude 15/10 dias), contestação com **resposta do credor** registrada e contestação de fraude **procedente** com ajuste no título e resposta ao devedor pendentes, restrição de contato (opt-out), conversa recebida no WhatsApp |
| Conformidade (fictício) | devedor com **atenção especial** (superendividamento com capacidade de pagamento declarada de R$ 180), **sugestão do assistente** a confirmar (2º credor) e três **reclamações** do 1º credor: Procon no prazo, consumidor.gov.br perto do prazo e Reclame Aqui respondida (Compliance → Reclamações e Vulnerabilidade) |
| Outros credores | acordos em pagamento e formalizado, promessa, tentativas sem sucesso, conversa recebida |
| Jurídico | escritório parceiro com o `advogado` como membro; regra de indicação; um caso **ajuizado e citado** (viabilidade, autorização do credor com evidência, processo com número CNJ fictício válido, prazo para embargos, custas) atribuído ao escritório e outro **em análise** |
| Compliance | pedido de titular (LGPD) aberto; trilha de auditoria e log de acesso de tudo o que a carga fez |
| Prestação de contas | demonstrativos do 1º credor: um enviado há 14 dias (prazo vencido), um enviado hoje e aceito no portal do credor, o seguinte calculado (§2c) |
| Portal do credor | liberado no 1º credor de cada assessoria, no 2º da `aurora` e no credor B2B da `aurora` (§3b), com as pessoas do credor da §2c |
| Painéis | snapshots do analytics atualizados pelo agendamento (a cada 15 min) |
| Importação PDF | 5 PDFs **fictícios** por assessoria, gerados pela carga (`./scripts/sandbox/pdfs.sh` copia para `./sandbox-pdfs/`), e o mapa salvo "Histórico financeiro por cliente (demonstração)" no 1º credor de cada assessoria; IA desligada (§4b) |
| Base do CNPJ | fonte **fictícia** da base aberta do CNPJ (decisão 1835): os devedores PJ do catálogo principal com situação determinística (ativa, baixada, inapta, suspensa, recuperação judicial, falida, MEI) mais 400 linhas "FX…"; o job confere a cada 10 minutos e ativa o mês corrente. Sandbox criado antes da V2700: rode o `bootstrap-roles.sql` de novo no contêiner do banco (idempotente) com `-v reference_loader_password=app_reference_loader_sandbox` antes do `up.sh` — não precisa de reset |
| API pública | 8 tokens de demonstração (um completo por credor, inclusive com a posição do faturamento e do repasse, e um só de leitura da carteira no 1º credor de cada assessoria) e condições de cobrança das integrações em cada contrato (§4a) |

A carga também deixa e-mails no Mailpit: os links de ativação usados para ativar cada usuário e as mensagens de e-mail da operação.

## 3a. Histórico de 12 meses (aurora)

A carga registra, **pelos casos de uso** e com o **relógio de demonstração** (§5), um ano de operação fictícia da `aurora`: do 1º dia do mês de 12 meses atrás até ontem. Volumes de uma carga limpa (variam pouco: os sorteios têm semente fixa e as datas são relativas ao dia da carga):

| Conteúdo | Volume e como foi gerado |
| --- | --- |
| Credores e carteiras | 27 credores novos com perfis de **tendência** (crescendo: Banco Meridional, Lojas Cidade Viva; caindo: Financeira Atlântica, Móveis Lar Feliz; estável; sazonal: saúde e educação; credores que começam no meio do ano: TeleConecta, Sol Nascente, Pet Center) e **econômicos** (rende e escala, custoso, eficiente, prejuízo — contatos longos e pouco cumprimento). As carteiras chegam no mês do catálogo (`DemoHistory`) pela importação via API |
| Pessoas | 18 negociadores (faixas trainee, júnior, pleno e sênior; 6 ligam pelo discador) e 2 supervisores, criados e ativados **no tempo real** (senha de hoje) |
| Contatos | ~3.700 interações tabuladas (tentativas, contato efetivo, recusa, promessa) em 8 dias de operação por mês, com sazonalidade (dezembro e janeiro fortes, fevereiro e junho fracos) |
| Acordos | ~360: cumpridos e quitados (~170), quebrados pela rotina diária no dia simulado (~75), em pagamento, formalizados e cancelados pela supervisão; propostas acima da alçada aprovadas pela supervisão |
| Pagamentos | ~600 parcelas pagas (Pix ou transferência informados pelo negociador e aprovados pelo financeiro), com a comissão da assessoria (receita da margem) e os lançamentos da remuneração variável |
| Mensagens e chat | templates de WhatsApp, SMS e alguns e-mails (Mailpit); respostas dos devedores e respostas escritas dos negociadores no chat; sugestões do assistente em copiloto nos credores com assistente (Banco Meridional, Lojas Cidade Viva, Vitalis Saúde) |
| Ligações | 3 por mês nos grandes credores, atendidas no discador simulado, com conversa (2,5 a 7 min) e pós-atendimento; no meio de algumas, o negociador responde no chat de outro credor (**atendimento simultâneo**, margem §4.1) |
| Pessoas e metas | metas mensais por negociador, monitoria (1 avaliação por pessoa por mês, 2 nos últimos meses, com notas diferentes por pessoa), remuneração variável **fechada mês a mês** (extratos aprovados até 3 meses atrás; os recentes ficam calculados), classificação por desempenho publicada nos 3 últimos meses (a do mês corrente fica em revisão) |
| Tempo logado | sessões reais (login e renovação a cada 20 min, turnos de 6h20) nos **20 últimos dias úteis** (decisão 1357) |
| Jurídico e atenção especial | 3 casos ajuizados no histórico com custas iniciais adiantadas pela assessoria (não reembolsáveis: custo jurídico da margem) e uma empresa cliente da Gás Serrano em **recuperação judicial** |
| Custos e margem | faixas de custo de todas as pessoas, tarifas, câmbio dos 13 meses, 4 custos fixos por mês (rateio por horas, recuperado, casos e o Banco Meridional), apuração de todo o período e faturas de canal do 6º ao 2º mês anteriores ("Conciliado") e do mês anterior só telefonia e WhatsApp ("Parcialmente conciliado") |

**Roteiro para ver o histórico** (entre como `gestor@aurora…`, salvo indicação):

1. **Margem por carteira** (*Painéis → Margem*, `/paineis/margem`): período do mês anterior (padrão) e dos últimos meses; tabela com 30 credores, busca e "Mostrar mais"; coluna **Tendência** (6 meses: TeleConecta Fibra e Banco Meridional subindo, Financeira Atlântica caindo, Vitalis Saúde e Faculdade Ponte Nova sazonais); **mapa de dispersão** (volume × margem); base **Conciliado** (troque a base: meses do 6º ao 2º anteriores conciliados, o anterior parcial); "Mostrar o custo por categoria" (pessoas, ociosidade nos últimos 20 dias úteis, telefonia, mensagens, IA, jurídico, custos fixos e comissão variável). Como `financeiro`: *Organização → Custos operacionais* (faixas, tarifas, câmbio, custos fixos e faturas).
2. **Painéis** operacional, recuperação e conversão (*Painéis*): escolha 12 meses e agrupe por mês (séries com sazonalidade) e por credor (ranking dos 10 primeiros + **"Outros (N credores)"**, "Ver todos (30)", busca e "Mostrar mais"); produtividade com 20+ pessoas (últimos 30 dias: tempo logado e acordos por hora logada); contestações e confiabilidade.
3. **Distribuição por nível**: *Remuneração variável → Classificação por desempenho* (rodadas publicadas e a do mês em revisão; ajuste com motivo); *Cobrança → Filas → Fila Banco Meridional → Distribuir* (prévia por nível e faixa de potencial). Ver a pendência da eficiência na decisão 1360.
4. **Remuneração variável** (`gestor` fecha, `financeiro` aprova): extratos mês a mês dos negociadores, metas e monitoria (como `qualidade`).
5. **Histórico de acordos**: abra um caso de um credor do histórico (ex.: Banco Meridional) → aba **Acordos** (quitados, quebrados, cancelados e o resumo com a taxa de cumprimento); a ficha do devedor traz o resumo de todos os acordos dele.
6. **Atenção especial jurídica**: *Devedores* → busque a empresa da carteira `GSN-INDUSTRIAL` com processo em curso (selo **Recuperação judicial** no cabeçalho; cobrança suspensa). Como `juridico`: os casos ajuizados do histórico com custas da assessoria.
7. **Ligações e chat**: *Telefonia → Chamadas* (conversa e pós-atendimento) e *Caixa de entrada* (conversas antigas com respostas dos negociadores e sugestões do assistente).

## 3b. Credor B2B (indústria que vende só a empresas)

Credor do histórico da `aurora` com código **`AND`** — no catálogo, **"Andorinha Tubos e Conexões S.A. (fictícia)"**,
indústria de tubos e conexões — feito para a apresentação comercial a um credor industrial (decisões 1950–1952). Todos
os devedores são **pessoa jurídica** (CNPJ fictício) e o segmento `B2B` tem política e comissão próprias.

| Área | Conteúdo |
| --- | --- |
| Carteiras | `AND-DISTRIBUIDORES` e `AND-REVENDAS` (desde o 1º mês), `AND-CONSTRUTORAS` (4º mês), `AND-RENEGOCIADOS` (confissões de dívida quebradas, 7º mês) e `AND-AGRO` (revendas de irrigação, 10º mês); duplicatas mercantis de R$ 2,5 mil a R$ 80 mil |
| Política de negociação | desconto só nos encargos (principal até 5% à vista; 15% em atraso acima de 1 ano), entrada mínima de 20%, até 12 parcelas de no mínimo R$ 500 |
| Comissão | 10% (15% em atraso acima de 360 dias, 8% à vista), honorários da assessoria; só entra no demonstrativo o recebimento conciliado |
| Histórico | acordos, pagamentos e quebras de 12 meses pela "Mesa de negociação" (tendência de alta) |
| Prestação de contas | todo mês fechado: **extrato da conta importado** (concilia os pagamentos), demonstrativo calculado, revisado, aprovado pelo gestor e enviado por e-mail, **aceite** do credor registrado pela assessoria e **repasse** registrado com comprovante no dia 10; um mês **contestado** pelo credor e aceito depois da conferência; o do mês passado **enviado hoje pelo portal**, aguardando o aceite (para aceitar ao vivo) |
| Contestações | valor (juros e multa) com **pedido ao credor aguardando** no portal; mercadoria com defeito respondida pelo credor e julgada **improcedente**; "já pagou" **em análise** |
| Jurídico | **execução de duplicatas** ajuizada e citada (custas adiantadas pelo credor, escritório parceiro) e outro caso **em análise** |
| Atenção especial | um devedor em **recuperação judicial** (cobrança suspensa) |
| Portal do credor | Gestão, Financeiro e Jurídico: `b2b-gestao`, `b2b-financeiro`, `b2b-juridico` (`@credor.exemplo.test`); endereço próprio `/credor/aurora/andorinha-demo/entrar`, com cores e logotipo gerado por código |

**Nome do cliente só na sua máquina.** Para uma apresentação com o nome do potencial cliente, copie
`infra/docker/sandbox/.env.example` para `infra/docker/sandbox/.env` (fora do Git) e preencha razão social, nome,
endereço do portal e cores (`SANDBOX_B2B_CREDITOR_*`). O nome vale na criação do credor: depois de preencher, rode
`./scripts/sandbox/reset.sh --yes`. O logotipo continua gerado por código; o real, se houver autorização, envie pela
tela *Credores → ficha → Portal do credor → Configurações do portal* (a carga não troca logotipo já enviado). Nunca
versione nome, marca ou dado real de empresa (repositório público). Depois da apresentação, limpe o `.env` e rode `reset.sh --yes` (o nome fica no
banco do sandbox até o reset), e não publique o sandbox pelo túnel com o nome do cliente.

Sandbox criado antes do credor B2B: o histórico já registrado não é refeito, então é preciso `reset.sh --yes`.

## 4. Roteiro sugerido de demonstração (30–40 min)

1. **Operador** (`operador@aurora…`): *Minhas pendências* e *Meus casos* → abra um caso (ficha com títulos, contatos mascarados, interações) → simule um acordo, mostre a escada de concessões e a alçada → registre uma interação com promessa.
2. **Operador júnior** (`operador2@aurora…`): veja que só aparecem casos do Banco Horizonte (escopo por credor); proponha um desconto acima da alçada → vai para aprovação.
3. **Supervisor**: *Aprovações* (a proposta do operador júnior), *Caixa de entrada* (conversas do WhatsApp simulado, com sugestão do assistente em copiloto), contestações (fila por responsável, página da contestação com o canal com o credor, configuração de prazos e distribuição, painel *Contestações*), distribuição da fila.
4. **Financeiro**: *Pagamentos* — Pix confirmado e conciliado, pagamento externo pendente de revisão (aprove ou recuse; o selo de quebra suspensa aparece no acordo), estorno; *Prestação de contas* — demonstrativo calculado.
5. **Gestor**: credores, contratos e carteiras; políticas de negociação; réguas e campanhas (inscrições e envios); painéis e relatórios; portal do devedor (abra o endereço público do portal em outra aba).
6. **Jurídico** e **advogado parceiro**: o caso ajuizado (processo, prazo, custas, garantias) — o advogado parceiro só vê o caso atribuído ao escritório.
7. **Analista de carteiras**: *Importações* — lotes de carga com totais de controle; importe um arquivo pelo assistente de importação; **Importação PDF inteligente** sem IA: mapa reaproveitado, bloqueio por totais divergentes e mapa montado à mão (roteiro na §4b).
8. **Compliance** e **auditor**: pedido de titular, restrições de contato, log de acesso (os logins da demonstração aparecem) e trilha de auditoria (inclusive as ações da carga, marcadas "carga do sandbox").
9. **Administrador da plataforma** (`admin@plataforma…`, assessoria `plataforma`): lista de assessorias; provisione uma terceira e acompanhe o convite no Mailpit.
10. **API pública** (terminal + tela): `./scripts/sandbox/tokens.sh` → com o token `sandbox-hzn-completo`, liste carteiras e títulos e importe um lote pelos exemplos da §4a; consulte a posição do credor pela API (`GET /billing/position` e `GET /settlement/position`); mostre a recusa (403) do token `sandbox-hzn-leitura` ao importar e ao pedir essas posições (não tem `billing:read` nem `settlement:read`) e o 404 ao tentar a carteira de outro credor; abra a documentação pública e o changelog (`/public-api/docs`, `/public-api/docs/changelog`); depois, como **gestor**, *Integrações → Tokens de integração* (prefixo, escopos, último uso, revogar/rotacionar) e *Consumo da API* (as chamadas aparecem em até ~1 min).
11. **Faturamento da API** (gestor ou financeiro): ficha do credor → contrato → condições de cobrança das integrações (dia de fechamento, mensalidade, franquias, excedente; cada credor diferente) e *Integrações → Extratos da API* (extratos por ciclo depois do primeiro fechamento).
12. **Posição do credor** (financeiro ou gestor; menu *Prestação de contas → Posição do credor*, `/posicao-credor`, e o cartão de repasses no painel inicial): escolha o credor e mostre, calculados agora e sem esperar o fechamento, o ciclo de consumo da API em andamento (consumo faturável, valor até agora, franquias e projeção) e o repasse do período em aberto (simulação do demonstrativo: recuperado, comissão, honorários e sentido do repasse). O mesmo conteúdo sai pela API pública nos endpoints de posição (item 10).
13. **Simuladores** (Swagger aberto sem login, §2a; em *Authorize* cole o `accessToken` do `integracao`): `POST /api/v1/communication/sandbox/inbound` (mensagem de um devedor), `POST /api/v1/payment/sandbox/instructions/{id}/pay` (pagar um Pix), `POST /api/v1/telephony/sandbox/inbound` (ligação recebida).

## 4a. API pública dos credores

A carga emite **tokens de integração de demonstração** pelo mesmo caso de uso das telas (`IssueIntegrationToken`), como o administrador de cada assessoria — a regra que só deixa conceder escopos que o emissor tem é aplicada normalmente:

| Token | Credor | Escopos |
| --- | --- | --- |
| `sandbox-<prefixo>-completo` | cada credor (HZN, EST, TVC na `aurora`; CSR, ELT, UMC na `boreal`) | todos os do catálogo: leitura e escrita de carteiras, importação, títulos, devedores, contestações e pagamentos diretos; leitura de cobrança e acordos; posição do faturamento da API (`billing:read`) e do repasse (`settlement:read`) |
| `sandbox-<prefixo>-leitura` | só o 1º credor de cada assessoria (`hzn`, `csr`) | somente os escopos de leitura da carteira (`*:read`, **sem** `billing:read` e `settlement:read`) |

O segredo do token só existe na emissão (o sistema guarda o HMAC e o log mascara `gck_`). Para a demonstração, a carga o grava em `/sandbox-data/api-tokens.txt` (volume `sandbox-data`, exclusivo do sandbox, permissão 600). Para ver:

```bash
./scripts/sandbox/tokens.sh          # assessoria, credor, nome, escopos e token completo
./scripts/sandbox/tokens.sh --raw    # linhas separadas por tabulação (para scripts)
```

Subir de novo não emite tokens novos (identificados pelo nome); se o arquivo se perder sem o banco, o segredo é reemitido pela rotação do próprio token. No `reset.sh` os tokens são recriados com segredos novos. Os escopos de um token não mudam depois da emissão: num sandbox criado antes dos escopos `billing:read`/`settlement:read`, os tokens existentes continuam sem eles (a carga avisa em `/actuator/health/readiness`, `components.sandboxSeed.details.warnings`) — rode `./scripts/sandbox/reset.sh` para recriá-los com os escopos atuais.

**Endereços**

| O quê | Endereço | Token |
| --- | --- | --- |
| API v1 | http://localhost:58080/public-api/v1 | `Authorization: Bearer gck_…` |
| Documentação pública (Swagger UI) | http://localhost:58080/public-api/docs | não |
| Changelog público | http://localhost:58080/public-api/docs/changelog (JSON: `/public-api/changelog`) | não |
| Versões | http://localhost:58080/public-api/versions | não |
| Contrato OpenAPI publicado | http://localhost:58080/public-api/v1/openapi.json | não |
| Telas internas | **Integrações → API pública**: Tokens de integração, Consumo da API, Extratos da API (`/integracoes/tokens`, `/integracoes/consumo`, `/integracoes/extratos`) | login de usuário |

**Exemplos**

```bash
TOKEN=$(./scripts/sandbox/tokens.sh --raw | awk -F'\t' '$4 == "sandbox-hzn-completo" {print $6}')
API=http://localhost:58080/public-api/v1

curl -s -H "Authorization: Bearer $TOKEN" "$API/creditor" | jq
curl -s -H "Authorization: Bearer $TOKEN" "$API/portfolios" | jq '.data[] | {id, code, status}'
curl -s -H "Authorization: Bearer $TOKEN" "$API/titles?limit=5" | jq '.data[] | {externalId, dueDate, openBalance}'

# posição do credor, calculada agora (escopos billing:read e settlement:read; o token "leitura" recebe 403)
curl -s -H "Authorization: Bearer $TOKEN" "$API/billing/position" | jq '{periodStart, periodEnd, amountSoFar, currency}'
curl -s -H "Authorization: Bearer $TOKEN" "$API/settlement/position" | jq '{periodStart, asOf, direction, totals}'

# importação de um lote JSON (Idempotency-Key obrigatório; repetir com a mesma chave devolve o mesmo lote)
PORTFOLIO=$(curl -s -H "Authorization: Bearer $TOKEN" "$API/portfolios" | jq -r '.data[] | select(.code=="HZN-CARTAO") | .id')
curl -s -X POST "$API/imports" -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-lote-0001' \
  -d "{\"portfolioId\":\"$PORTFOLIO\",\"mode\":\"IMPORT\",\"records\":[{\"documento\":\"52998224725\",
       \"nome\":\"Cliente Demonstração API (fictício)\",\"id_titulo\":\"DEMO-1\",\"vencimento\":\"2026-01-15\",
       \"valor_principal\":199.90}]}" | jq '{id, status}'
curl -s -H "Authorization: Bearer $TOKEN" "$API/imports/<id do lote>" | jq '{status, counters}'
```

Listas usam paginação por cursor e não trazem o último minuto (janela de estabilização da sincronização). O `verify.sh` exercita tudo isso e confere: 200/202 com o token certo; 401 sem token e com token inválido; 404 ao acessar ou importar em carteira de outro credor e de outra assessoria; 403 do token só de leitura num endpoint de escrita e nos endpoints de posição; páginas públicas sem token; e o consumo aparecendo em `GET /api/v1/public-api/usage` (gravado em lote a cada minuto). Depois confere o Swagger e os `/v3/api-docs` abertos sem login e a API interna ainda protegida (401) e, por fim, a posição do credor: telas internas de posição do repasse e do faturamento com o financeiro (200 e campos principais) e endpoints públicos de posição (200 com o token completo, 403 com o só de leitura).

**Faturamento.** O contrato de cada credor tem condições de cobrança das integrações (organization, `ContractIntegrationPricing`, definidas pelo gestor): dia de fechamento do ciclo de consumo variado — HZN 5, EST 15, TVC 31 (último dia), CSR 10, ELT 20, UMC 31 —, mensalidade (R$ 190 a R$ 490 por segmento), franquias de chamadas, MB recebidos/enviados e registros, e preço do excedente. Elas aparecem na ficha do credor (contrato). Os ciclos seguem o calendário do contrato, que começou há 12 meses (decisão 624), e as condições são registradas pela carga no dia em que o sandbox sobe. Como o **primeiro cadastro vale já no ciclo em andamento** (decisões 608 e 624, do responsável), num sandbox recém-criado: a **Posição do credor** (tela e `GET /public-api/v1/billing/position`) mostra o ciclo em curso de cada credor já com as condições — mensalidade cheia (o contrato começou antes do ciclo), franquias e o consumo do dia, com a nota "condições cadastradas em …: o primeiro cadastro vale para o ciclo inteiro"; **nenhum extrato** de ciclos passados (o fechamento automático não alcança ciclos encerrados antes do cadastro); ao fim do ciclo em curso (job diário às 02h20) sai o primeiro extrato de cada credor, com a mensalidade, **mesmo sem uso da API**, e depois um por ciclo. O consumo do dia aparece em **Consumo da API**.

## 4a2. Respostas do credor por e-mail (sem AWS)

O sandbox sobe com a leitura de e-mail ligada no adaptador local (domínio `respostas.sandbox.test`, decisão 834).

1. A carga deixa, na contestação "aguardando o credor" de cada assessoria, uma resposta **a confirmar** (do contato de contestação, com um PDF fictício que vira evidência depois da verificação) e uma **em quarentena** (remetente fora do cadastro).
2. Para simular outra: abra o pedido no Mailpit (http://localhost:58025), copie o `Reply-To` (`contestacao+…@respostas.sandbox.test`) e rode `./scripts/sandbox/credor-responde.sh <endereço>`; `--de outra@pessoa.test` cai em "remetente não cadastrado", `--falha-dmarc` em "falha de autenticação" e `--virus` em "vírus".
3. Como analista responsável, confirme a posição na página da contestação; como supervisor ou gestor, veja Contestações → Configuração → **E-mails em quarentena**.

## 4b. Importação PDF inteligente (sem IA)

No sandbox o provedor de IA da Importação PDF fica **desligado** (`INGESTION_PDF_BEDROCK_ENABLED=false`). Mesmo assim o fluxo completo é demonstrável: a carga salvou, pelo caso de uso e como o analista, o mapa do layout "Histórico Financeiro por Cliente" no **1º credor** de cada assessoria (Banco Horizonte na `aurora`, Coop Sertão na `boreal`), e gerou PDFs **fictícios** (PDFBox; devedores inventados, CNPJ/CPF com dígito válido gerado ao acaso, e-mails em `exemplo.test`, datas relativas ao dia da carga). Nenhum PDF real é usado nem versionado.

```bash
./scripts/sandbox/pdfs.sh            # copia para ./sandbox-pdfs/<assessoria>/ (pasta fora do Git) e explica cada arquivo
```

| Arquivo (`aurora`; na `boreal`, `csr`) | Layout | Para quê |
| --- | --- | --- |
| `historico-financeiro-hzn.pdf` | histórico (cabeçalho do devedor, título em 2 linhas, "Totais:") | mapa reaproveitado sem IA → validação → importar (10 títulos) |
| `historico-financeiro-hzn-totais-divergentes.pdf` | histórico | total "Pendente" impresso R$ 150,00 acima da soma dos títulos: bloqueio por divergência |
| `tabela-simples-hzn.pdf` | tabela simples (um título por linha, devedor nas colunas, "Total:" e "Quantidade:") | sem mapa salvo: montar o mapa à mão |
| `historico-financeiro-hzn-longo.pdf` | histórico, 64 títulos em várias páginas | filtros com contadores, seleção da página e de "todos os 64 do filtro", exclusão em massa com motivo único e o bloqueio dos totais que a exclusão faz divergir |
| `verificacao-api-hzn.pdf` | histórico | enviado pelo `verify.sh` pela API pública — não use na demonstração (o mesmo PDF já em andamento na carteira é recusado, 409) |

**Roteiro** (entre como `analista@aurora.exemplo.test`; *Importações → Importação PDF inteligente*, `/importacao/pdf/nova`; carteira `HZN-CARTAO` do Banco Horizonte):

1. **Mapa reaproveitado.** Envie `historico-financeiro-hzn.pdf`. Em segundos a importação fica *Aguardando validação* com a origem **"Mapa salvo do credor"**: devedor (nome, CNPJ, endereço, telefone, e-mail), 10 títulos com a 2ª linha ("Conta") como informação adicional, data-base do saldo pela "Data Emissão" e os dois totais do documento ("Valor" e "Pendente") **conferindo**. Mostre a página do PDF ao lado, com a região de cada valor destacada, e o mapa em linguagem simples. *Concordo, importar* abre a conferência da importação de sempre (formato, linhas, grandes totais, efetivação).
2. **Divergência de totais.** Envie `historico-financeiro-hzn-totais-divergentes.pdf`. O mapa salvo também é reaproveitado, mas o total "Pendente" do documento não bate com a soma extraída (diferença de R$ 150,00): a aprovação fica **bloqueada** e só é liberada com uma justificativa registrada (auditada) — ou o usuário descarta a importação.
3. **Layout sem mapa (montagem manual).** Envie `tabela-simples-hzn.pdf`. Sem mapa salvo para esse layout e sem IA, a importação fica *Aguardando mapa* (motivo: IA desligada) e a tela abre o editor do mapa ao lado da imagem da página. Preencha, copiando os rótulos do PDF:
   - *Linhas por título* `1`; *Início da tabela*: `Documento`, `Nome`, `Contrato`, `Parcela`, `Vencimento`, `Valor` (um por linha); *Título começa na coluna* `Vencimento`; *Fim da tabela* `Total:`; *Ignorar linhas que contêm* `Página`; separador decimal vírgula.
   - *Colunas*: Documento → documento do devedor; Nome → nome do devedor; Contrato → contrato **e** identificador do título; Parcela → parcela **e** identificador do título; Vencimento → vencimento; Valor → valor principal.
   - *Devedor*: "Colunas da própria tabela". *Campos do documento*: nenhum (a tabela não tem saldo; a "Posição em:" iria para a data-base do saldo e seria ignorada, com aviso).
   - *Totais de controle*: `Total:` (valor à direita do rótulo) → valor principal, documento inteiro; `Quantidade:` → quantidade de títulos, documento inteiro.
   - *Aplicar e reprocessar*: os títulos aparecem e os dois totais conferem. Aprove, ou use **Salvar mapa para este credor** — o próximo PDF desse layout será mapeado sozinho. O gabarito exato (JSON) está em `DemoPdfLayouts.tableMap()` e pode ser colado em *Mapa em JSON (avançado)*.
4. **Seleção em massa.** Envie `historico-financeiro-hzn-longo.pdf` (mapa salvo reaproveitado, 64 títulos). Nos títulos, filtre por situação (os botões mostram os contadores), marque a página no cabeçalho e use "Selecionar todos os 64 do filtro"; na barra de ações, "Excluir do lote" pede um motivo único. Os totais são recalculados: o documento soma os títulos excluídos, então a conferência passa a divergir e a aprovação pede justificativa. "Reincluir" desfaz. (A confirmação em massa e a marca de confiança baixa só aparecem em PDF digitalizado, lido pela IA.)
5. **Mapas salvos**: na própria tela, a lista de mapas do credor (versão, usos, último uso) e a desativação. Na `boreal`, o mesmo roteiro com `analista@boreal.exemplo.test`, carteira `CSR-CARTAO` e os arquivos `*-csr.pdf`.
6. **API pública**: o credor também pode enviar o PDF (`POST /public-api/v1/imports/pdf`, multipart, `Idempotency-Key`); a importação fica aguardando a validação humana na tela.

```bash
TOKEN=$(./scripts/sandbox/tokens.sh --raw | awk -F'\t' '$4 == "sandbox-hzn-completo" {print $6}')
API=http://localhost:58080/public-api/v1
PORTFOLIO=$(curl -s -H "Authorization: Bearer $TOKEN" "$API/portfolios" | jq -r '.data[] | select(.code=="HZN-CARTAO") | .id')
curl -s -X POST "$API/imports/pdf?portfolioId=$PORTFOLIO" -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: demo-pdf-0001' -F 'file=@sandbox-pdfs/aurora/historico-financeiro-hzn.pdf;type=application/pdf' | jq '{id, status}'
curl -s -H "Authorization: Bearer $TOKEN" "$API/imports/pdf/<id>" | jq '{status, mapOrigin, records, totalsMatch}'
```

O `verify.sh` faz essa checagem com `verificacao-api-hzn.pdf` e espera `AWAITING_VALIDATION`, origem `TEMPLATE`, 3 títulos e totais batendo.

**Testar com IA real (opcional, Amazon Bedrock).** Só se o responsável quiser ver a proposta de mapa pela IA (layout novo sem montagem manual) e a leitura visual de PDF digitalizado. Atenção:

- **Transferência internacional de dados (LGPD, art. 33).** O Bedrock com os modelos Claude roda fora do Brasil (perfis de inferência `us.*`). O texto do PDF vai **mascarado** (dígitos trocados) na proposta de mapa, mas a **leitura visual** de PDF digitalizado envia a **imagem da página**. Use **apenas os PDFs fictícios** do sandbox — nunca um PDF real de credor numa máquina local. A aplicação não sobe com o provedor ligado sem `INGESTION_PDF_BEDROCK_INTERNATIONAL_TRANSFER_APPROVED=true`.
- **Credenciais AWS:** de uma conta com acesso ao modelo no Bedrock (`bedrock:InvokeModel`/`Converse` no perfil de inferência), de preferência **temporárias** (SSO/`aws login`). São repassadas ao contêiner só por variável de ambiente (nada fica na imagem nem nos volumes); o arquivo `~/.aws` não é montado.
- **Custo:** cada proposta de mapa é uma chamada ao modelo (consumo visível na tela da importação: chamadas, tokens, custo estimado).

```bash
# credenciais temporárias no ambiente (AWS CLI v2; ou exporte AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY e AWS_SESSION_TOKEN)
eval "$(aws configure export-credentials --format env)"
export INGESTION_PDF_BEDROCK_ENABLED=true
export INGESTION_PDF_BEDROCK_INTERNATIONAL_TRANSFER_APPROVED=true
export INGESTION_PDF_BEDROCK_REGION=us-east-1                          # padrão
export INGESTION_PDF_BEDROCK_MODEL_ID=us.anthropic.claude-sonnet-5-5   # padrão
./scripts/sandbox/down.sh && ./scripts/sandbox/up.sh --no-build
```

Ligue o Bedrock **depois** da primeira carga (como acima): se ligado já na primeira subida, a carga faz uma chamada ao modelo por assessoria para o PDF modelo do mapa salvo (o mapa proposto é trocado pelo da demonstração). Para voltar ao padrão, abra um terminal novo (sem as variáveis) e rode `down.sh` + `up.sh --no-build`. O mapa salvo continua valendo com a IA ligada: PDFs do layout histórico continuam sem chamada ao modelo.

## 4c. Auditoria da interface (perfil a perfil)

O `verify.sh` confere o contrato da API (inclusive menu × API, §9); o `audit.sh` confere **a tela**, com um navegador de verdade (Playwright, decisão 688). Para cada perfil ele entra com o usuário de demonstração, percorre o menu lateral, os atalhos da página inicial, as opções extras da busca "Buscar ou ir para", as abas de cada página e o primeiro registro de cada lista (com as abas dele), e relata por perfil × página:

| Tipo | O que acusa |
| --- | --- |
| `403` | a tela chamou um endpoint da API que o perfil não pode usar |
| `acesso-negado` | aviso "Acesso negado" (toast) ou a página de acesso negado da rota |
| `cartoes` | cartões irmãos na mesma linha (sobreposição vertical de mais da metade do menor) com topos diferentes em mais de 1 px — use `.app-columns`/`.app-stack` ([`ux.md` §4](../desenho/ux.md)) |
| `rolagem` | o documento rola (`scrollHeight > innerHeight` ou `scrollWidth > innerWidth`): só a área de conteúdo (`main.app-content`) pode rolar |
| `rolagem-interna` | contêiner dentro do conteúdo com barra vertical que não deveria existir: sobra de até 4 px (barra que não rola) ou bloco que rola de fato na horizontal e também na vertical sem altura máxima (área de altura fixa que só rola na vertical, `textarea` e `select` não contam) — use `.app-scroll-x` ou `.app-scroll-y` ([`ux.md` §23](../desenho/ux.md)) |
| `erro-js` | exceção não tratada no navegador |
| `marca` | portal do credor: endereço do credor sem a marca (classe ou logotipo) ou endereço sem portal com marca |

```bash
./scripts/sandbox/audit.sh                       # perfis padrão: os 14 da aurora + boreal/operador2, boreal/advogado e plataforma/admin
./scripts/sandbox/audit.sh aurora/juridico       # só os perfis informados (assessoria/pessoa)
./scripts/sandbox/audit.sh aurora/hzn-financeiro # pessoa do credor: portal do credor com o código do autenticador
AUDIT_DETAIL=0 ./scripts/sandbox/audit.sh         # sem abrir o primeiro registro das listas (mais rápido)
```

O relatório fica em `./sandbox-audit/` (fora do Git): `relatorio.md` (resumo por perfil, problemas perfil × página e páginas visitadas) e `resultado.json`. Código de saída: **0** sem problemas, **1** com problemas, **2** quando a auditoria não rodou (sandbox fora do ar, login recusado). Janela padrão 1280×800 (`AUDIT_WIDTH`/`AUDIT_HEIGHT`); `AUDIT_PARALLEL` perfis em paralelo (padrão 3). A rodada completa leva de 20 a 40 min.

**Portal do credor.** Os perfis `aurora/hzn-gestao`, `hzn-financeiro`, `hzn-juridico`, `hzn-compliance`, `hzn-consulta`,
`aurora/est-consulta` e `boreal/csr-gestao` (padrão) entram em `/credor/<assessoria>/entrar` com a senha e o código do
autenticador e percorrem Início, prestação de contas e a ficha, contestações e a ficha, pagamentos informados e Minha
atividade (com as abas), com as mesmas checagens — menos a rolagem vertical do documento, que no portal é o desenho.
As pessoas `hzn-*` entram por `/credor/aurora/horizonte-demo/entrar`; antes da entrada, a checagem `marca` confere a
moldura com a marca (classe e logotipo carregado) e que `/credor/aurora/sem-portal-demo` fica neutro. Nos perfis
internos da `aurora` com `CREDITOR_PORTAL_MANAGE`, a auditoria abre a ficha do Banco Horizonte, abre o popup
**Configurações do portal**, confere a prévia e a rolagem e fecha com Esc, sem salvar. O
`audit.sh` copia o cofre do autenticador para um arquivo temporário 600 fora do repositório (apagado ao sair), que o
Node recebe só pelo caminho (montado só leitura na imagem); o segredo nunca vai por variável de ambiente nem argumento
e nunca é impresso. Cada pessoa usa um código num passo posterior ao início da auditoria; nenhuma ação é acionada
(aceite, contestação, informe, resposta, "Tentar novamente", sair pelo menu) e a sessão é encerrada pela API no fim. O
Playwright não grava trace, HAR, vídeo nem captura de tela.

**Limites do sandbox respeitados**: uma sessão por perfil, encerrada no fim (o limite é 3 sessões simultâneas por usuário — a mais antiga cai), e logins espaçados de 3,5 s (o limite é 20 por minuto por IP; um 429 espera e tenta de novo). Não altera dados: só navega e abre abas; da busca usa apenas opções de navegação (nada de sair, tema, densidade ou tour).

**Onde roda.** O script fica em `scripts/sandbox/audit/` (TypeScript executado direto pelo Node, `package.json` com a versão do Playwright fixada e `package-lock.json`):

1. **Imagem oficial** `mcr.microsoft.com/playwright:v<versão>-noble`, com a mesma versão do `package.json` (navegadores e biblioteca casados), rede do host para alcançar `localhost:58080` — no Docker Desktop, ative *Settings → Resources → Network → Enable host networking* (sem isso use `--local`). Outro registro: `SANDBOX_PLAYWRIGHT_IMAGE`. `--docker` exige a imagem.
2. **Node local** (padrão quando a imagem não está disponível, ou `--local`): Node 22.18+ (executa TypeScript sem compilação); o script roda `npm ci` em `scripts/sandbox/audit/` e `playwright install chromium` (reaproveita o navegador já baixado em `PLAYWRIGHT_BROWSERS_PATH` ou no cache do Playwright).

Ao atualizar o Playwright, troque a versão no `package.json`, rode `npm install` na pasta (atualiza o `package-lock.json`) e `npm run typecheck`; a imagem acompanha a versão automaticamente.

## 5. Como a carga funciona

A carga é o módulo `sandbox` do backend (`br.com.gestorcobranca.sandbox`). Ela roda numa thread própria assim que a aplicação fica no ar e usa **somente os casos de uso públicos** dos módulos — as mesmas regras de domínio, criptografia de dados pessoais com blind index, auditoria, logs de negócio e eventos da operação real. Não há SQL de dados nem migration de carga.

- **Assessorias:** provisionamento da plataforma (perfis padrão e configurações iniciais semeadas pelos módulos).
- **Usuários:** criados pela administração de usuários e ativados pelo fluxo de um usuário real: o link de ativação chega ao Mailpit, a carga lê o link pela API do Mailpit e define a senha de demonstração (política de senha, histórico, auditoria e log de acesso normais). O administrador da plataforma é criado pelo bootstrap padrão (`APP_BOOTSTRAP_PLATFORM_*`).
- **Ações de negócio:** cada uma é feita pelo perfil que a faria na operação (o analista importa, o gestor publica políticas, o operador negocia, o financeiro estorna, o compliance registra o pedido de titular…), com as permissões e o escopo de credores daquele perfil. Sem sessão HTTP, a trilha de auditoria registra o usuário com sessão vazia e nome marcado "(carga do sandbox)".
- **Datas relativas a hoje:** vencimentos, atrasos e vigências são calculados a partir do dia da primeira subida; os devedores são gerados de forma determinística (mesma semente → mesmos documentos e nomes).
- **Relógio de demonstração (histórico, decisão 1351):** com a carga ligada, o `Clock` da aplicação é um relógio deslocável (`ShiftableClock`, `@Primary`, só no perfil `sandbox` com `app.sandbox.seed.enabled=true`; em qualquer outro perfil o bean não existe). A carga o desloca para o passado e registra cada dia simulado pelos casos de uso — entidades, consumidores de eventos, jobs e o registro de eventos do Spring Modulith veem a mesma data, porque o deslocamento é **global**. Antes de virar o dia simulado, a carga espera consumidores e jobs terminarem (decisão 1356), para os efeitos assíncronos ficarem com a data do fato. Rotinas agendadas disparam pela hora real (cron); as que importam no histórico são chamadas no dia simulado por portas de sistema: rotina diária de acordos (`NegotiationScheduling`) e recálculo do tempo logado (`LoggedTimeMaintenance`, decisão 1355); fechamento da remuneração variável, classificação por desempenho e apuração de custos já tinham casos de uso. O relógio volta ao tempo real ao fim de cada etapa e da carga, inclusive em falha; o deslocamento é só em memória (reiniciar a aplicação volta ao tempo real). Usuários, senhas, ativação e tokens ficam sempre no tempo real (a senha expiraria em 90 dias). O deslocamento vale só para a hora da aplicação (JVM): o `now()` do banco continua no presente (fila de jobs, `default now()` de colunas técnicas, ShedLock com `usingDbTime()`). Jobs agendados para "agora + atraso" no dia simulado caem no passado real e rodam no ciclo seguinte; código novo que compare a hora da aplicação com a do banco precisa considerar isso para não quebrar a carga.
- **Histórico tolerante (decisão 1358):** recusas de regra de negócio nos fatos do histórico são resumidas em `warnings` ("histórico: N× cenário: código"); falha inesperada vira aviso e só interrompe a carga depois de 40. Numa nova subida, meses já fechados na remuneração variável são dispensados.
- **Idempotente:** cada etapa confere o que já existe antes de agir. Subir de novo (`down.sh` + `up.sh`) não duplica nada; o `verify.sh` dá os mesmos números.
- **Cenários opcionais:** se uma regra de negócio recusar um cenário (ex.: mudança futura de regra), ele vira aviso em `/actuator/health/readiness` (`components.sandboxSeed.details.warnings`) e no log técnico, e a carga segue. Falha de infraestrutura (banco, tempo esgotado) interrompe a carga e deixa o sandbox fora de prontidão (`state: FAILED`).
- **Chaves:** o entrypoint da imagem gera, na primeira subida, o par RSA do JWT e as chaves de criptografia no volume `sandbox-secrets` (nada versionado; [`infra/docker/app/entrypoint.sh`](../../../infra/docker/app/entrypoint.sh)).
- **Portal do credor (fatia 8):** a assessoria libera o portal e convida as pessoas (casos de uso, como o `gestor`); a
  carga lê cada convite no Mailpit e ativa a pessoa **pela API HTTP do próprio portal** (`/api/creditor/v1`, com a
  `Origin` da aplicação), como o navegador faria; as ações do credor (aceite, resposta, informe) também vão pela API,
  com o token da sessão aberta pelo servidor e um código do autenticador num passo de 30 s novo a cada uso, **só no
  tempo real** (o relógio de demonstração serve só ao envio do demonstrativo antigo, feito pela assessoria). Ao fim,
  as sessões abertas pela carga são encerradas; convite pendente ou pessoa bloqueada viram aviso da carga.
- **Observabilidade:** log técnico por etapa (`Etapa da carga do sandbox concluída`, com `step` e `durationMs`), métricas `sandbox.seed.step{step}` e `sandbox.seed.duration{outcome}`; os eventos de negócio e de acesso são os da própria operação.

### Proteções contra ativação acidental

| Proteção | Onde |
| --- | --- |
| Todos os componentes da carga exigem o perfil `sandbox` **e** `app.sandbox.seed.enabled=true` | `@SandboxSeedComponent` |
| Com a flag ligada, a aplicação **não sobe** se o perfil `prod` estiver ativo, se o perfil `sandbox` não estiver ativo ou se `app.environment` ≠ `sandbox` | `SandboxSeedGuard` (+ `SandboxSeedGuardTest`) |
| A flag só é ligada pelo compose do sandbox (`SANDBOX_SEED_ENABLED=true`); o padrão em `application-sandbox.yml` é desligado | `application-sandbox.yml` |
| Swagger e `/v3/api-docs` abertos sem login só com o perfil `sandbox` **e** `app.sandbox.api-docs.public=true`; com o perfil `sandbox`, a aplicação **não sobe** junto com `prod` nem com `app.environment` ≠ `sandbox` | `SandboxApiDocsAccess`, `SandboxProfileGuard` (+ `SandboxApiDocsAccessTest`, `SandboxProfileGuardTest`, `SandboxApiDocsOpenIT`, `SandboxApiDocsProtectedIT`) |
| Provedores simulados (mensagens, Pix, telefonia, IA) recusam o perfil `prod` | guardas de cada módulo |
| O entrypoint recusa gerar chaves locais com o perfil `prod` | `entrypoint.sh` |
| Produção não usa contêiner: roda o JAR nas instâncias EC2 com `SPRING_PROFILES_ACTIVE=prod` e segredos do Secrets Manager | `scripts/instance/user-data.sh` |

### Tokens de integração (API pública)

Etapa `IntegrationTokensSeeder` ("tokens de integração", entre a configuração dos credores e a carga das carteiras): emite os tokens de demonstração pelo caso de uso público `IssueIntegrationToken` como o administrador da assessoria, idempotente pelo nome do token (token existente com escopos anteriores aos atuais é mantido e vira aviso da carga: os escopos não mudam depois da emissão, e revogar por conta própria trocaria o segredo em uso; o `reset.sh` o recria), e guarda o segredo pelo `FileDemoTokenVault` (arquivo do volume `sandbox-data`, permissão 600, regravado de forma atômica). O log técnico registra só o id e o prefixo público do token. Uso e exemplos na §4a. As condições de cobrança das integrações de cada contrato são definidas na etapa de configuração operacional (`IntegrationPricingCatalog`). A chave HMAC dos segredos (`APP_PUBLIC_API_TOKEN_HASH_KEY`) é gerada pelo entrypoint junto com as demais chaves locais.

### Importação PDF de demonstração

Etapa `PdfImportDemoSeeder` ("importação PDF de demonstração", depois da carga das carteiras): o conteúdo fictício vem do `DemoPdfFactory` (sandbox, domínio; semente da assessoria) e os layouts e mapas do `DemoPdfLayouts`; o `PdfBoxDemoPdfRenderer` desenha os PDFs e o `FileDemoPdfShelf` os grava em `/sandbox-data/pdfs/<assessoria>/` com o índice `/sandbox-data/pdfs/index.tsv` (lido pelo `pdfs.sh` e pelo `verify.sh`). Arquivo já existente não é regerado (quem já baixou continua com o mesmo arquivo). O mapa salvo é criado pelos casos de uso da Importação PDF, como o analista: envio de um PDF modelo do layout (que não é entregue), mapa escrito (sem IA a importação fica aguardando mapa), conferência dos totais, *Salvar mapa para este credor* e descarte do modelo com motivo — auditoria, logs de negócio e métricas normais (a lista de importações PDF do 1º credor mostra o modelo descartado). Idempotente pelo nome do mapa salvo. Os PDFs são gerados a cada reset, e não versionados, porque as datas são relativas ao dia da carga e o PDFBox não produz bytes idênticos entre execuções (decisão 680).

## 6. Problemas comuns

| Sintoma | Causa provável e correção |
| --- | --- |
| `up.sh` falha no build ao baixar imagens base | sem acesso ao Docker Hub: aponte `SANDBOX_*_IMAGE` para o registro interno |
| `state: FAILED` na prontidão | veja `docker compose -p gestor-cobranca-sandbox logs app` (linha "Carga do sandbox falhou na etapa …"); corrija e rode `up.sh --no-build` (a carga retoma de onde parou) ou `reset.sh` |
| Porta em uso | troque `SANDBOX_APP_PORT`/`SANDBOX_MAIL_PORT`/`SANDBOX_DB_PORT` |
| Pelo túnel (`https://…trycloudflare.com`) o login diz "sem permissão" (403), mas em `http://localhost:58080` entra | túnel `cloudflared` rodando fora do Compose: a aplicação não confia no proxy e recusa a origem pública no CORS. Pare esse `cloudflared` e use `./scripts/sandbox/tunnel.sh` (§2b) |
| Enviar o link do portal (ou do canal com o credor) diz "deve ser um endereço https://" | sem túnel, os links usam `http://localhost:58080`. Suba `./scripts/sandbox/tunnel.sh` (§2b) e envie de novo |
| No portal do devedor, o código "não chega" ao Mailpit | o portal fictício atende só o 1º credor (ex.: Banco Horizonte em `aurora`) e as carteiras ligadas a ele (§3): CPF de outro credor ou carteira, ou devedor sem e-mail (ou sem WhatsApp, no outro canal), recebe a **mesma resposta** e nenhuma mensagem — de propósito, para o portal não revelar quem é devedor. Use um devedor dessas carteiras com e-mail (CPF e data de nascimento na ficha do devedor, como gestor). Depois de um contato, a política de contato segura o próximo pelo intervalo mínimo (`message.blocked`, `MIN_INTERVAL`) |
| No portal, "Não há condições disponíveis pelo portal para esta dívida" | o perfil de alçada **Autonegociação (portal)** fecha acordos de até R$ 5.000,00 (até 6 parcelas, entrada mínima de 20%): dívida acima disso não tem oferta no portal, e o devedor é levado a falar com um atendente. Teste com um devedor de saldo menor (cerca de metade dos devedores das carteiras do portal) ou ajuste o perfil em Negociação → Alçadas |
| Login recusado com a senha certa | usuário bloqueado por tentativas erradas (desbloqueie como `admin`) ou senha expirada após 90 dias (`reset.sh`) |
| Build interrompido ou a aplicação para sozinha (código 137) | Docker sem memória: reserve ao menos 6 GB e rode `up.sh` de novo |
| Painéis vazios logo após subir | os snapshots do analytics são atualizados pelo agendamento a cada 15 min: aguarde até 15 min |
| Portal do credor: "código inválido" com o código do `credor-codigo.sh` | o código já foi usado por essa pessoa (pela carga, pelo `verify.sh`, pelo `audit.sh` ou por você) ou o relógio da máquina está errado: espere o próximo código (até 30 s) e tente de novo. Pessoa bloqueada (5 erros): `gestor` → ficha do credor → Portal do credor → Refazer acesso, ou `reset.sh` |
| Sessão cai logo depois de entrar, durante a carga | o relógio está deslocado para o passado pelo histórico (§5): espere o `up.sh` terminar e entre de novo |
| Mensagens da régua "adiadas" | fora da janela da política de contato (8h–20h; SMS 9h–19h) — comportamento esperado |
