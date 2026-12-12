# Arquitetura — Gestor de Cobrança

Documento de referência técnica. Toda decisão de código deve ser coerente com ele; divergências exigem um ADR em `docs/arquitetura/adr/`.

## 1. Visão geral

```
                 ┌──────────────── AWS ─────────────────────────────────────────┐
  Navegador ──►  │ ALB (HTTPS, WAF opcional)                                    │
  (Angular SPA)  │   ├─► EC2 (Auto Scaling Group, Linux) ── Spring Boot (Java)  │
  Provedores ──► │   └─► EC2 ...                                                │
  (webhooks)     │          │            │                 │                    │
                 │          ▼            ▼                 ▼                    │
                 │   RDS PostgreSQL     S3 (arquivos)   CloudWatch (logs+métricas)│
                 └──────────────────────────────────────────────────────────────┘
```

* **Backend:** Java 21, Spring Boot 4, monólito modular (Spring Modulith). Um único artefato, implantado em N instâncias EC2 atrás de um ALB. Todas as instâncias são *stateless*; estado vive no PostgreSQL e no S3.
* **Frontend:** Angular (standalone components, signals), empacotado no JAR e servido como estático pelo próprio backend em `/` — ver ADR-0007.
* **Banco:** PostgreSQL 16 (RDS), um schema por módulo, *Row Level Security* por tenant.
* **Arquivos:** S3 (carteiras importadas, evidências, termos de acordo, relatórios exportados), criptografia SSE e chaves por prefixo de tenant.
* **Observabilidade:** três fluxos de log separados (técnico, negócio, acesso) + métricas Micrometer publicadas no CloudWatch.

## 2. Módulos (bounded contexts)

Pacote raiz: `br.com.gestorcobranca`. Cada pacote de primeiro nível é um módulo Spring Modulith.

