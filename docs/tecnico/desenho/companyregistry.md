# Desenho — módulo `companyregistry` (base aberta do CNPJ)

**Situação.** F2.1 da qualificação do devedor PJ, implementada (V2700; `CompanyRegistryIT`). Fontes deste desenho:
- [ADR 0014](../../arquitetura/adr/0014-base-aberta-do-cnpj-em-tabela-global-de-referencia.md);
- decisões 1764, 1769–1773 e 1830–1836;
- regra de produto em [qualificacao-devedor-pj.md](../../negocio/qualificacao-devedor-pj.md) §5 e §10;
- avaliação preventiva do `engenheiro-seguranca` e parecer do `arquiteto` (04/12/2026), com os requisitos de aceite
  SEG-20261204-40 a -49 em [seguranca-riscos.md](../seguranca-riscos.md).

O uso pelo `debt` (verificação automática) está em [debt.md](debt.md) §17.

## 1. Visão geral

O módulo baixa uma vez por mês os Dados Abertos do CNPJ publicados pela Receita Federal. De cada estabelecimento,
guarda só as colunas mínimas numa tabela global de referência e responde, por CNPJ, à situação cadastral e à
natureza jurídica.

O módulo **não conhece** devedor, credor, assessoria nem quem consultou:
- nenhuma tabela tem `tenant_id`;
- nenhuma linha registra consulta;
- não há cache por CNPJ;
- a base só é escrita a partir dos arquivos da Receita.

Isso fecha a inferência entre assessorias.

```
Receita (WebDAV, HTTPS) ──► download em partes ──► S3 reference/companyregistry/AAAA-MM/ (70 dias)
                                                        │
                                                        ▼
                           leitura em fluxo (zip → CSV Latin-1 → colunas mínimas tipadas)
                                                        │ COPY (papel app_reference_loader)
                                                        ▼
       staging UNLOGGED ──► tabela inativa (establishment_a|b), por faixa ──► validação ──► troca (UPDATE)
                                                                                              │
                              debt ──► CompanyRegistryLookup#find (app_runtime, só leitura) ◄─┘
```

Dependências: só `shared`.
- Consumidor da consulta: só o `debt` (regra no `ArchitectureTest`).
- O `sandbox` implementa a SPI `companyregistry :: spi` (§10).

## 2. Fonte e saída de rede

**Host e configuração.** O host é único: `arquivos.receitafederal.gov.br`, um compartilhamento público Nextcloud. O
token do compartilhamento e o caminho (`Dados/Cadastros/CNPJ`) ficam em configuração, porque a Receita já trocou o
token antes:
- `app.companyregistry.source.share-token`;
- `…source.path`.

**Validação na subida** (SEG-20261204-44). A aplicação não sobe se alguma destas regras falhar:
- token `^[A-Za-z0-9]{8,64}$`;
- path em segmentos `^[A-Za-z0-9_-]+$`;
- host exato, sem curinga;
- lista de hosts não vazia.

**Descoberta do mês** (SEG-20261204-45). `PROPFIND` (`Depth: 1`) em
`https://arquivos.receitafederal.gov.br/public.php/dav/files/<token>/<path>/`. Regras:
- só vale a resposta 207;
- leitura de até 1 MB, contada no fluxo;
- parser XML endurecido: `disallow-doctype-decl`, `FEATURE_SECURE_PROCESSING`, sem XInclude nem entidades, com
  namespaces (`DAV:`);
- do `href` decodificado, que precisa começar pelo caminho pedido, vale só o último segmento no formato
  `^\d{4}-(0[1-9]|1[0-2])$`;
- o mês precisa ser `YearMonth` válido e **menor ou igual ao mês corrente** (America/Sao_Paulo); assim uma pasta
  `9999-12` não congela a atualização;
- vale o maior mês e, se ele for recusado (§6), o mês seguinte da Receita volta a ser tentado normalmente.

**Arquivos.** Só `Empresas0..9.zip` e `Estabelecimentos0..9.zip`:
- nunca `Socios*`, `Simples` nem as tabelas de domínio;
- lista fechada de nomes: arquivo a mais é ignorado, arquivo esperado ausente falha o passo;
- a URL de cada arquivo é montada da configuração e de um nome da lista fechada, e nenhum link da resposta é
  seguido;
