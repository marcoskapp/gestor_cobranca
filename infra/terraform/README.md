# Infraestrutura AWS — Terraform

Implementa [`docs/arquitetura/infraestrutura-aws.md`](../../docs/arquitetura/infraestrutura-aws.md): VPC em 2 AZs, ALB, Auto Scaling Group de EC2 Graviton (Amazon Linux 2023), RDS PostgreSQL 16, S3 e CloudWatch, com segredos fora do código e do state.

```
infra/terraform/
  modules/
    network/        VPC, sub-redes (pública/app/dados), IGW, NAT, endpoint S3, flow logs
    security/       sg-alb → sg-app → sg-db
    storage/        buckets app, artifacts, logs (+ secrets, quando sem SSM)
    database/       RDS PostgreSQL 16, parameter group, Enhanced Monitoring, logs exportados
    compute/        IAM da instância, launch template (user-data), ASG, escala, agendamento
    loadbalancer/   ALB, target group, listeners 80→443 e 443
    observability/  grupos de log, metric filters, alarmes, painel, SNS (opcional)
    */tests/        testes de plano com provider simulado (compute, database, observability, security, storage)
  envs/
    homologacao/    composição + terraform.tfvars.example + backend.hcl.example + .terraform.lock.hcl + tests/
    producao/       idem; parâmetros da fase 2 comentados no tfvars.example
scripts/
  infra/            terraform-check.sh: fmt, validate e testes de plano via Docker, sem conta AWS (§8)
  instance/         executados NA instância (user-data, systemd, CloudWatch Agent, migrations, db-admin)
  deploy/           build.sh, migrate.sh, release.sh, db-admin.sh (executados pelo operador; decisão 474)
  ops/              bootstrap-state.sh, provision-secrets.sh, export-access-logs.sh
  db/               bootstrap-roles.sql
```

`main.tf`, `optional.tf`, `variables.tf`, `outputs.tf` e `versions.tf` são **idênticos** nos dois ambientes; as diferenças ficam só em `terraform.tfvars` e `backend.hcl`. Ao alterar um, copie para o outro no mesmo PR (`diff -r envs/homologacao envs/producao` deve listar apenas os `.example` e `tests/`).

## Serviços que requerem aprovação

Todos desligados por padrão. Cada um é ligado por variável, depois da aprovação registrada no PR.