| Módulo | Escopo funcional | Features |
| --- | --- | --- |
| `shared` | Kernel compartilhado (aberto): tipos de valor, tenancy, segurança base, auditoria, logs, eventos de integração, criptografia, armazenamento de arquivos, jobs, cliente de modelo de linguagem (`shared.ai`, Amazon Bedrock) | transversal |
| `organization` | Tenant (assessoria), unidades, credores, contratos de serviço, carteiras, regras contratuais versionadas | F03 |
| `identity` | Usuários, perfis, permissões, equipes, escopo por credor/carteira, autenticação, MFA, sessões, log de acesso; identidade da pessoa do credor no portal do credor (interface `identity :: creditor`, ADR 0011); marca própria do credor no portal do credor (endereço, cores e logotipo, V0211) | F01, F02 |
| `debt` | Devedor, contatos, contratos de origem, títulos, parcelas, saldos, histórico de titularidade, garantias, partes da obrigação e prescrição | F05 |
| `ingestion` | Lotes de importação (CSV/XLSX/API), validação, erros por linha, reimportação idempotente | F04 |
| `compliance` | Restrições de contato, opt-out, bases legais, solicitações de titulares (LGPD), retenção e descarte | M09 |
| `collection` | Caso de cobrança, elegibilidade, filas, atribuição, interações/tabulação, tarefas e retornos, promessas simples, contestações — ver `docs/tecnico/desenho/collection.md` | F06, F07, F21 |
| `negotiation` | Políticas de cobrança versionadas, motor de cálculo, escada de concessões, perfis de alçada (humanos e assistente), propostas e aprovação, acordos, parcelas, quebra, renegociação, termo — ver `docs/tecnico/desenho/negociacao-e-alcadas.md` | F08, F09, F16 |
| `payment` | Instruções de pagamento (Pix/boleto/link), pagamentos externos e integrados, webhooks, alocação, conciliação, estornos | F10, F14, F15 |
| `settlement` | Regras de comissão da assessoria versionadas por contrato, recebimentos e razão de comissão, demonstrativo/prestação de contas por credor com aprovação segregada, exportação conciliável e repasses — ver `docs/tecnico/desenho/prestacao-de-contas.md` | F17, F22 |
| `communication` | Canais (WhatsApp, e-mail, SMS), templates, conversas com dono do atendimento (assistente, fila ou operador), transferências, mensagens, caixa de entrada — ver `docs/tecnico/desenho/comunicacao.md` | F12 |
| `campaign` | Segmentos, campanhas, réguas, execução, controle de concorrência, testes A/B | F13, F25 |
| `telephony` | Integração CTI/discador: chamadas, clique para ligar, campanhas de discagem (progressiva/preditiva), presença do operador, gravações, resultado vinculado ao caso — ver `docs/tecnico/desenho/telefonia.md` | F20 |
| `portal` | Autonegociação do devedor (acesso seguro, consulta, proposta, formalização) — ver `docs/tecnico/desenho/portal.md` | F19 |
| `scoring` | Score de propensão à recuperação e priorização: features, scorecard e regressão logística versionados, escoragem em lote, monitoramento, recuperado × esperado — ver `docs/tecnico/desenho/scoring.md` | F23 |
| `assistant` | IA de atendimento e negociação: ator próprio (`ASSISTANT`) com perfil de alçada, modos sombra/copiloto/autônomo, guardrails, transferência para humano e Pix da parcela na conversa (pela interface do `payment`, ADR-0009) — ver `docs/tecnico/desenho/assistente.md` | F24 |
| `analytics` | Read models e relatórios (painel operacional, recuperação, conversão, produtividade, confiabilidade, exportação) por views `security_invoker` e snapshots por assessoria — ver `docs/tecnico/desenho/analytics.md` | F11, F18 |
| `incentive` | Métricas operacionais dos negociadores, atribuição de crédito (humano × assistente), planos de comissão versionados, apuração, extrato, contestação e aprovação — ver `docs/tecnico/desenho/remuneracao-variavel.md` | remuneração variável |
| `costing` | Custos operacionais e margem por credor e carteira: cadastros com vigência (faixas de custo de pessoas, faixa de cada usuário, tarifas de canal, câmbio da IA, custos fixos com regra de rateio), apuração diária dos fatos de custo por views `security_invoker` próprias, painel e exportação de margem — ver `docs/tecnico/desenho/margem-por-carteira.md` | margem por carteira |
| `complaint` | Reclamações de canais externos (Procon, consumidor.gov.br, Banco Central/ouvidoria, Reclame Aqui): protocolo, prazo por canal, responsável, resposta, evidências em quarentena, vínculo ao devedor/caso/credor e indicador por credor — ver `docs/tecnico/desenho/conformidade.md` §3 | conformidade (I5) |
| `companyregistry` | Base aberta do CNPJ da Receita Federal: job mensal que baixa, valida e carrega uma tabela global de referência com colunas mínimas (situação cadastral, natureza jurídica), sem tenant e sem rastro de consulta, e responde por CNPJ ao `debt`; tela "Base do CNPJ" da plataforma (liberar, voltar, tentar de novo, por pedido aplicado pelo job) — ver `docs/tecnico/desenho/companyregistry.md` e ADRs 0014 e 0019 | qualificação do devedor PJ (F2) |
| `pendingwork` | "Minhas pendências": agrega o que o usuário da sessão pode fazer agora (aprovações, prazos, filas) a partir das fontes que cada módulo dono implementa (`shared.pendingwork.PendingWorkSource`) — ver `docs/tecnico/desenho/pendencias.md` | pendências |
| `helpdesk` | Chat de suporte com IA para o usuário interno: manual contextual como base de conhecimento, consultas somente leitura como o próprio usuário (permissão, escopo e trilha de acesso), chamado no GitHub com texto mascarado e confirmação; parâmetros da configuração citados no manual (`GET /helpdesk/manual-parameters`, agregados de `shared.manual.ManualParameterSource` que cada módulo dono implementa) — ver `docs/tecnico/desenho/chat-suporte.md` e `ux.md` §8.7 | suporte |
| `publicapi` | API pública de integração dos credores: tokens por credor com escopos, cadeia de segurança própria em `/public-api/**`, endpoints v1 que chamam os casos de uso dos módulos donos, medição de consumo e extrato por ciclo com os preços do contrato do credor, cobrança da plataforma às assessorias pelo consumo de todos os seus tokens (política da plataforma por assessoria, independente), contrato OpenAPI versionado e changelog — ver `docs/tecnico/desenho/api-publica.md` | integração |
| `creditorportal` | API de negócio do portal do credor (`/api/creditor/v1`, ADR 0011): o que a pessoa do credor vê e responde — a prestação de contas (demonstrativos enviados com prazo de resposta, arquivos, aceite com nova verificação do MFA e contestação), as contestações que aguardam o credor (pedido da assessoria, documentos e resposta pela quarentena), o pagamento direto informado, o Início (indicadores do credor e "Aguardando você"), "Minha atividade", a consulta de títulos com a ficha do título (Portal 2, ADR 0017) e a ficha "Devedor" (ADR 0020) —, sempre por métodos próprios do credor nos módulos donos e com DTOs de lista de campos permitidos — ver `docs/tecnico/desenho/portal-credor.md` | integração |
| `creditorrequest` | Pedidos e mensagens da pessoa do credor com a assessoria (ADR 0016): na fase C2, a conversa da contestação — mensagens do credor pelo portal com documentos em quarentena própria, resposta da assessoria com texto e documentos (com o nome reduzido de quem respondeu), retenção por prazo, juntada do documento como evidência pelo analista, "a assessoria responde até" em dias úteis, tetos diários e pendência; no Portal 3 (ADR 0018), as instruções do credor (suspender, retomar, informação, situação do devedor, outro) no título, no devedor, na carteira ou em todo o credor, com protocolo, roteamento por tema, Ciente e a central "Pedidos dos credores" (`/pedidos-dos-credores`) — ver `docs/tecnico/desenho/creditorrequest.md` | portal do credor |
| `legal` | Workflow jurídico: elegibilidade, viabilidade, autorização do credor, medidas extrajudiciais, processos, prazos, audiências, custas, escritórios parceiros — ver `docs/tecnico/desenho/juridico.md` | jurídico |