- `getcontentlength` nunca aumenta os tetos;
- `getetag` é saneado (`^[A-Za-z0-9"\-:/]{1,128}$`) antes de ir para o banco e para os metadados do S3.

**Guarda de saída** (ADR 0014 §9, SEG-20261204-44). As regras puras saem do `payment` e vão para
`shared.net.OutboundAddressRules`. O Pix continua com a própria guarda, com a semântica dele. A guarda do módulo:
- é **estrita**: lista vazia recusa;
- roda a cada requisição: o PROPFIND, cada GET e cada retomada;
- confere todos os endereços resolvidos contra faixas internas, loopback, link-local e metadados, inclusive IPv4
  embutido em IPv6 (NAT64 `64:ff9b::/96`, 6to4 `2002::/16`, Teredo `2001::/32`);
- só HTTPS, com a cadeia pública da JVM;
- nenhum `TrustManager` nem `HostnameVerifier` próprio no módulo (regra no `ArchitectureTest`), e nenhum proxy
  configurável; a validação do nome no TLS é o que neutraliza troca de DNS entre a conferência e a conexão;
- redirecionamento nunca é seguido (`HttpClient.Redirect.NEVER`; um 3xx falha o passo);
- prazos de conexão e de leitura, e prazo total por arquivo menor que o da trava (§6).

**Sem retomada parcial** (SEG-20261204-47; decisão 1832). Um arquivo que falha recomeça inteiro (o maior tem
~2,3 GB), então não há `Range` nem mistura de versões dentro de um arquivo:
- o GET precisa responder 200, com `Content-Length` e `ETag` iguais aos da listagem; senão, `SOURCE_CHANGED`;
- antes do staging, uma nova listagem confere ETag e tamanho dos 20 arquivos contra o manifesto; se mudarem, os
  arquivos voltam a pendentes e o download do mês recomeça;
- a leitura do corpo tem prazo de inatividade e prazo total por arquivo (`max-file-duration`, padrão 3 h, sempre menor
  que o prazo da execução; SEG-20261204-50): estourado qualquer um, o fluxo é fechado (o `HttpClient` não tem prazo de
  leitura do corpo).

**Autenticidade** (R-14). A Receita não publica hash nem assinatura. A confiança fica no TLS do host oficial, no
formato estrito e na plausibilidade (§6). O SHA-256 calculado no download vai para o manifesto e prova que a carga
leu exatamente o que foi baixado.

## 3. Arquivos brutos no S3 (decisão 1770)

**Chave e porta de saída.** `reference/companyregistry/<AAAA-MM>/<nome>.zip`, no bucket da aplicação. O prefixo fica
fora de `tenants/`. O módulo tem a porta de saída própria `ReferenceArchive`, sem usar a `FileStorage`, que garante
nunca ler arquivo de outro tenant:
- o adaptador S3 reaproveita o `S3Client` e o `StorageProperties` do `shared`;
- o adaptador de sistema de arquivos atende local, sandbox e testes;
- os dois seguem `app.storage.provider`.

**Upload em fluxo, sem arquivo temporário do tamanho do zip.** Upload multipart com partes de 16 MB, uma parte em
memória por vez, sempre com a mesma criptografia da aplicação (SSE-KMS). O hash só é conhecido no fim, por isso a
ficha (tamanho, SHA-256 e ETag de origem) vai num objeto ao lado (`<chave>.meta`). O papel tem `ListBucket` restrito ao
prefixo; se o S3 ainda responder 403 a um objeto ausente, a consulta da ficha falha com `ARCHIVE_ERROR` (só acontece
com o manifesto já marcando o arquivo como baixado) — conferir na homologação.

**Ciclo de vida** (módulo Terraform `storage`, regra `reference-expiration` no prefixo `reference/`):
- a versão atual expira em 70 dias;
- a anterior, em 1 dia;
- o marcador de exclusão restante é removido;
- multipart incompleto é abortado em 1 dia, porque as partes também trazem dados de contato.

**IAM** (módulo `compute`). Um statement próprio para `reference/companyregistry/*`, coberto pelo `tftest`:
- objetos: só `GetObject`, `PutObject`, `AbortMultipartUpload` e `ListMultipartUploadParts`, sem `DeleteObject`
  (quem apaga é o ciclo de vida);
- `ListBucket` só com o prefixo.