| Variável | Serviço | Sem aprovação |
| --- | --- | --- |
| `enable_acm_certificate` | ACM (certificado do ALB, validação DNS) | `certificate_arn` de um certificado existente (importado no ACM) |
| `enable_route53` | Route 53 (alias do domínio, validação do ACM) | CNAME para `alb_dns_name` no provedor de DNS |
| `enable_waf` | AWS WAF (regras gerenciadas + limite de taxa por IP) | proteção só no ALB e na aplicação (rate limit de login) |
| `use_ssm_parameters` | SSM Parameter Store + KMS (chave dedicada com rotação anual) | bucket S3 de segredos dedicado (ver abaixo) |
| `enable_sns_notifications` | SNS (e-mail dos alarmes) | alarmes visíveis no painel/console |
| `data_kms_key_arn`, `logs_kms_key_arn` | KMS com chave do cliente para S3/RDS/EBS/logs | chaves gerenciadas pela AWS (SSE-S3, `aws/rds`, `aws/ebs`) |
| `assistant_bedrock_enabled` (+ `bedrock_international_transfer_approved`, `bedrock_region`, `bedrock_*_model_id`) | Amazon Bedrock — **aprovado em 25/10/2026** (issue #12); papel com só `bedrock:InvokeModel` nos perfis configurados. Exige a aprovação da transferência internacional (guarda) e o acesso aos modelos habilitado no console ([infraestrutura-aws.md §8](../../docs/arquitetura/infraestrutura-aws.md)) | assistente sem provedor: conversas que ele conduziria vão para humanos |
| `enable_inbound_mail` (+ `inbound_mail_domain`, `inbound_mail_raw_retention_days`) | Amazon SES inbound (sa-east-1), SNS e SQS — **aprovado em 05/11/2026** (respostas do credor por e-mail, módulo `mail_inbound`); exige o MX do subdomínio e a verificação do domínio no SES ([email-entrada.md](../../docs/tecnico/operacao/email-entrada.md)) | respostas do credor só por e-mail ao responsável ou pela API pública |
| `helpdesk_bedrock_enabled` (+ `helpdesk_bedrock_model_id`), `helpdesk_tickets_enabled` (+ `helpdesk_github_repository`, `helpdesk_github_require_private_repository`) | Chat de suporte com IA (Claude Haiku 5.5) e chamados no GitHub; mesma guarda de transferência internacional do assistente; token no segredo `app/helpdesk-github-token` ([infraestrutura-aws.md §9](../../docs/arquitetura/infraestrutura-aws.md)) | chat indisponível na interface; sem token, só a abertura de chamados fica indisponível |

## Segredos

Nenhum segredo fica em código, `tfvars`, state ou saída do Terraform. Os valores são gravados por `scripts/ops/provision-secrets.sh` direto no cofre do ambiente e lidos pelas instâncias no boot.

| Nome | Uso | Formato |
| --- | --- | --- |
| `app/db-password` | `DB_PASSWORD` (`app_runtime_login`) | 40 alfanuméricos |
| `migration/db-owner-password` | `DB_MIGRATION_PASSWORD` (`app_owner`, somente migrations) | 40 alfanuméricos |
| `app/db-reference-loader-password` | `REFERENCE_DB_PASSWORD` (`app_reference_loader_login`, job da base do CNPJ; lido só com `company_registry_enabled = true`) | 40 alfanuméricos |
| `app/crypto-key-<id>` | `APP_CRYPTO_KEY_K1` / `APP_CRYPTO_KEYS_<ID>` | Base64 de 32 bytes |
| `app/crypto-blind-index-key` | `APP_CRYPTO_BLIND_INDEX_KEY` | Base64 de 32 bytes |
| `app/jwt-private-key`, `app/jwt-public-key` | `/etc/gestor-cobranca/jwt-*.pem` | PEM PKCS#8 / X.509 (RSA 2048) |
| `app/smtp-username`, `app/smtp-password` | `SMTP_USERNAME`, `SMTP_PASSWORD` | do provedor SMTP |

**Com `use_ssm_parameters = true`** — SecureStrings em `/gestor-cobranca/<env>/<nome>`, cifradas pela chave KMS do ambiente; o papel da instância só tem `ssm:GetParameter(s)` em `.../app/*` e `kms:Decrypt` nessa chave (via SSM).

**Runtime × migração** — o papel das instâncias lê somente `app/*`. `migration/*` (senha do dono do schema) fica legível apenas: (a) durante `scripts/deploy/migrate.sh`, pela política inline temporária `migration-window`, restrita à instância da migração (`ec2:SourceInstanceARN`) e a 75 minutos (`aws:CurrentTime`), removida ao fim da execução; ou (b) com `db_admin_access = true`, para `db-admin.sh`. O operador que executa `migrate.sh` (não há pipeline de CI/CD; decisão 474) precisa de `iam:PutRolePolicy` e `iam:DeleteRolePolicy` no papel das instâncias (saída `instance_role_name`).

**Com `use_ssm_parameters = false`** (padrão, sem aprovação) — bucket `gestor-cobranca-<env>-secrets-<conta>`, em `s3://…/<env>/<nome>` (o papel das instâncias lê só `<env>/app/*`; `migration/*` como acima): SSE, versionamento, TLS obrigatório, sem acesso público e política que **nega** leitura a qualquer principal que não seja o papel das instâncias ou os administradores de `secrets_admin_principal_arns`, e nega escrita a todos exceto esses administradores — inclusive outros usuários da conta com permissões amplas de S3. Os logs de acesso do S3 registram cada leitura.

Nas instâncias, o user-data grava os PEM em `/etc/gestor-cobranca/` (0600, dono `gestor`) e as variáveis sensíveis em `/etc/gestor-cobranca/secrets.env` (0600, `root`), lido pelo systemd antes de trocar para o usuário do serviço. As variáveis não sensíveis ficam em `app.env`.

**Senha mestre do RDS** — `manage_master_user_password = true`: o próprio RDS gera a senha e a guarda num segredo do Secrets Manager que ele mesmo gerencia e rotaciona. O Terraform só conhece o ARN (`db_master_user_secret_arn`); a senha nunca aparece no plano, no state nem em variável. A conta mestre é usada só para criar os papéis e rotacionar senhas (`scripts/deploy/db-admin.sh`). Para isso, `db_admin_access = true` dá temporariamente ao papel das instâncias `secretsmanager:GetSecretValue` **apenas nesse segredo**. Desligue logo depois do uso. A mudança altera só a política IAM, sem recriar instâncias.

## Pré-requisitos

- Terraform ≥ 1.10 (ou OpenTofu ≥ 1.10; os testes de plano exigem Terraform ≥ 1.11 — a checagem local do §8 usa a imagem Docker 1.13.5), AWS CLI v2, `jq`, `openssl`; para o build: JDK 21, Maven 3.9+, Node/npm (frontend).
- Credenciais AWS com permissão de administração da infraestrutura (de preferência SSO), na região `sa-east-1`.
- Certificado TLS do domínio (ARN no ACM) ou aprovação de `enable_acm_certificate`.
- Plugin do Session Manager na AWS CLI, para sessões interativas.

## 1. Bootstrap do state (uma vez por conta)

```bash
scripts/ops/bootstrap-state.sh --region sa-east-1
cd infra/terraform/envs/homologacao
cp backend.hcl.example backend.hcl          # ajustar o ID da conta (não versionado: infra/terraform/.gitignore)
cp terraform.tfvars.example terraform.tfvars # ajustar (não versionado: *.tfvars no .gitignore da raiz)
terraform init -backend-config=backend.hcl
```

**Trava das versões do provider** (decisão 527). O `.terraform.lock.hcl` de cada ambiente é versionado, com os hashes das plataformas de quem executa o Terraform; hoje trava o `hashicorp/aws` 6.72.0 para `linux_amd64`, `linux_arm64`, `darwin_amd64` e `darwin_arm64` (gerado com o Terraform 1.13.5). A cada atualização do provider, regere nos dois ambientes:

```bash
for e in homologacao producao; do
  terraform -chdir=infra/terraform/envs/$e providers lock \
    -platform=linux_amd64 -platform=linux_arm64 -platform=darwin_amd64 -platform=darwin_arm64
done
git add infra/terraform/envs/*/.terraform.lock.hcl   # commit no mesmo PR
```

Depois disso, `terraform init` usa exatamente as versões e os hashes travados (`-lockfile=readonly` recusa qualquer divergência). Com OpenTofu, o arquivo registra `registry.opentofu.org/hashicorp/aws`: use uma única ferramenta por repositório.

O state fica num bucket versionado e criptografado, com trava nativa do S3 (`use_lockfile`, sem DynamoDB). Um bucket serve aos dois ambientes, com chaves distintas.

## 2. Ordem de aplicação (primeira vez em cada ambiente)

1. **Base, sem computação.** Com `enable_compute = false`:
   ```bash
   terraform apply
   ```
   Cria rede, security groups, buckets, RDS (cerca de 15 min), ALB e observabilidade. O RDS sobe com o banco `cobranca` e só a conta mestre.
2. **Segredos.**
   ```bash
   scripts/ops/provision-secrets.sh --env homologacao generate
   printf '%s' 'usuario-smtp' | scripts/ops/provision-secrets.sh --env homologacao set app/smtp-username
   scripts/ops/provision-secrets.sh --env homologacao set app/smtp-password   # digita o valor e Ctrl-D
   scripts/ops/provision-secrets.sh --env homologacao check
   ```
3. **Primeiro artefato.**
   ```bash
   scripts/deploy/build.sh --env homologacao --version 0.1.0
   ```
4. **Computação em modo bootstrap.** No `terraform.tfvars`: `enable_compute = true`, `bootstrap_mode = true`, `db_admin_access = true`, `initial_artifact_version = "0.1.0"` e o primeiro administrador da plataforma (`platform_admin_email`, `platform_cnpj` e, opcional, `platform_admin_name`; decisão 520), depois `terraform apply`. A instância sobe e o serviço inicia, mas ainda não fica *ready*: o banco não tem papéis nem schema e o systemd reinicia a aplicação a cada 10 s. Com `bootstrap_mode`, o ASG usa o health check do EC2, então a instância não é substituída em ciclo.
5. **Papéis do banco** (`scripts/db/bootstrap-roles.sql`, executado na instância via SSM com a conta mestre):
   ```bash
   scripts/deploy/db-admin.sh --env homologacao bootstrap-roles
   ```
6. **Migrations:**
   ```bash
   scripts/deploy/migrate.sh --env homologacao --version 0.1.0
   ```
   Na tentativa seguinte do systemd, a aplicação inicia e o target fica saudável no ALB. Na primeira subida completa, o `PlatformBootstrap` cria o tenant `plataforma` e o primeiro `PLATFORM_ADMIN` e envia o link de ativação (72 h); nas seguintes, nada é recriado nem sobrescrito.
7. **Modo normal.** Volte `bootstrap_mode = false` e `db_admin_access = false` e rode `terraform apply`. O health check passa a ser o do ALB e a instância perde o acesso à senha mestre.
8. **DNS.** Aponte o domínio para `alb_dns_name` (CNAME) ou use `enable_route53`.

## 3. Implantação de uma versão

```bash
scripts/deploy/build.sh   --env producao --version 1.4.0      # testes, empacota, publica (imutável)
scripts/deploy/release.sh --env producao --version 1.4.0      # migrations + instance refresh
```

O `release.sh`:

1. executa `migrate.sh` (uma única vez, numa instância do ASG, via SSM Run Command);
2. cria uma versão do launch template a partir da mais recente, trocando só a tag `ArtifactVersion`;
3. dispara o *instance refresh* (`MinHealthyPercentage` 90, `MaxHealthyPercentage` 200: sobe as novas antes de retirar as antigas), com reversão automática se o alarme de 5xx ou o de instâncias não saudáveis disparar;
4. aguarda o fim. O ALB drena cada instância antiga (*deregistration delay* de 60 s) e o Spring encerra de forma graciosa (`SIGTERM`).

Na instância, o user-data lê a versão pela tag (IMDSv2), baixa `artifacts/<versão>/gestor-cobranca.jar` e `SHA256SUMS` e **recusa** o artefato se o hash não conferir.

**Rollback:**

```bash
scripts/deploy/release.sh --env producao --rollback                         # volta ao artefato anterior
scripts/deploy/release.sh --env producao --rollback --to-template-version 12
```

O rollback cria uma versão nova do launch template com o conteúdo da anterior e repete o refresh. As migrations **não** são revertidas, porque são sempre compatíveis com a versão anterior (*expand/contract*). Se a AWS reverter um refresh sozinha, o `release.sh` restaura o launch template para a versão em uso e termina com erro.

**Invariante com o Terraform:** a versão mais recente do launch template é sempre a que está em uso. O Terraform referencia `latest_version` e ignora mudanças de tag no launch template. Quando ele altera o template (AMI, tipo de instância, scripts de bootstrap), a nova versão herda a `ArtifactVersion` vigente e o próprio Terraform dispara o refresh.

## 4. Contrato com o backend

| Item | Contrato |
| --- | --- |
| Porta | 8080 (`SERVER_PORT` padrão) |
| Health | `/actuator/health/readiness` (ALB) e `/actuator/health/liveness`; `/actuator/**` é bloqueado na borda (404) e o ALB faz o health check direto na instância |
| Encerramento | `SIGTERM` → `server.shutdown=graceful`; o systemd espera até 60 s |
| Frontend | `build.sh` localiza o `index.html` em `frontend/dist/` (hoje `dist/gestor-cobranca-web`, `outputPath.browser` vazio no `angular.json`) e copia a pasta para `static/` do JAR (servido em `/`) |
| Logs | `${LOG_DIR}` = `/var/log/gestor-cobranca`: `technical.log`, `business.log`, `access.log` (JSON, uma linha por evento, com `env`, `eventType`, `success`) |
| Métricas | Micrometer → CloudWatch, namespace `GestorCobranca`, tags comuns `application` e `env`. Os alarmes usam `jobs.dead`, `events.publications.incomplete`, `access.log.write_failures`, `audit.seal.failures`, `access.events{type,success}`, `communication.inbox.sla.breaches`, `communication.realtime.listener.failures`, `jobs.executed{type,outcome}`, `ingestion.subject.recheck.rearmed{outcome}`, `telephony.provider.commands{provider,operation,outcome}`, `companyregistry.snapshot.age_days` e `companyregistry.refresh.failures{step,code}` (base do CNPJ, ADR 0014), as `portal.*` do portal do devedor (decisão 1715), `communication.send.attempts{channel,provider,outcome}` e `payment.instructions{type,outcome}` (decisão 1716), `<modulo>.jobs.failures{job}`, `analytics.refresh.failures{trigger}` e `costing.refresh.failures{trigger}` (decisões 1926 e 1929) (com os sufixos `.value` e `.count` do registro CloudWatch; métricas com tags próprias são somadas por Metrics Insights no alarme) |
| Runtime | `SPRING_FLYWAY_ENABLED=false`; conecta como `app_runtime_login` |
| S3 | objetos da aplicação sob `tenants/` e, só para o job da base do CNPJ, `reference/companyregistry/` (sem `DeleteObject`; regra `reference-expiration` apaga em `app_reference_expiration_days`, padrão 70 dias, a versão anterior e o multipart incompleto em 1 dia; decisão 1770) — é o que o IAM permite. Arquivos de evidência recebem a tag `retention-class=evidence`, que o lifecycle move para Glacier. Arquivos de importação (CSV, XLSX, registros da API, PDF e o CSV canônico gerado do PDF) recebem a tag `retention-class=import`: depois do descarte pela retenção da aplicação, a versão anterior ao delete marker expira em `app_import_noncurrent_expiration_days` (padrão 1 dia), em vez dos 365 dias das demais versões. Objetos gravados antes dessa tag: marque uma vez com `scripts/ops/tag-import-objects.sh`. A aplicação não sobrescreve chaves: toda versão anterior sob `tenants/` é um arquivo descartado (retenção ou anonimização do titular) e expira em `app_discarded_noncurrent_expiration_days` (padrão 30 dias, regra `tenants-noncurrent-expiration`, decisão 1462); vale o menor prazo entre as regras |
| **Modo migrate** | `java -jar gestor-cobranca.jar --spring.main.web-application-type=none --app.mode=migrate --app.scheduling.enabled=false`, com o mesmo ambiente das instâncias acrescido de `SPRING_FLYWAY_ENABLED=true`, `DB_MIGRATION_USERNAME=app_owner`, `DB_MIGRATION_PASSWORD`, `LOG_DIR=/var/log/gestor-cobranca/migrate` e `CLOUDWATCH_METRICS_ENABLED=false`. O processo aplica o Flyway e **termina** com código 0, ou ≠ 0 em qualquer falha. Não pode abrir porta, executar jobs nem publicar eventos, e precisa concluir dentro de `migration_timeout_seconds` (padrão 55 min) com heap de 512 MiB |

Variáveis de ambiente entregues às instâncias: `SPRING_PROFILES_ACTIVE=prod`, `SPRING_FLYWAY_ENABLED=false`, `APP_ENV`, `APP_BASE_URL`, `APP_INSTANCE_ID` (IMDSv2), `DB_URL` (`…?sslmode=verify-full&sslrootcert=/etc/gestor-cobranca/rds-ca.pem`, bundle global de CA do RDS baixado no boot), `DB_USERNAME=app_runtime_login`, `DB_PASSWORD`, `DB_POOL_SIZE`, `APP_CRYPTO_KEY_K1` (e `APP_CRYPTO_KEYS_<ID>`), `APP_CRYPTO_ACTIVE_KEY_ID`, `APP_CRYPTO_BLIND_INDEX_KEY`, `JWT_ISSUER`, `APP_SECURITY_JWT_PRIVATE_KEY=file:/etc/gestor-cobranca/jwt-private.pem`, `APP_SECURITY_JWT_PUBLIC_KEY=file:/etc/gestor-cobranca/jwt-public.pem`, `S3_BUCKET`, `S3_KMS_KEY_ID`, `AWS_REGION`, `CLOUDWATCH_METRICS_ENABLED=true`, `LOG_DIR`, `LOG_LEVEL`, `CORS_ALLOWED_ORIGINS`, `APP_HTTP_TRUSTED_PROXIES` (sub-redes públicas do ALB; o user-data recusa subir sem elas), `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `JOBS_CONCURRENCY`, `JOBS_DISPATCH_CONCURRENCY` (`jobs_dispatch_concurrency` do ambiente, repassada ao módulo `compute`, padrão 8: vagas da execução imediata de jobs depois do commit; decisão 904), `JVM_MAX_RAM_PERCENTAGE`, `ASSISTANT_BEDROCK_ENABLED`, `ASSISTANT_BEDROCK_REGION`, `ASSISTANT_BEDROCK_STANDARD_MODEL_ID`, `ASSISTANT_BEDROCK_ADVANCED_MODEL_ID`, `ASSISTANT_BEDROCK_INTERNATIONAL_TRANSFER_APPROVED`, `HELPDESK_BEDROCK_ENABLED`, `HELPDESK_BEDROCK_REGION`, `HELPDESK_BEDROCK_MODEL_ID`, `HELPDESK_BEDROCK_INTERNATIONAL_TRANSFER_APPROVED`, `HELPDESK_GITHUB_REPOSITORY`, `HELPDESK_GITHUB_REQUIRE_PRIVATE`, com os chamados ligados `HELPDESK_GITHUB_TOKEN` (segredo) (sem credenciais da AWS: o SDK usa o papel da instância), `PAYMENT_PIX_ALLOWED_HOSTS` (`payment_pix_allowed_hosts`; decisão 313), `PAYMENT_WEBHOOK_MTLS_ENABLED` (`payment_webhook_mtls_enabled`, hoje sempre `false`; decisão 316), `APP_BOOTSTRAP_PLATFORM_ADMIN_EMAIL`, `APP_BOOTSTRAP_PLATFORM_CNPJ` e `APP_BOOTSTRAP_PLATFORM_ADMIN_NAME` (só quando `platform_admin_*`/`platform_cnpj` estão no tfvars; decisão 520) com `company_registry_enabled = true`, `COMPANYREGISTRY_REFRESH_ENABLED=true`, `COMPANYREGISTRY_SOURCE_PROVIDER=receita`, `COMPANYREGISTRY_SHARE_TOKEN` (`company_registry_share_token`) e `REFERENCE_DB_PASSWORD` (segredo; decisão 1836) e `JAVA_OPTS` (`java_opts_extra` do módulo `compute`, vazio por padrão).

**Dado pessoal no state:** `platform_admin_email` é marcado `sensitive` (não aparece no plano nem nas saídas), mas vai ao user-data do launch template e, portanto, ao state, que fica no bucket cifrado e de acesso restrito do §1. Use uma caixa funcional da operação e, depois de criado o administrador, as variáveis podem sair do tfvars (decisão 520).

## 5. Rotação de segredos

Quem rotaciona: um administrador incluído em `secrets_admin_principal_arns` (ou com acesso ao prefixo SSM). Cada rotação termina com um `release.sh` da versão **atual**, que recria as instâncias para relerem os segredos.

| Segredo | Procedimento |
| --- | --- |
| Senha de `app_runtime_login` | (1) `provision-secrets.sh --env E generate --only app/db-password --force`; (2) `terraform apply` com `db_admin_access = true`; (3) `db-admin.sh --env E rotate-password app_runtime_login`; (4) `release.sh --env E --version <atual> --skip-migrations` **imediatamente**: entre os passos 3 e 4, novas conexões das instâncias antigas falham (o pool existente continua); (5) `db_admin_access = false` |
| Senha de `app_reference_loader_login` | o mesmo procedimento com `--only app/db-reference-loader-password` e `rotate-password app_reference_loader_login`; só o job da base do CNPJ usa a senha (uma conexão por execução), então basta a próxima implantação |
| Senha de `app_owner` | passos 1 a 3 com `migration/db-owner-password` e `app_owner`; não exige refresh |
| Senha mestre do RDS | gerenciada pelo RDS (rotação automática a cada 7 dias, ou sob demanda no console/CLI) |
| Chave AES de campo | gerar `app/crypto-key-k2` (`CRYPTO_KEY_IDS="k1 k2" provision-secrets.sh … generate`), aplicar `crypto_key_ids = ["k1","k2"]` e `crypto_active_key_id = "k2"` (o Terraform faz o refresh); a chave antiga continua decifrando até a recifragem dos dados pelo backend |
| Chave do blind index | **não rotacionável** sem reindexação; o script recusa |
| Par JWT | `generate --only app/jwt-private-key --force` + refresh; os *access tokens* emitidos com a chave anterior expiram em até 10 min (sessões continuam pelo refresh token) |
| Certificado TLS | ACM renova sozinho; com certificado importado, reimportar no mesmo ARN |

## 6. Operação

- **Sessão na instância:** `aws ssm start-session --target <instance-id>` (sem SSH, auditada).
- **Logs:** grupos `/gestor-cobranca/<env>/{technical,business,access,run-command}`; consultas salvas no Logs Insights (`<prefixo>/tecnico/…`, `/acesso/…`, `/negocio/…`).
- **Arquivo do log de acesso (5 anos):** `scripts/ops/export-access-logs.sh --env producao` todo mês, pelo operador com o script (não há pipeline de CI/CD; decisão 474) (exporta o mês anterior para `s3://…-logs-…/cloudwatch-export/access/AAAA-MM/`; Glacier após 30 dias, expira em 5 anos).
- **Snapshot manual mensal do RDS (12 meses):** pelo operador (decisão 474), `aws rds create-db-snapshot --db-instance-identifier <db_identifier> --db-snapshot-identifier <db_identifier>-mensal-AAAA-MM`. Os snapshots com mais de 12 meses são apagados pelo mesmo passo.
- **Homologação fora do horário:** `business_hours_schedule` zera o ASG fora do horário. O RDS continua ligado, porque o agendamento de parada do RDS exigiria um serviço não autorizado.
- **Agendamento × Terraform:** fora do horário o agendamento zera `min/max` do ASG de homologação; um `terraform apply` nesse período os restaura para os valores do tfvars (sobe instâncias). Aplique em homologação dentro do horário comercial.
- **Alarme de espaço livre no RDS:** depois de um autoscaling de armazenamento, atualize `db_allocated_storage_gib` para o novo tamanho.

## 7. Custos por fase (ordem de grandeza, US$/mês, `sa-east-1`, on-demand)

Estimativas a recalcular no [AWS Pricing Calculator](https://calculator.aws/) antes da contratação (ver §5 do documento de infraestrutura).

| Item | Fase 1 (produção) | Fase 2 (produção) | Homologação (fase 1, ASG 12 h/dia útil) |
| --- | --- | --- | --- |
| EC2 `t4g.medium` (1 → 2) + EBS gp3 30 GiB | 45–60 | 90–120 | 15–25 |
| ALB | 25–35 | 30–50 | 20–25 |
| NAT Gateway (1 → 2) + tráfego | 50–70 | 100–140 | 45–55 |
| RDS `db.t4g.medium` Single-AZ → Multi-AZ, gp3 90 GiB (homologação 50 GiB; decisão 1836) | 118–135 | 225–270 | 110–120 |
| S3 (app, artefatos, logs) | 3–8 | 8–20 | 1–3 |
| CloudWatch (logs, métricas da app e do agente, ~40 alarmes, painel) | 20–45 | 45–110 | 10–20 |
| VPC Flow Logs (REJECT) | 1–5 | 2–10 | 1–3 |
| WAF (aprovação) | — | 15–30 | — |
| Endpoints de interface (`enable_interface_endpoints`, 5 × 2 AZs) | — | ~75 (opcional) | — |
| **Total aproximado** | **~US$ 265–360** | **~US$ 515–750** | **~US$ 200–250** |

Principais alavancas: Savings Plans e instância reservada do RDS na fase 2; desligar a homologação fora do horário (ou reduzir o RDS de homologação para `db.t4g.small`); retenção curta do log técnico; ajuste do tamanho das instâncias pelas métricas de 30 dias.

## 8. Validação

Sem conta nem credenciais da AWS e sem instalar o Terraform (só Docker):

```bash
scripts/infra/terraform-check.sh                         # toda a árvore: envs/* e modules/*
scripts/infra/terraform-check.sh modules/observability   # só os diretórios indicados (relativos a infra/terraform)
```

O script roda a imagem oficial `hashicorp/terraform:1.13.5`, fixada por digest (troque com `TF_IMAGE=...`), numa cópia temporária em `~/.cache/gestor-cobranca/terraform-check.*` (pasta compartilhada com o Docker Desktop; apagada ao fim). Isolamento (decisão 913):

- **o que vai para a cópia:** só os arquivos que o git lista (`git ls-files --cached --others --exclude-standard`) em `infra/terraform`, `scripts/instance` e `scripts/db` (estes lidos pelo módulo `compute`). Uma segunda barreira descarta, mesmo que estejam no índice, `.terraform/`, `*.tfstate*`, `*.tfvars`, `*.tfvars.json`, `backend.hcl`, `override.tf`/`*_override.tf(.json)`, `*.tfplan`/`tfplan`, `.env*`, `*.pem` e `*.key`;
- **lock:** o `.terraform.lock.hcl` dos ambientes também é usado nos módulos, que não têm lock próprio; todo `init` roda com `-lockfile=readonly` (versão ou hash divergente falha);
- **rede:** só o `init` acessa a rede (`registry.terraform.io`); `fmt`, `validate` e `test` rodam com `--network none`;
- **contêiner:** `--cap-drop ALL`, `--security-opt no-new-privileges`, usuário de quem executa; nenhuma variável de ambiente nem credencial da máquina é repassada.

Etapas:

1. `terraform fmt -check -recursive` em toda a árvore;
2. `terraform init -backend=false -lockfile=readonly` em cada ambiente e módulo;
3. `terraform validate`;
4. `terraform test` onde houver `*.tftest.hcl`: planos (`command = plan`) com `mock_provider "aws"` e `override_during = plan` (Terraform ≥ 1.11), sem chamar a AWS.

Termina com um resumo por diretório e código ≠ 0 em qualquer falha. Na primeira execução baixa o provider do `registry.terraform.io` para `~/.cache/gestor-cobranca/terraform-plugins` (`TF_PLUGIN_CACHE=...`; cerca de 700 MB); as seguintes levam cerca de 1 min.

Limites do provider simulado: os atributos calculados que o teste não fixa (ARNs, ids) ficam desconhecidos no plano, e o JSON das políticas IAM é simulado. Por isso os testes conferem os documentos de origem das políticas (e não o JSON aplicado) e fixam ARNs com `mock_resource`/`override_resource` onde a asserção depende deles.

| Testes | O que garantem |
| --- | --- |
| `envs/*/tests/plan.tftest.hcl` | combinações de fase e de serviços que requerem aprovação, guardas entre variáveis (conexões, certificado, Bedrock, Pix, e-mail de entrada), segredos de migração fora do runtime, primeiro administrador, `jobs_dispatch_concurrency` no `instance.conf` |
| `modules/mail_inbound/tests` | alarmes da DLQ (> 0) e da idade da mensagem mais antiga da fila principal (> 15 min) com o tópico de alarmes, e sem destino quando a notificação está desligada |
| `modules/storage/tests` | bloqueio público completo, ACLs desativadas, SSE (SSE-S3 ou KMS, logs sempre SSE-S3), versionamento, sem `force_destroy`, todo bucket com política; nos documentos de origem da política, negação de requisição sem TLS ou com TLS < 1.2 e escrita no bucket de segredos só pelos administradores (o documento combinado só é lido depois do apply) |
| `modules/database/tests` | RDS não público, só pelo `sg-db`, criptografado (chave do cliente também no Performance Insights), senha mestre gerenciada pelo RDS, proteção contra exclusão e snapshot final, `rds.force_ssl` e TLS ≥ 1.2, PostgreSQL 16 |
| `modules/security/tests` | entrada da internet só no `sg-alb` (80/443); `sg-app` só do `sg-alb`; `sg-db` só do `sg-app`; saída do `sg-app` para a internet só 443 e 587; todas as regras TCP (protocolo `-1` ignoraria as portas) |
| `modules/compute/tests` | IMDSv2 obrigatório (hop limit 1), volumes do launch template com `encrypted = true`, launch template sem interface de rede própria, user-data com a configuração (`jobs_dispatch_concurrency`, `jobs_concurrency`, proxies confiáveis) e sem marcadores de segredo (senha, chave privada, chaves de cifra), papel do runtime sem `migration/*` nem a senha mestre (salvo com `db_admin_access`) |
| `modules/observability/tests` | alarmes `telephony-bridge-interrupted`, `ingestion-subject-recheck-dead` e `ingestion-subject-recheck-rearm-error` (métrica, filtros, janela, ações no tópico SNS dos alarmes), alarmes da aplicação e da telefonia no painel (e o de memória livre do RDS, com o limiar no gráfico do RDS), consulta salva do runbook, retenção e preservação dos grupos de log; `debtor_portal.tftest.hcl` e `providers.tftest.hcl`: consulta exata do Metrics Insights de cada alarme (dimensões do SCHEMA e filtro), limiares e sem dimensão sensível; limiar de provedor e de códigos enviados do portal 0 recusado; `alarms.tftest.hcl` confere que toda consulta do Metrics Insights do módulo tem as dimensões entre aspas (palavras reservadas); os alarmes e um gráfico com a mesma consulta no painel; `creditor_portal.tftest.hcl` e `compliance.tftest.hcl`: os alarmes no painel e o gráfico com as consultas dos alarmes (métricas de base ocultas, só dimensões técnicas) |

Scripts de shell (sem Docker: `bash -n`; o `shellcheck` também roda pela imagem `koalaman/shellcheck`):

```bash
bash -n scripts/{infra,instance,deploy,ops}/*.sh && shellcheck -x -P SCRIPTDIR scripts/{infra,instance,deploy,ops}/*.sh
```

Fora do alcance da checagem local (precisam de conta AWS ou de ferramenta nova): `terraform plan` real contra a conta, limites e cotas da conta, validação de políticas IAM pelo IAM Access Analyzer e análise estática de segurança (tflint/checkov).