### 2.1 Grafo de dependências permitido (acíclico)

```
shared ◄── organization ◄── identity
              ▲   ▲
              │   └─ debt ◄── ingestion (→ debt, organization, compliance [retenção, aviso ao credor da anonimização; spi: evidência do pedido de novo arquivo, decisão 1623])
              │       ▲  ▲
              │       │  └── compliance  (→ debt [usecases e spi: titular eliminado não volta, decisão 1600; usecases: retenção após estorno, H07 parte 3], organization, identity [responsável por solicitação de titular])
              │       │        ▲
              ├── collection ──┘  (collection → debt [usecases e spi: contestação citada na correção de valor, decisão 1864], organization, identity, compliance)
              │       ▲
              ├── negotiation        (→ collection, compliance [salvaguarda de oferta], debt, organization, identity)
              │       ▲
              ├── payment            (→ negotiation [usecases e spi, ADR-0010], debt [usecases e reversal-hold: criação da retenção no estorno, só o payment], organization)
              │       ▲
              ├── settlement         (→ payment, negotiation, organization; debt só por `debt :: references`, ADR 0013)
              ├── communication      (→ collection [usecases e spi, ADR-0010], negotiation [só spi: envio do link de leitura do termo], debt, compliance, identity [atribuíveis], organization)
              ├── campaign           (→ communication, collection, negotiation, portal [link de acesso], debt, compliance, organization)
              ├── telephony          (→ collection, compliance, debt, identity [operador habilitável], organization)
              ├── portal             (→ negotiation, payment, communication, collection [contestação do devedor], compliance [prazos de retenção; usecases e spi], debt, organization, identity [só spi: marca do portal do devedor para o portal do credor, decisão 1703])
              ├── complaint          (→ collection, debt, identity, organization)
              ├── scoring            (→ collection, compliance [prazos de retenção; usecases e spi], debt, payment, organization)
              ├── assistant          (→ negotiation, communication, collection, compliance, debt, payment [ADR-0009], organization)
              ├── legal              (→ collection, debt, compliance [feriados], identity, organization; acordos do negotiation e réguas do campaign por evento)
              ├── incentive          (→ identity, organization, compliance [feriados]; fatos por eventos de integração)
              ├── analytics          (→ organization; lê o banco por views próprias; `analytics :: creditor` para o portal do credor)
              ├── costing            (→ organization, identity [validar a pessoa de uma faixa]; lê o uso por views próprias; extratos do incentive por evento)
              ├── pendingwork        (→ só shared; recebe as fontes de pendência dos módulos por injeção)
              ├── companyregistry    (→ só shared; consultado só pelo debt [F2.2]; o sandbox implementa `companyregistry :: spi` [fonte fictícia]; pedido da plataforma avisado ao identity por `shared.events.companyregistry` [ADR 0019])
              │   (o compliance recebe do mesmo jeito as fontes de compartilhamento `shared.privacy.DataSharingSource` de debt, communication, telephony, payment, assistant, legal e publicapi — sem dependência nova)
              ├── helpdesk           (→ identity, organization, debt, collection, negotiation, payment, ingestion, settlement, incentive, pendingwork — só leitura)
              ├── publicapi          (→ organization, debt, ingestion, collection, negotiation, payment — usecases; payment :: spi [nome do token]; registros assíncronos por PortfolioLoaded)
              ├── creditorrequest    (→ collection :: requests [contexto da contestação e juntada; contexto do caso e marca do credor, Portal 3], debt :: requests [contexto do título, Portal 3], organization :: usecases [só a carteira], compliance :: usecases [feriados e prazo de retenção], compliance :: spi [padrão da retenção], identity :: usecases [só nomes de usuários internos]; o collection e o debt nunca o conhecem: reações por DisputeStatusChanged, DisputeCreditorRequested, DebtorAnonymized, TitleStatusChanged e CaseCreditorHoldChanged; ADR 0016 e 0018)
              └── creditorportal     (→ identity, settlement, collection, payment, analytics, creditorrequest, debt, negotiation e legal — só as interfaces `creditor` [<modulo> :: creditor]: nova verificação do MFA, "Minha atividade", métodos da pessoa do credor e os indicadores do próprio credor; nunca as portas da assessoria)
```