**Conteúdo dos zips.** Os zips de Estabelecimentos trazem nome, endereço, telefone e e-mail de todas as empresas,
inclusive MEIs. Ficam até 70 dias e nenhum outro fluxo os lê. O papel do IAM e a credencial do loader são os mesmos
das instâncias da aplicação enquanto o job rodar nelas: o isolamento do prefixo e da credencial fica limitado a isso
(risco residual R-16, de SEG-20261204-48, aceito pelo responsável em 04/12/2026; reavaliar antes da produção; ADR 0014 §7).

## 4. Leitura dos arquivos

**Zip** (SEG-20261204-46). O zip é lido em fluxo a partir do S3:
- exige exatamente uma entrada de arquivo comum, conferida antes do estado `STAGED` (`getNextEntry()` devolve
  `null` no fim);
- recusa diretório e caminho com `..`; o nome não importa;
- erro de CRC falha o passo;
- tetos: 10 GB descompactados por arquivo (configurável), um teto total por mês e razão de compressão de até 50×,
  medida com os bytes comprimidos contados no fluxo de origem (sem confiar nos tamanhos do cabeçalho);
- o SHA-256 é calculado sobre o **mesmo** fluxo que alimenta o staging e, se divergir do manifesto, o passo falha.

**CSV.** ISO-8859-1, separador `;`, todos os campos entre aspas duplas, LF, sem cabeçalho. O leitor é próprio
(`ReceitaLayout`, sem biblioteca nova):
- linha de até 4 KB; além disso, descarta até o próximo LF sem acumular em memória e conta como rejeitada;
- divide pela sequência `";"` depois da aspa inicial e da final;
- linha com outro número de colunas (7 em Empresas, 30 em Estabelecimentos) é rejeitada;
- uma rejeição guarda só o motivo, nunca a linha, e nenhuma exceção carrega conteúdo de campo
  (SEG-20261204-43).

**Só as colunas mínimas saem do leitor** (decisão 1769), já tipadas:
- Empresas: CNPJ básico (col. 1) e natureza jurídica (col. 3, 4 dígitos);
- Estabelecimentos: CNPJ básico, ordem e DV (col. 1–3), situação (6), data da situação (7), motivo (8), início da
  atividade (11), CNAE principal (12), situação especial (29) e data dela (30).

Razão social, nome fantasia, endereço, contatos, capital social e CNAEs secundários são descartados na leitura.

**Regras de cada campo:**
- **CNPJ**: os 14 caracteres em maiúsculas, aceitos pela regra do `Document` (`[0-9A-Z]{12}\d{2}` e DV; aceita o
  alfanumérico). DV inválido rejeita a linha.
- **Situação**: `01` nula, `02` ativa, `03` suspensa, `04` inapta, `08` baixada. Outro valor rejeita a linha.
- **Datas**: `AAAAMMDD`. Vazio, `0` ou `00000000` viram nulo; data impossível ou fora de 1800–2100 rejeita a linha.
- **Situação especial**: o texto livre vira uma lista fechada (decisão 1834), e o texto nunca é guardado:

  | Texto da Receita | Categoria |
  | --- | --- |
  | `RECUPERACAO JUDICIAL…` | `JUDICIAL_RECOVERY` |
  | `FALIDO`, `FALENCIA…` | `BANKRUPTCY` |
  | `EM LIQUIDACAO`, `LIQUIDACAO…` | `LIQUIDATION` |
  | `INTERVENCAO…` | `INTERVENTION` |
  | qualquer outro texto (inclusive `ESPOLIO…`) | `OTHER` |

  A contagem por categoria fica no manifesto.
- **Pessoa natural** (decisão 1773c): natureza `2135` (empresário individual), natureza do grupo `4xxx` (pessoas
  físicas) **ou natureza desconhecida** (decisão 1834; SEG-20261204-42).
  - A natureza vem de Empresas e os demais campos, de Estabelecimentos, por isso o nulo é aplicado na carga (§6),
    no `insert … select`.
  - Ficam nulos: motivo, situação especial e a data dela, abertura e CNAE.
  - O `check` da tabela garante a regra.
  - O staging guarda esses campos só durante a carga do mês e é esvaziado ao fim (§6).

## 5. Tabelas (schema `companyregistry`, faixa V2700–V2799)