Todo módulo pode depender de `shared`. A dependência é declarada em `package-info.java` com `@ApplicationModule(allowedDependencies = …)` e verificada por teste (`ModularityTest`).

**Portas declaradas pelo dono da regra** (`<modulo> :: spi`, ADR-0010): quando um módulo precisa, *de forma síncrona*, de um dado que só um módulo acima dele no grafo tem, ele declara a porta em `application.port.spi` (`@NamedInterface("spi")`) e esse módulo — que já depende dele — a implementa. Exemplo: `negotiation.application.port.spi.PaymentReviewHolds`, implementada pelo payment, para suspender a quebra do acordo enquanto há pagamento em revisão; `collection.application.port.spi.DisputeDebtorMessenger`, implementada pelo communication, para a resposta da contestação ao devedor (mensagem transacional). `negotiation.application.port.spi.TermReadingMessenger`, implementada pelo communication, para o envio do link de leitura do termo do acordo ao devedor pelo atendente (mensagem transacional, 09/12/2026). `payment.application.port.spi.IntegrationTokenLabels`, implementada pelo publicapi, para o nome do token de integração que registrou o pagamento (H07). `compliance.application.port.spi.RetentionDefaults`, implementada pelo portal e pelo scoring, para o prazo padrão do sistema das categorias de retenção que eles descartam (exibido na tela de Retenção e usado enquanto a assessoria não configura). `compliance.application.port.spi.NewFileRequests`, implementada pelo ingestion, para a evidência do pedido de novo arquivo no aviso da eliminação ao credor (decisão 1623). `identity.application.port.spi.DebtorPortalBrands`, implementada pelo portal, para "Usar a marca do portal do devedor" na marca própria do portal do credor (decisão 1703). `organization.application.port.spi.TenantUsage`, implementada pelo identity (que já depende do organization), para saber se a assessoria já teve uso antes de a plataforma trocar o identificador de acesso (decisão 1800).

**Portas da pessoa do credor** (`<modulo> :: creditor`, ADR 0011, decisão 1413): o que o portal do credor lê ou faz num módulo dono fica em `application.port.in.creditor` (`@NamedInterface("creditor")`), com métodos que exigem o ator `CREDITOR` e uma permissão `CREDITOR_*`. Só o `creditorportal` declara essas interfaces (a carga do sandbox age como credor pela API HTTP do portal, decisão 1566); ele nunca depende das portas `usecases` da assessoria. Exemplos: `identity :: creditor` (autenticação e nova verificação do MFA), `settlement :: creditor` (prestação de contas), `collection :: creditor` (contestações que aguardam o credor), `payment :: creditor` (pagamento direto informado), `creditorrequest :: creditor` (mensagens da contestação, fase C2), `debt :: creditor` e `negotiation :: creditor` (consulta de títulos, Portal 2, ADR 0017), `legal :: creditor` (fases do jurídico na ficha "Devedor", ADR 0020),
`debt :: creditor` (`CreditorTitleCommands`) e `collection :: creditor` (`CreditorCaseCommands`) com os **comandos** da
suspensão na hora (Portal 3, ADR 0018: o dono consome o comprovante do MFA e audita; o `suspend` genérico recusa o ator
do credor, `ArchitectureTest.onlyTheCreditorCommandSuspendsAtTheCreditorRequest`), `creditorrequest :: creditor`
também com as instruções e a reserva/registro da ação imediata,
`analytics :: creditor` (indicadores do Início, só do credor do ator, sem as consultas da assessoria) e, no
`identity :: creditor`, `CreditorActivityQueries` ("Minha atividade"). Fora do dono, só o `creditorportal`
depende de `application.port.in.creditor` (`ArchitectureTest.creditorPortsAreUsedOnlyByTheCreditorPortalAndTheirOwners`),
e nenhum endpoint do portal recebe o credor do cliente (`creditorPortalEndpointsNeverTakeACreditorId`). A alocação de pagamentos lê acordos por `negotiation :: allocation`, declarada só pelo payment (decisão 1435). O negotiation lê o documento completo do devedor para o termo do acordo (quando o modelo do credor pede) por `debt :: terms` (`AgreementTermDocuments`, declarada só por ele: `ArchitectureTest.onlyNegotiationReadsAgreementTermDocuments`), que registra o acesso ao dado sensível. O settlement lê só a referência de exibição dos títulos por `debt :: references` (`TitleDisplayReferences`), declarada só por ele, para o arquivo de baixas e a ficha do demonstrativo do portal do credor (ADR 0013; a exclusividade é garantida pela regra `ArchitectureTest.onlySettlementReadsTitleDisplayReferences`, porque `debt :: usecases` se propaga aos subpacotes de `port.in`); a conciliação do pagamento chega ao settlement pelo evento `PaymentReconciled` (`shared.events.payment`, 02/12/2026). As mensagens do credor leem o contexto da contestação por `collection :: requests` (`DisputeRequestContexts`), declarada só pelo `creditorrequest` (ADR 0016; regra `ArchitectureTest.onlyCreditorRequestUsesDisputeRequestContexts`); o `creditorrequest` nunca serve a API do credor (`creditorRequestNeverServesTheCreditorApi`) e nenhum caminho de IA depende dele (`aiPathsNeverDependOnCreditorRequests`). No Portal 3 (ADR 0018), o `creditorrequest` lê o título por `debt :: requests` (`TitleRequestContexts`, declarada só por ele: `ArchitectureTest.onlyCreditorRequestUsesTitleRequestContexts`) e o caso por `collection :: requests` (`CaseRequestContexts`).

**Reações no sentido contrário ao grafo** (ex.: `collection` precisa saber que um pagamento foi confirmado) acontecem **somente** por *eventos de integração* definidos em `shared.events` (linguagem publicada). Nunca se cria dependência cíclica para isso.

### 2.2 Interface pública de um módulo

Outro módulo só pode usar:

* `<modulo>.application.port.in` — casos de uso (interfaces) e seus DTOs de entrada/saída (records). Marcado com `@NamedInterface("usecases")`.
* `<modulo>.application.port.spi` — portas que o módulo declara para outro implementar (ADR-0010). Marcado com `@NamedInterface("spi")`; só para módulos que já podem depender dele.
* Nada mais. Entidades, repositórios e controladores são internos.

## 3. Camadas dentro de um módulo (arquitetura hexagonal)

```
br.com.gestorcobranca.<modulo>
├── package-info.java                 @ApplicationModule(...)
├── domain/                           regras de negócio puras
│   ├── model/                        agregados, entidades, value objects, enums de estado
│   ├── service/                      serviços de domínio (cálculos, políticas)
│   └── repository/                   interfaces de repositório (portas de saída do domínio)
├── application/                      orquestração de casos de uso, transações, autorização
│   ├── port/in/                      interfaces de casos de uso + commands/queries/results (PÚBLICO)
│   ├── port/out/                     portas para infraestrutura externa (provedores, storage…)
│   ├── port/spi/                     portas que outro módulo implementa (opcional, ADR-0010)
│   ├── service/                      implementações dos casos de uso (@Service, @Transactional)
│   └── listener/                     consumidores de eventos de integração
├── infrastructure/                   adaptadores de saída
│   ├── persistence/                  Spring Data JPA, implementações dos repositórios do domínio
│   ├── provider/                     clientes de provedores externos (HTTP)
│   └── config/                       @Configuration e @ConfigurationProperties do módulo
└── web/                              adaptador de entrada HTTP
    ├── <Recurso>Controller.java
    └── dto/                          requests/responses da API REST (records) + mappers
```