| Tabela | Conteúdo |
| --- | --- |
| `snapshot` | uma linha por mês da Receita (`PURGED`: mês que já foi ativo e cuja tabela foi reaproveitada por uma carga posterior): `reference_month` (único), `target_table` (`A`/`B`), `status`, passo e faixa em andamento, contagens (lidas, rejeitadas por motivo, duplicadas, carregadas, por situação, por categoria de situação especial, sem natureza), datas de cada passo, `failure_code` (código fechado, nunca mensagem). No máximo uma `ACTIVE` (índice único parcial). |
| `snapshot_file` | manifesto: arquivo, tamanho, ETag de origem, SHA-256, chave no S3, estado. |
| `establishment_a`, `establishment_b` | `cnpj varchar(14) collate "C"` (chave primária, ordem de bytes para a carga por faixa; `check (cnpj ~ '^[0-9A-Z]{12}[0-9]{2}$')`), `registration_status smallint` (`check in (1,2,3,4,8)`), `status_date`, `status_reason smallint`, `special_status` (`check` na lista fechada), `special_status_date`, `legal_nature smallint`, `opened_on`, `main_cnae integer`. `check`: natureza nula, `2135` ou `4000–4999` ⇒ motivo, situação especial, data dela, abertura e CNAE nulos. |
| `establishment_current` | visão `union all` das duas tabelas. Cada braço filtra por `(select target_table from snapshot where status = 'ACTIVE') = 'A'` (subconsulta escalar, `InitPlan` com `One-Time Filter`; nunca `join`), e a visão traz o `reference_month` do mesmo snapshot. Trocar de mês é um `UPDATE` em `snapshot`, sem DDL. **Sem** `security_invoker`: o `app_runtime` só tem grant na visão. |
| `stg_company`, `stg_establishment` | staging `UNLOGGED` com as colunas mínimas já tipadas e índice pela chave de junção. |

**Sem `tenant_id` e sem RLS** (exceção explícita à ADR 0002; ADR 0014 §3).

**Proteção da base ativa no banco** (SEG-20261204-41). As duas tabelas físicas têm gatilhos `before truncate` e
`before insert` (por instrução). Eles tomam `pg_advisory_xact_lock` de uma constante do módulo e recusam
(`insufficient_privilege`) quando a tabela é o alvo do snapshot `ACTIVE`. A troca e a volta ao mês anterior tomam a
mesma trava antes do `UPDATE`.

**Grants explícitos por objeto, nunca `on all tables`** (SEG-20261204-48). O schema não entra nos privilégios padrão
da V0001.
- `app_runtime`: só `select` em `establishment_current` e `snapshot`.
- `app_reference_loader`:
  - `usage` no schema;
  - `select, insert, truncate` nas tabelas físicas e no staging;
  - `select, insert, update` em `snapshot` e `snapshot_file`;
  - nenhum `create` e nada fora do schema.

**Papéis de banco** (AQ-07):
- `app_reference_loader` (sem login, `nobypassrls`) e o login `app_reference_loader_login`, com
  `in role app_reference_loader`, limite de 2 conexões e `statement_timeout` de 30 min;
- criados por `scripts/db/bootstrap-roles.sql` e pelo equivalente dos ITs;
- a V2700 recusa com mensagem clara se o papel não existir, e o `ativacao-aws.md` ganha o passo;
- senha no segredo `app/db-reference-loader-password` (`scripts/ops/provision-secrets.sh`), entregue às instâncias
  como `REFERENCE_DB_PASSWORD`, com `gc_assert_db_password_safe`;
- usuário em `REFERENCE_DB_USERNAME` (padrão `app_reference_loader_login`), com o mesmo `DB_URL`
  (`sslmode=verify-full`);
- `db-admin.sh` cobre o bootstrap e a rotação.

**Conexão** (AQ-02, SEG-20261204-43):
- sem pool e sem bean `DataSource`;
- o job abre uma conexão por execução (`DriverManager`), só enquanto segura a trava, e a fecha no fim; prazo de conexão de 20 s, de leitura de 35 min (acima do `statement_timeout`) e keepalive do TCP, para uma conexão meio-aberta não prender a execução nem a trava renovada (AQ-02);
- URL com `logServerErrorDetail=false`, para que violações não tragam o CNPJ na mensagem;
- JDBC com o `COPY … FROM STDIN` do driver, sempre com SQL constante, lista de colunas fixa e valores tipados (nunca
  texto cru do CSV);
- os nomes das tabelas A e B vêm de um enum com identificadores constantes;
- sem senha configurada, o job fica desligado (`companyregistry.loader.disabled` no log técnico) e a consulta
  continua respondendo pela base ativa.

## 6. Job mensal

**Agendamento** (decisão 1831; AQ-02 e AQ-03). `CompanyRegistryRefreshJob` confere diariamente às 20:30 (horário de
Brasília, depois da janela de contato), e nenhuma execução passa das 00:05 (`window-end`), antes da janela noturna
00:10–06:10 dos outros jobs e do backup do RDS; o prazo é o menor entre o início mais 7 horas e esse limite. A carga é
retomável por faixa: a primeira carga pode levar duas ou três noites. No sandbox, confere a cada 10 minutos. Só existe
com `app.companyregistry.refresh.enabled=true` e o agendamento da aplicação ligado (nas instâncias, pela chave
`company_registry_enabled` do Terraform; decisão 1836).
- O método `@Scheduled` só confere se há trabalho e o entrega a um executor próprio de 1 thread
  (`companyregistry-refresh`). A thread do agendador, que é compartilhada, volta na hora.
- O executor roda com trava ShedLock programática (`LockingTaskExecutor`), `lockAtMostFor` de 15 min e renovação
  automática (`KeepAliveLockProvider`). Se a instância cair, outra retoma em minutos.
- A conexão do loader também segura `pg_try_advisory_lock` de sessão enquanto roda.
- O prazo é conferido entre passos e entre arquivos e faixas; o que faltar continua no dia seguinte.

**Passos**, retomáveis pelo estado em `snapshot`:

| Passo | Estado ao fim | O que faz |
| --- | --- | --- |
| descoberta | `DISCOVERED` | `PROPFIND`; mês maior que o último tentado e ≤ corrente → cria a linha com a tabela inativa como alvo |
| download | `DOWNLOADED` | arquivo por arquivo, em partes, para o S3, com manifesto; o que já foi baixado é conferido (tamanho, SHA-256) e reaproveitado |
| staging | `STAGED` | novo `PROPFIND` de conferência; `TRUNCATE` do staging; `COPY` das colunas mínimas de Empresas e Estabelecimentos; contagens no manifesto |
| carga | `LOADED` | (faixa e progresso na mesma transação: a retomada nunca repete uma faixa) confere o staging contra o manifesto (staging `UNLOGGED` vazio depois de queda do banco → volta a `DOWNLOADED`); `TRUNCATE` do alvo em transação **própria e curta** com `lock_timeout` de 5 s (estourou → `LOCK_TIMEOUT`, nova tentativa com espera); `insert … select` **por faixa** de CNPJ (os dois primeiros caracteres), cada faixa em transação própria, com natureza pelo CNPJ básico, regra de pessoa natural e duplicados excluídos; progresso por faixa no `snapshot`; ao fim, `TRUNCATE` do staging |
| validação | `VALIDATED` ou `REJECTED` | plausibilidade (abaixo) |
| troca | `ACTIVE` | sob a trava consultiva: o ativo vira `RETIRED`, depois o novo vira `ACTIVE` (índice único parcial não adiável) |

**Duplicidade** (SEG-20261204-43). Um CNPJ repetido em Estabelecimentos exclui **todas** as ocorrências e conta como
`DUPLICATE`. Um CNPJ básico repetido em Empresas deixa a natureza desconhecida, ou seja, tratada como pessoa
natural. A carga nunca falha por dado e nunca escolhe "o último".

**Plausibilidade** (`PlausibilityRules`):
- carregadas entre 97% e 110% do mês ativo (sem mês ativo, mínimo de 40 milhões; menor só na fonte fictícia, que
  nunca sobe com o perfil `prod`);
- rejeitadas até 0,1% das lidas;
- ativas entre 25% e 60%;
- sem natureza até 0,1%.

Fora disso, o mês fica `REJECTED` com o código do critério e não é ativado. A base anterior continua, e o staging é
esvaziado.

**Volta ao mês anterior.** Enquanto a próxima carga não começa, a tabela do mês `RETIRED` mais recente continua
inteira, e voltar é a mesma troca ao contrário. O gatilho impede que uma carga em andamento escreva na tabela que
voltou a ser ativa: a carga falha com código fechado.