Regras (verificadas por ArchUnit em `ArchitectureTest`):

1. `domain` não depende de `application`, `infrastructure`, `web`, nem de Spring Web/Spring Data. Anotações JPA (`jakarta.persistence`) são permitidas no modelo — ver ADR-0003.
2. `application` não depende de `infrastructure` nem de `web`.
3. `web` só chama `application.port.in`; nunca repositórios.
4. Controllers não contêm regra de negócio; services não conhecem HTTP.
5. Nenhuma classe fora de `infrastructure.persistence` estende `JpaRepository`.

## 4. Multi-tenancy e isolamento de dados (F02)

Defesa em profundidade, em três níveis:

1. **Aplicação:** `TenantContext` é preenchido a partir do JWT autenticado; todo agregado tenant-scoped estende `TenantScopedEntity` e recebe `tenant_id` automaticamente na criação.
2. **Banco (RLS):** toda tabela de tenant tem `tenant_id uuid not null` e política `tenant_isolation` com `FORCE ROW LEVEL SECURITY`. O `TenantAwareJpaTransactionManager` executa `set_config('app.tenant_id', …, true)` no início de cada transação. Sem tenant definido, nenhuma linha é visível. A aplicação conecta com o papel `app_runtime` (não-dono das tabelas); migrations rodam com `app_owner`.
3. **Escopo por credor/carteira:** usuários possuem escopo de credores (ou "todos"). `AccessScope` filtra consultas e valida comandos; violações geram `AccessDeniedException` e um evento no log de acesso.

Jobs sem usuário (agendados, consumidores de eventos) executam via `TenantExecution.inTenant(tenantId, …)`, iterando tenants explicitamente. Não existe "modo bypass" de RLS na aplicação.

## 5. Consistência e confiabilidade

* **Dinheiro:** `Money` (BigDecimal, escala 2, `RoundingMode.HALF_EVEN`, BRL). Nunca `double`.
* **Concorrência:** `@Version` (lock otimista) em todos os agregados; lock pessimista (`SELECT … FOR UPDATE`) apenas em operações financeiras de alocação/baixa.
* **Idempotência:** comandos externos (webhooks, importação, API pública) carregam chave de idempotência persistida (`shared.idempotency_key` / `payment.webhook_event` com `unique`).
* **Eventos:** publicação transacional via Spring Modulith (*event publication registry* em JPA). Consumidores são idempotentes (`shared.consumed_event`). Publicações incompletas são reprocessadas por job com ShedLock.
* **Jobs distribuídos:** `@Scheduled` + ShedLock (tabela `shared.shedlock`) para execução única entre instâncias; filas de trabalho com `FOR UPDATE SKIP LOCKED` (`shared.processing_job`).
* **Integrações:** `RestClient` com timeouts explícitos e `@Retryable` (Spring Framework 7) apenas para falhas transitórias; erros permanentes vão para análise.
* **Histórico:** nada financeiro é apagado; estornos e correções são eventos compensatórios. Auditoria é *append-only* com encadeamento de hash.

## 6. Segurança

Ver `docs/tecnico/seguranca.md`. Resumo: Spring Security com JWT RS256 de curta duração (10 min), refresh token opaco rotativo com detecção de reuso, MFA TOTP, bloqueio progressivo, política de senha (Argon2id), autorização por permissão (`@PreAuthorize("hasAuthority('…')")`) + escopo por credor, criptografia de campos sensíveis (AES-256-GCM) com *blind index* para busca, mascaramento em logs e respostas, cabeçalhos de segurança, CORS restrito, rate limiting por IP/usuário em endpoints sensíveis.

## 7. Logs e métricas

Ver `docs/tecnico/logs-e-metricas.md`. Três fluxos independentes:

| Fluxo | Logger | Destino | Finalidade |
| --- | --- | --- | --- |
| Técnico | todos os loggers de classe | `technical.log` → CloudWatch `/gestor-cobranca/<env>/technical` | manutenção, diagnóstico, desempenho |
| Negócio | `BUSINESS` via `BusinessEventLogger` | `business.log` → `/…/business` + tabela `shared.business_event` | inteligência operacional e tomada de decisão |
| Acesso/segurança | `ACCESS` via `AccessLogger` | `access.log` → `/…/access` + tabela `shared.access_log` | rastreabilidade de acesso e investigação |