**Falha** em qualquer passo:
- registra `failure_code` fechado, passo e `SQLState`, nunca a mensagem da exceção;
- o próximo dia retoma do passo que falhou;
- com 3 falhas no mesmo passo, o mês fica `FAILED`, e o staging é esvaziado.

**Disco do RDS** (AQ-04). Somando as duas versões (~16 GB), o staging e os temporários durante a carga, o banco
precisa de folga permanente acima dos 50 GiB atuais. Aprovado pelo responsável em 04/12/2026 (issue #31): produção
passa a 90 GiB (padrão do `envs/producao`); homologação sobe para 90 GiB no tfvars só quando a base for ligada lá. O
RDS só aumenta disco (nunca reduz), sem parada, e o limiar do alarme de espaço livre acompanha a variável.

**Duração esperada.** Cerca de 7 GB de download e 70 milhões de linhas, entre 1 e 2 horas. A medir na primeira carga
real e registrar aqui.

## 7. Operação pela plataforma (F2.3)

Tela "Base do CNPJ" da plataforma (`Permission.PLATFORM_ONLY`).
- **Mostra:** o mês ativo e o anterior, o estado de cada passo e as contagens agregadas do manifesto.
- **Ações:**
  - liberar mês recusado;
  - voltar ao anterior;
  - tentar de novo agora.

Todas as ações exigem justificativa e reautenticação e geram `AuditEntry` com o critério recusado
(SEG-20261204-49). Até a F2.3 essas ações não existem, e recusa ou falha aparece só no alarme.

## 8. Consulta (`companyregistry :: usecases`)

`CompanyRegistryLookup#find(Collection<Document>)` → `Map<Document, CompanyRegistration>`:
- até 1.000 CNPJs por chamada; documento que não é CNPJ é recusado;
- parâmetro `cast(? as varchar[])` com `= any(?)`, que usa o índice da tabela ativa (IT com `EXPLAIN`);
- devolve as colunas mínimas, `naturalPerson` (natureza nula, `2135` ou grupo 4) e o `referenceMonth` da base, lido
  da mesma visão.

`CompanyRegistryLookup#currentSnapshot()` → mês ativo e data da ativação.

**Transação e rastro:**
- `@Transactional(readOnly = true)` com propagação padrão: entra na transação de quem chama, sem segunda conexão
  (AQ-08);
- sem contexto de tenant (as tabelas não têm RLS);
- nenhum CNPJ em log, métrica ou evento: só contagens (`found`, `not_found`).

**Requisitos para quem chama** (F2.2; SEG-20261204-49):
- só com o documento de devedor já carregado sob escopo (`requireVisible`), nunca com CNPJ vindo do cliente;
- "não encontrado" não vira situação;
- verificação idempotente por devedor e mês da base.

## 9. Requalificação, logs e métricas

**Sem evento de integração** (decisão 1830; AQ-03). Todo evento do projeto tem tenant, e a troca roda na conexão do
loader, fora da transação que registraria o evento. Na F2.2, o `debt` funciona assim:
- um job diário lê `currentSnapshot()`;
- compara o mês com uma marca d'água por assessoria (tabela do `debt`, com RLS);
- quando o mês mudou, enfileira um `processing_job` por assessoria (`dedup_key` = mês).

Isso cobre assessoria criada depois, falhas e a volta ao mês anterior.

**Logs técnicos:**
- `companyregistry.refresh.step`: passo, mês, duração e contagens;
- `companyregistry.refresh.failed`: passo, código e `SQLState`.

**Métricas:**
- `companyregistry.snapshot.age_days` (gauge, dias desde a referência do mês ativo);
- `companyregistry.refresh.duration{step}`;
- `companyregistry.refresh.failures{step,code}`;
- `companyregistry.download.bytes`;
- `companyregistry.lookup{outcome}`.

**Alarmes** (módulo Terraform `observability`):
- base com mais de 50 dias (estatística `Maximum`; falta de dado conta como alarme);
- falha de passo;
- mês recusado.

Catálogo em [logs-e-metricas.md](../logs-e-metricas.md).

## 10. Sandbox, local e testes

**Fonte fictícia** (decisão 1835; AQ-06). `app.companyregistry.source.provider=fixture` liga um gerador de zips no
layout da Receita, em `companyregistry/infrastructure/provider/fixture`.
- Uma guarda impede subir com o perfil `prod`.
- As linhas vêm da SPI estreita `companyregistry :: spi` (`FixtureCompanies`: CNPJ, situação, natureza, situação
  especial), implementada pelo `sandbox` com os CNPJs fictícios dos devedores PJ. A situação de cada um cobre ativa,
  baixada, inapta, recuperação judicial e MEI.
- Sem implementação (perfil `local`), entram só linhas de ruído.
- Nenhum acesso à internet.

**Testes unitários:**
- leitor: layout, aspas, Latin-1, rejeição, datas, situação especial, pessoa natural, CNPJ alfanumérico, linha
  longa;
- zip: duas entradas, `..`, bomba e CRC;
- descoberta: DOCTYPE e entidade externa, `href` de outro caminho, URL absoluta e `..`; mês futuro (no serviço); o teto
  de 1 MB e o mês `2026-13` ficam dentro da fonte HTTPS, sem teste de unidade;
- prazo total do download com corpo entregue devagar;
- guarda: lista vazia, host fora da lista, 3xx, endereço interno (inclusive NAT64, 6to4 e Teredo) e validação da
  configuração;
- serviço do job (`RegistryRefreshServiceTest`): ativação, mês recusado e não repetido, republicação no meio do mês, GET
  com ETag diferente da listagem,
  três falhas seguidas, staging perdido e prazo;
- plausibilidade;
- despacho do `@Scheduled` para o executor (`CompanyRegistryRefreshJobTest`).

**Testes de integração:**
- `CompanyRegistryIT` (carga e privilégios na mesma classe, para um contexto só):
  - carga completa a partir de zips fictícios gerados no teste;
  - pessoa natural e natureza desconhecida sem os campos;
  - duplicados;
  - staging vazio depois da carga;
  - consulta concorrente durante a carga, que responde sem esperar;
  - `TRUNCATE` que estoura o `lock_timeout` com leitura aberta;
  - escrita do loader na tabela ativa recusada pelo banco (a corrida com a volta ao anterior é testada na F2.3, que traz
    a ação);
  - progresso da faixa gravado na mesma transação dela;
  - `EXPLAIN` da consulta;
  - nenhum CNPJ em log.
- privilégios, no mesmo IT:
  - percorre todo objeto do schema: `app_runtime` só lê a visão e `snapshot`;
  - o loader tem exatamente os grants do §5 em todo o banco, sem `usage` em outro schema, `create` nem os papéis
    `pg_*_server_*`;
  - `COPY` de arquivo do servidor ou de programa é recusado;
  - escrita na ativa é recusada;
  - o `check` de pessoa natural vale;
  - as tabelas não têm `tenant_id`.

**`ArchitectureTest`:**
- só o `debt` usa `companyregistry :: usecases`;
- o módulo só depende de `shared`;
- nenhum `TrustManager` nem `HostnameVerifier` próprio.

## 11. Fatias da F2

1. **F2.1, base de referência** (este documento):
   - migrations V2700+ e papéis;
   - fonte, guarda, S3, leitor, carga, validação, troca e consulta;
   - métricas e alarmes;
   - fixture do sandbox;
   - Terraform: ciclo de vida, IAM, segredo e variável de ambiente.
2. **F2.2, verificação automática no `debt`** (V0321+; F2.2a construída em 05/12/2026, [debt.md](debt.md) §17.1;
   F2.2b com os alertas construída em 07/12/2026, §17.2):
   - `origin`/`source_snapshot` em `company_verification`;
   - consulta sob demanda na ficha ("Consultar a Receita") e na carga (devedor PJ novo, por job; o documento do
     devedor não muda depois do cadastro);
   - requalificação mensal pela marca d'água;
   - precedência (decisão 1772);
   - MEI e empresário individual reconhecidos pela natureza;
   - pendência prioritária, com sugestão recusada lembrada até a situação mudar.
3. **F2.3, uso e operação:**
   - qualificação em lote (`DEBTOR_QUALIFY_BATCH`): adiada para a F3/F4 (decisão 1966); no lugar, a verificação da
     carteira dispara ao registrar a base legal;
   - critério de fila e segmento;
   - indicadores;
   - agregado no portal do credor com piso de 10;
   - tela "Base do CNPJ" da plataforma.