Métricas (Micrometer → CloudWatch, namespace `GestorCobranca`): latência por endpoint, taxa de erro, pool de conexões, filas de jobs, eventos pendentes, integrações (sucesso/falha/latência por provedor), além de métricas de negócio agregadas.

## 8. Migrations e banco

* Flyway, um schema por módulo. Faixas de versão por módulo para evitar colisão:

| Faixa | Módulo |
| --- | --- |
| V0001–V0099 | shared |
| V0100–V0199 | organization |
| V0200–V0299 | identity |
| V0300–V0399 | debt |
| V0400–V0499 | ingestion |
| V0500–V0599 | compliance |
| V0600–V0699 | collection |
| V0700–V0799 | negotiation |
| V0800–V0899 | payment |
| V0900–V0999 | settlement |
| V1000–V1099 | communication |
| V1100–V1199 | campaign |
| V1200–V1299 | telephony |
| V1300–V1399 | portal |
| V1400–V1499 | scoring |
| V1500–V1599 | assistant |
| V1600–V1699 | analytics |
| V1700–V1799 | legal |
| V1800–V1899 | incentive |
| V1900–V1999 | pendingwork |
| V2000–V2099 | helpdesk |
| V2100–V2199 | publicapi |
| V2200–V2299 | sandbox (reservada, sem uso — decisão 630) |
| V2300–V2399 | ingestion — importação PDF inteligente |
| V2400–V2499 | complaint — reclamações de canais externos |
| V2500–V2599 | costing — custos operacionais e margem por credor e carteira (contrato de leitura em `R__costing_contract.sql`) |
| V2600–V2699 | creditorportal — API de negócio do portal do credor (ADR 0011). Primeira tabela própria na V2600: `usage_quota`, a cota diária por pessoa do credor (Portal 2, ADR 0017). V2601: `creditor_usage_quota`, a cota diária por credor (ficha "Devedor", ADR 0020). A identidade do credor continua no `identity` (V0210+), o termo do aceite e o prazo do demonstrativo no `settlement` (V0901–V0902) e os indicadores do credor nos snapshots do `analytics` (V1601) |
| V2700–V2799 | companyregistry — base aberta do CNPJ (ADR 0014; tabelas globais sem tenant, papel `app_reference_loader`) |
| V2800–V2899 | creditorrequest — conversas, mensagens e documentos do credor com a assessoria (ADR 0016; V2800 na fase C2; V2801 e V2802 nas instruções do Portal 3, ADR 0018; V2803 na revisão das 1892/1893, índices dos tetos da assessoria e da retenção, ADR 0022) |

Como as faixas são por módulo, uma migration nova de faixa baixa pode chegar depois de versões maiores já aplicadas; o Flyway roda com `out-of-order: true` (a validação de checksum continua ativa) — ver `MigrationOrderIT`.

* Nome: `V0301__debt_create_debtor.sql`. Arquivos em `backend/src/main/resources/db/migration/<modulo>/`.
* Exceção: o contrato de leitura do `analytics` é a migration repetível `analytics/R__analytics_contract.sql` (views sobre tabelas de vários módulos, executada após todas as versionadas). Migration de outro módulo que altere coluna usada por ela deve remover a view afetada e o mesmo pull request ajusta o arquivo.
* Toda tabela de tenant: `tenant_id`, RLS habilitado e forçado, política `tenant_isolation`, `GRANT` para `app_runtime`. Use a função auxiliar `shared.enable_tenant_rls('<schema>.<tabela>')` criada em `V0002`.
* Chaves estrangeiras entre schemas são permitidas apenas na direção do grafo de dependências.

## 9. Estrutura do repositório

```
gestor-cobranca/
├── backend/        Spring Boot (Maven)
├── frontend/       Angular
├── infra/
│   ├── terraform/  VPC, ALB, ASG/EC2, RDS, S3, CloudWatch, IAM
│   └── docker/     Docker Compose para ambiente local
├── scripts/        build, deploy e bootstrap de instância
└── docs/           arquitetura, convenções, ADRs, segurança, logs
```
