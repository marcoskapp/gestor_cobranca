# Desenho — conformidade da operação (vulnerabilidade, contestação do portal e reclamações)

Frente G da revisão de produto de novembro/2026 ([README](../../negocio/revisao-produto-2026-11/README.md) §3.2 I5, I6,
I14; §6 D10; §7 Onda 5). Três entregas:

1. **Marcador de vulnerabilidade e superendividamento** no devedor (compliance) — D10 adotada: entra na versão inicial.
2. **Contestação aberta pelo portal → contestação no collection** (portal + collection).
3. **Gestão de reclamações** (módulo novo `complaint`) — "logo após", nesta mesma rodada.

Base legal e de produto: CDC art. 4º I (vulnerabilidade), 39 IV (hipervulnerável), 42 (cobrança sem constrangimento),
54-A e 104-A (Lei 14.181/2021 — superendividamento, mínimo existencial e repactuação); LGPD art. 6º III
(minimização), 7º, 11 (dado sensível) e 18; Procon, consumidor.gov.br e Banco Central (RDR/ouvidoria).

## 1. Marcador de vulnerabilidade (compliance)

### 1.1 Modelo

`compliance.vulnerability_marker` (`VulnerabilityMarker`) — um por devedor e categoria ativa (índice único parcial):

| Campo | Regra |
| --- | --- |
| `category` | `SUPER_INDEBTED`, `ELDERLY`, `HEALTH` (dado sensível), `LOW_LITERACY`, `OTHER` |
| `legal_basis` | `LEGAL_OBLIGATION`, `REGULAR_EXERCISE_OF_RIGHTS`, `CONSENT`, `LEGITIMATE_INTEREST` — legítimo interesse **não** vale para `HEALTH` (art. 11; `check` no banco e regra no domínio) |
| `source` | `DEBTOR_DECLARATION`, `OPERATOR_OBSERVATION`, `CREDITOR`, `COURT`, `ASSISTANT_SUGGESTION` (só ao confirmar a sugestão) |
| `payment_capacity` | opcional e só para `SUPER_INDEBTED`: parcela mensal que o devedor pode comprometer preservando o mínimo existencial (declaração ou plano de repactuação). **Não é renda** e o sistema não calcula o mínimo existencial |
| `status` | `ACTIVE` → `RETIRED` (motivo em código: `SITUATION_ENDED`, `REGISTERED_BY_MISTAKE`); por `CONSENT_REVOKED` ou `DATA_SUBJECT_REQUEST` o marcador é **apagado** (auditoria `vulnerability.erased`, categoria mascarada) |

**Sem texto livre** em nenhum campo (decisão 1046). O marcador vale para todos os credores do devedor (condição da
pessoa). Na anonimização do devedor (`DebtorAnonymized`), marcadores e sugestões são apagados
(`compliance.vulnerability-anonymized`).

`compliance.vulnerability_suggestion` (`VulnerabilitySuggestion`): sugestão do assistente — devedor, credor da conversa
(escopo), origem `ASSISTANT` e referência opaca (`assistant_conversation` + id). Uma pendente por devedor; com marcador
ativo, a detecção é ignorada. Nunca vira marcador sozinha.

`compliance.vulnerability_settings` (`VulnerabilitySettings`, uma linha por assessoria; ausente = tudo desligado):
`offer_guard_enabled` e `automated_offers_blocked` (§1.4).

### 1.2 Permissões, escopo e minimização

| Permissão | Perfis padrão | O que libera |
| --- | --- | --- |
| `VULNERABILITY_REGISTER` | Operador (e todos que herdam), Compliance | registrar o marcador, ver o histórico (sem categoria), confirmar ou dispensar sugestões |
| `VULNERABILITY_MANAGE` | Supervisor, Gestor, Compliance, Administrador | o anterior, mais retirar, alterar a capacidade, listar todos os marcadores e configurar os efeitos (lista e configuração exigem acesso a todos os credores) |
| `VULNERABILITY_SENSITIVE_VIEW` | Gestor, Compliance, Administrador | ver a **categoria** do marcador (inclui saúde, dado sensível); exibir saúde registra `SENSITIVE_DATA_VIEWED` com os devedores exibidos |

- O selo (`GET /api/v1/compliance/vulnerability/debtors/{id}`) é de quem vê o devedor (`DEBTOR_VIEW`/`CASE_VIEW`). Sem
  `VULNERABILITY_SENSITIVE_VIEW`, devolve só "há atenção especial" e a capacidade de pagamento, **sem nenhuma categoria**
  (`categories` vazio; `MarkerView.category` e `sensitive` nulos); o filtro por categoria na lista também exige a
  permissão (decisão 1061 [revisar]). O supervisor retira e configura, mas não vê a categoria.
- Escopo: o devedor precisa estar visível ao ator (credores do ator, via `DebtorUseCases#get`); a lista de todos os
  marcadores e a configuração exigem acesso a todos os credores (403 com `SCOPE_DENIED`); sugestões só do credor no
  escopo, e sugestão sem credor de origem só para quem tem todos os credores.
- Auditoria (`vulnerability.registered`, `.retired`, `.erased`, `.capacity_changed`, `.suggested`,
  `.suggestion_confirmed`, `.suggestion_dismissed`, `.settings_changed`, `.anonymized`) com a categoria sensível
  **mascarada** (`SENSITIVE`) — a trilha é lida por mais perfis que o marcador. Eventos de negócio e métricas **sem
  devedor e sem categoria** ([logs-e-metricas.md](../logs-e-metricas.md) §3.1a).

### 1.3 Efeitos na operação

- **Selo** `app-vulnerability-badge` (`features/compliance/vulnerability/`) no cabeçalho da ficha do devedor e da ficha
  do caso na estação; abre o detalhe para registrar, confirmar a sugestão ou (quem gerencia) retirar.
- **Roteamento:** `VulnerabilityMarkerChanged` (`shared.events.compliance`, só `debtorId` e `vulnerable`) → o collection
  (`collection.vulnerability-marker`) **relê o estado no compliance sob o lock do devedor** (o booleano do evento não é
  a fonte: eventos podem chegar fora de ordem), guarda `collection_case.vulnerable` e refaz a fila dos casos ativos do
  devedor. No reprocessamento da carteira, o estado é consultado em lote (`VulnerabilityQueries#vulnerableAmong`).
  A fila ganha o critério **"Só devedores com marcador de vulnerabilidade"** (`queue.vulnerable_only`); com prioridade
  menor que as demais, os casos marcados caem nela (fila própria / operador sênior pela equipe da fila). Caso aberto
  depois do marcador já nasce com o indicador (`VulnerabilityQueries#isVulnerable`).
- **Sugestão do assistente:** na transferência por `VULNERABILITY` (`AssistantChannel`), o assistente chama
  `VulnerabilityUseCases#suggest` como sistema, em transação própria (falha não impede a transferência; conflito de
  índice ou regra conta `assistant.vulnerability_suggestions{outcome=rejected}`, falha inesperada `outcome=error` com log
  de erro). Aparece em
  "Minhas pendências" (`compliance.vulnerability_suggestions`) e na tela Compliance → Vulnerabilidade.

### 1.4 Salvaguarda de oferta (configurável, padrão desligado — decisão 1048 [revisar])

Aplicada no `NegotiationGuard` (validação única de todas as ofertas — tela, API, portal, assistente) pela porta
`VulnerabilityQueries#checkOffer`, só quando `offerSafeguardActive` (assessoria ligou e o devedor tem marcador ativo):

| Configuração | Regra | Violação (`POLICY`, nunca concedida) |
| --- | --- | --- |
| `offer_guard_enabled` | maior desembolso mensal da condição (entrada ou parcela; à vista = total) ≤ menor capacidade de pagamento declarada entre os marcadores ativos; sem capacidade declarada, não se aplica | `vulnerability.payment_capacity_exceeded` |
| `automated_offers_blocked` | ator `DEBTOR` (portal), `ASSISTANT` ou `INTEGRATION` (API pública) não negocia com devedor marcado (decisão 1062 [revisar]) | `vulnerability.automated_channel_blocked` |

O sistema não fixa percentual de renda nem valor de mínimo existencial (o Decreto 11.150/2022 e suas alterações, o
plano de repactuação e a política do credor definem); a assessoria registra a capacidade declarada.

### 1.5 Categoria por tipo de pessoa e regime da carteira (cobrança B2B §8)

`VulnerabilityApplicability` (domínio puro) decide quais categorias podem ser **registradas** para o devedor:

| Devedor | Categorias | Recusa (422) |
| --- | --- | --- |
| Empresa (CNPJ) | só `OTHER` — superendividamento, idade, saúde e instrução são condições de pessoa natural | `vulnerability.not_applicable_to_company` |
| Pessoa física com alguma carteira de consumo (ou sem carteira) | todas | — |
| Pessoa física só com carteiras empresariais | todas menos `SUPER_INDEBTED` (instituto do CDC, Lei 14.181/2021) | `vulnerability.not_applicable_to_business_portfolio` |

- As carteiras do devedor vêm de `DebtTitleUseCases#portfolioIdsOfDebtor` e o regime de
  `PortfolioUseCases#consumerProtectionApplies`, **sem filtro de escopo**: a proteção do consumidor não pode depender de
  quem pergunta (o devedor pode ter títulos de consumo num credor fora do escopo do ator). A resposta é só um booleano.
  Carteira desconhecida ou lista vazia contam como consumo (proteção nunca retirada por inferência).
- Vale para o registro manual e para a confirmação da sugestão do assistente. Marcadores já registrados não são
  retirados pela regra; o regime não retira os demais marcadores de pessoa física.
- O selo devolve `availableCategories` (vazio para quem não registra); o diálogo oferece só essas e explica o porquê
  (empresa ou carteira empresarial).
- Teste: `PortfolioRegimeIT` (superendividamento recusado em carteira empresarial e aceito com uma carteira de consumo
  em outro credor; idade continua; empresa só "Outra situação").

## 2. Contestação aberta no portal → contestação no collection (I14)

- No portal, o pedido `DISPUTE` traz o motivo (`NOT_RECOGNIZED`, `ALREADY_PAID`, `WRONG_AMOUNT`, `OTHER`) e, se o
  devedor tiver mais de uma dívida no portal, a carteira. O pedido continua indo para a fila humana
  (`portal.service_request_dispatch`).
- Na mesma transação do pedido, uma linha `portal.service_request_dispute` (`PENDING`) e o job
  `portal.dispute_intake`, que chama **`DisputeIntakeUseCases#openFromPortal`** (interface pública do collection; o
  portal passa a depender de `collection :: usecases`, sem ciclo). Linha própria para o resultado: os dois jobs não
  concorrem pela linha do pedido.
- O collection abre, como sistema, uma contestação por caso ativo do devedor nas carteiras do pedido (a escolhida ou as
  habilitadas no portal), pela mesma abertura da manual (`DisputeService#openFor`): origem `DEBTOR`, bloqueante,
  títulos em cobrança do caso, prazos pela hierarquia de prazos **contados do instante do pedido no portal**
  (`opened_at` = criação do pedido), descrição com o protocolo do pedido — **o relato do devedor não é copiado**: fica
  no pedido do portal, aberto com a permissão e o log de acesso de lá (`PortalDisputeCommand.withNote` só avisa que há
  relato; decisão 1063), distribuição,
  auditoria (`meta.originReference`), `dispute.opened` com `trigger=portal` e `DisputeStatusChanged`.
- **Idempotente:** `collection.dispute.origin_reference = portal_request:<id>` com índice único por caso; repetir não
  duplica. Caso que já tem contestação em aberto não ganha outra (`ALREADY_OPEN`); sem caso ativo (`NO_CASE`) ou sem
  títulos em cobrança (`NO_TITLES`), o atendente trata pela fila humana.
- Resultado no pedido (`OPENED`, `ALREADY_OPEN`, `NO_CASE`, `NO_TITLES`), visível ao devedor ("Contestação
  registrada: a cobrança fica suspensa até a resposta") e na lista de pedidos do portal. Evento
  `portal.dispute_registered`; métricas `portal.dispute_intake{outcome}` e `collection.disputes.portal_intake{outcome}`.

## 3. Reclamações (módulo `complaint`)

### 3.1 Onde ficou e por quê

Módulo novo `br.com.gestorcobranca.complaint` (schema `complaint`, faixa de migrations **V2400–V2499**), dependências
`organization`, `identity`, `debt` e `collection` (`usecases`). Não ficou no compliance porque a reclamação se vincula
ao **caso** de cobrança e o compliance é dependência do collection (não pode depender dele de volta); nem no collection,
porque o ciclo (canal externo, protocolo, prazo do órgão, resposta ao órgão) é de ouvidoria/compliance, não da
operação, e o collection já é o maior módulo. A tela fica em Compliance → Reclamações (decisão 1050 [revisar]).

### 3.2 Modelo e ciclo

`complaint.complaint`: credor (obrigatório — escopo), devedor e caso (opcionais; o caso precisa ser do credor e do
devedor), canal (`PROCON`, `CONSUMIDOR_GOV`, `BACEN`, `CREDITOR_OMBUDSMAN`, `RECLAME_AQUI`, `OTHER`), protocolo
externo (único por canal), assunto (`ABUSIVE_COLLECTION`, `CONTACT_FREQUENCY`, `THIRD_PARTY_CONTACT`,
`DEBT_NOT_RECOGNIZED`, `WRONG_AMOUNT`, `AGREEMENT_OR_PAYMENT`, `CREDIT_BUREAU`, `DATA_PRIVACY`, `OTHER`), resumo
(criptografado), recebimento, prazo e origem do prazo, data de aviso ("perto do prazo"), responsável, resposta
(criptografada), quando e por quem, `answered_on_time`, resultado e encerramento.

Situações: `RECEIVED → IN_PROGRESS → ANSWERED → CLOSED` (responder também direto de `RECEIVED`; encerrar exige a
resposta). Resultados: `RESOLVED`, `NOT_ACCEPTED`, `UNFOUNDED`, `CLOSED_BY_CHANNEL`.

**Prazo** (`ComplaintDeadlines`): o informado pelo canal no registro prevalece; senão a regra do canal
(`complaint.complaint_deadline_rule`: dias corridos e aviso, por assessoria); senão o padrão de 10 dias corridos com
aviso de 3 (decisão 1051 [revisar] — não é prazo legal; cada órgão informa o seu). Mudança de prazo (prorrogação) exige
motivo e é auditada. "No prazo" = resposta até o fim do dia do prazo no fuso de negócio.

**Evidências** (`complaint.complaint_evidence`): PDF, PNG ou JPEG conferidos pelo conteúdo, até 10 MB e 20 por
reclamação; gravadas na quarentena e liberadas pelo job `complaint.evidence_scan` (mesmo pipeline dos documentos do
credor nas contestações: `MalwareScanner`, `MALWARE_DETECTED`, nunca liberada sem veredito; com a verificação desligada,
`NOT_SCANNED`).

### 3.3 Permissões e segurança

| Permissão | Perfis padrão | O que libera |
| --- | --- | --- |
| `COMPLAINT_REGISTER` | Operador (e herdeiros), Compliance | registrar, consultar a fila e o detalhe, corrigir vínculo e assunto, anexar evidências |
| `COMPLAINT_MANAGE` | Supervisor, Gestor, Compliance, Administrador | o anterior, mais assumir/atribuir, começar, responder, encerrar, mudar prazo, regras por canal (exige acesso a todos os credores) e indicador |

Escopo por credor em tudo (RLS por tenant + `AccessScope`); registrar para credor fora do escopo é 403; protocolo já
existente responde 409 com mensagem neutra (não revela a reclamação de outro credor). A fila não traz resumo nem
resposta (minimização); o detalhe traz e registra `SENSITIVE_DATA_VIEWED`. Auditoria `complaint.*`. O devedor
vinculado não pode ser desvinculado (`complaint.debtor_unlink_not_allowed`: sairia do alcance da anonimização). Na
anonimização do devedor, resumo, resposta e protocolo são substituídos e os **arquivos das evidências apagados**
(registro `REMOVED`, sem chave); ficam canal, assunto, datas e resultado para os indicadores.

### 3.4 Fila, pendências e indicador

- Fila `/compliance/reclamacoes` com prazo em destaque (vencida, perto do prazo), filtros por credor, situação, canal,
  responsável, prazo e protocolo.
- "Minhas pendências" (`ComplaintPendingWork`, para `COMPLAINT_MANAGE`): `complaint.mine_due` (do responsável) e
  `complaint.unassigned_due` (sem responsável), perto do prazo ou vencidas.
- Job `complaint.overdue` (a cada 30 min, ShedLock): aviso único de prazo vencido (`complaint.overdue`, WARN técnico,
  métrica para alarme).
- Indicador por credor (`GET /api/v1/complaints/indicators/by-creditor`, [indicadores.md](../../negocio/indicadores.md) §9).

### 3.5 API (`/api/v1/complaints`)

`GET /` (fila), `POST /` (registrar), `GET /{id}` (detalhe), `PUT /{id}` (vínculo e assunto), `PUT /{id}/due-date`,
`POST /{id}/assign`, `GET /{id}/assignee-options`, `POST /{id}/start`, `POST /{id}/answer`, `POST /{id}/close`,
`GET|POST /{id}/evidences`, `GET /{id}/evidences/{evidenceId}`, `GET /deadline-rules`, `PUT /deadline-rules/{canal}`,
`GET /indicators/by-creditor`.

## 4. Migrations

| Versão | Módulo | Conteúdo |
| --- | --- | --- |
| `V0503__compliance_vulnerability_marker` | compliance | marcador, sugestão e configuração (RLS, `check`) |
| `V0609__collection_vulnerability_and_portal_dispute` | collection | `collection_case.vulnerable`, `queue.vulnerable_only`, `dispute.origin_reference` (+ índice único por caso) |
| `V1304__portal_dispute_intake` | portal | `service_request.dispute_type` e `portal.service_request_dispute` |
| `V2400__complaint_tables` | complaint (faixa nova) | reclamações, evidências e regras de prazo por canal |
| `V0508__compliance_data_processor` | compliance | cadastro de operadores e suboperadores (§8.2) |
| `V0507__compliance_retention_policy_days` | compliance | retenção por assessoria: categorias do portal e do scoring, `retention_days` (§7) |
| `V0517__compliance_retention_creditor_requests` | compliance | categoria `CREDITOR_REQUESTS` nos `check` da política (sem execução no compliance: quem apaga é o módulo dono; ADR 0022) (§7) |

## 5. Pendências e fora do escopo

- **Retenção dos marcadores retirados e prova do consentimento** (decisão 1064 [revisar], para o responsável e o
  encarregado): por quanto tempo guardar o histórico de marcadores retirados por `SITUATION_ENDED`/
  `REGISTERED_BY_MISTAKE` (hoje ficam até a anonimização do devedor) e como provar o consentimento quando a base é
  `CONSENT` (vínculo com o registro de bases legais / `legal-bases`). Não implementado.
- **Retenção das reclamações sem devedor vinculado** (decisão 1065 [revisar]): não entram na anonimização de nenhum
  titular; prazo de guarda e descarte a definir com o encarregado (política de retenção nova `COMPLAINTS`).

- **Integração automática com consumidor.gov.br, Procon (ProConsumidor) ou RDR do Bacen:** provedor externo → issue
  sugerida, não código. Hoje o registro é manual, com protocolo e prazo do canal.
- **Registro da audiência de repactuação (CDC art. 104-A):** data, juízo/Procon, proposta e resultado ligados ao
  marcador de superendividamento — pendência documentada (pede desenho com o jurídico: o módulo `legal` tem
  audiências; avaliar reaproveitar).
- **Detecção de vulnerabilidade fora do assistente** (IA9: caixa de entrada, transcrições) — depende da decisão 371.
- **Reclamação aberta a partir do caso ou da ficha do devedor:** o diálogo `ComplaintFormDialog` aceita credor,
  devedor e caso pré-preenchidos; o botão nas fichas fica para a integração das frentes D/E.

## 6. Responsável por solicitação de titular (LGPD art. 18, compliance)

Regra única (`DataSubjectRequestAssignees.isEligible`), usada pela lista da tela e pela gravação: **usuário ativo, com
`DATA_SUBJECT_REQUEST_MANAGE` e acesso a todos os credores** — o mesmo alcance que os comandos da solicitação exigem de
quem atua (`loadForCommand` → `requireAllCreditors`), porque o atendimento alcança todos os dados do titular na
assessoria.

- Lista: `GET /api/v1/compliance/data-subject-requests/assignable-users?q=&ids=&page=&size=`
  (`DATA_SUBJECT_REQUEST_MANAGE` + todos os credores, sem `USER_VIEW`) devolve só id e nome dos elegíveis, ordenados
  por nome (busca sem acento e sem diferenciar maiúsculas), até 50 por página e 50 ids na resolução de nomes; cada
  consulta registra `USER_DIRECTORY_QUERIED` no log de acesso (`resource=data_subject_request_assignee`, `returned`),
  nunca o texto buscado.
- Gravação: `POST /{id}/assign` e `POST /{id}/start` com responsável recusam (`422`, `dsr.assignee_invalid`, "O
  responsável precisa estar ativo, atender solicitações de titulares e ter acesso a todos os credores"; "Responsável não
  encontrado" para id inexistente) — nada é gravado nem auditado.
- Tela (`request-detail`): o seletor "Atribuir responsável" usa a lista acima (`RequestAssignees`), não o cadastro de
  usuários; o botão aparece para quem tem acesso a todos os credores (antes exigia `USER_VIEW`). Os nomes de
  responsável e de quem confirmou a identidade vêm de `/users/display-names` (só id e nome).
- Dependência nova do módulo: `compliance → identity :: usecases` (`UserDirectory`), sem ciclo
  ([visão geral](../../arquitetura/visao-geral.md) §2.1).
- **Indicador de reclamações nos painéis** (`analytics`): hoje o indicador por credor fica na tela de reclamações; levar
  para o painel de confiabilidade exige mudar o contrato de leitura do analytics (frente F).
- **Selo na lista de casos e na fila do operador** (além da ficha): depende de expor `vulnerable` nas listagens do
  collection (frentes D/E).

## 7. Retenção de dados por assessoria (compliance)

A tela **Retenção de dados** (`/compliance/retencao`, `RETENTION_MANAGE`) é o lugar único de "quanto tempo guardamos
cada dado" da assessoria. Os prazos que eram fixos no `application.yml` (portal e scoring) passaram a ser categorias
dela, ajustáveis pelo encarregado (DPO) de cada assessoria, com auditoria; os valores do `application.yml` continuam
como **padrão do sistema** enquanto a assessoria não configura.

| Categoria | Dado | Unidade | Limites | Padrão do sistema | Ação | Aplicada por |
| --- | --- | --- | --- | --- | --- | --- |
| `DEBTOR_INACTIVE` | devedor sem títulos em cobrança | meses | 1–1200 | — | anonimizar | compliance (simular/executar) |
| `IMPORT_FILES` | arquivos de carga | meses | 1–1200 | — | excluir arquivo | ingestion |
| `MESSAGE_CONTENT` | conteúdo de mensagens (e turnos do assistente) | meses | 1–1200 | — | excluir conteúdo | communication, assistant |
| `CALL_RECORDINGS` | gravações de chamadas | meses | 1–1200 | — | excluir arquivo | telephony |
| `PORTAL_ACCESS_CHALLENGES` | pedidos de código/link vencidos (HMAC do documento, inclusive de não devedor) | dias | 1–365 | 30 (`app.portal.retention.challenges`) | excluir registro | portal |
| `PORTAL_ACCESS_THROTTLES` | contadores do bloqueio progressivo sem uso (sem bloqueio vigente) | dias | 7–365 | 30 (`throttles`) | excluir registro | portal |
| `PORTAL_SESSION_CLIENT_DATA` | IP e navegador das sessões encerradas | dias | 30–1825 | 365 (`session-client-data`) | apagar IP e navegador | portal |
| `SCORING_CASE_FACTS` | fatos dos casos usados nas features | dias | 730–3650 | 1095 (`app.scoring.fact-retention-days`) | excluir registro | scoring |
| `SCORING_FEATURE_SNAPSHOTS` | snapshots com desfecho apurado (treino e monitoramento) | dias | 365–3650 | 730 (`snapshot-retention-days`) | excluir registro | scoring |
| `SCORING_CONTACT_FACTS` | fatos da inteligência de contato (tentativas, respostas e leituras por contato; o perfil é recalculado com o que fica e os desfechos de acordo encerrados anteriores ao prazo ficam sem identificação) | dias | 730–3650 | 1095 (mesmo `app.scoring.fact-retention-days`) | excluir registro | scoring |
| `CREDITOR_REQUESTS` | pedidos e conversas do portal do credor encerrados (texto, documentos e nomes de arquivo de contestação e instruções), contando do encerramento | dias | 365–3650 | 1825 (`CreditorRequestRetentionDefaults`, premissa a confirmar com o jurídico) | apagar texto e documentos | creditorrequest (`creditorrequest.retention`) |

- **Unidade e limites** são da categoria (`RetentionCategory`), conferidos no domínio (`retention.amount_invalid`) e no
  formulário. Mínimos com motivo técnico: contadores do portal 7 dias (menos zera a escalada do bloqueio de quem
  insiste), IP e navegador 30 dias (apuração de incidentes), fatos do score 730 dias (janela de fatos das features,
  `fact-lookback-days`), snapshots 365 dias (janela de treino padrão). O módulo dono declara o mínimo que a configuração
  dele exige (`RetentionDefault.requiredMinimum`; o score informa o `fact-lookback-days` para os fatos) e a aplicação
  não sobe se ele passar do mínimo da categoria (decisão 1129).
- **Padrão do sistema**: o módulo dono informa o prazo pela porta `compliance :: spi` `RetentionDefaults`
  (`PortalRetentionDefaults`, `ScoringRetentionDefaults`, `CreditorRequestRetentionDefaults`); `RetentionDefaultRegistry` confere na subida que toda
  categoria com padrão tem exatamente um, dentro dos limites (senão a aplicação não sobe). As categorias antigas não têm
  padrão: sem política habilitada, nada é descartado (comportamento mantido).
- **Descarte obrigatório** nas categorias com padrão: a política só ajusta o prazo; desabilitar é recusado
  (`retention.discard_mandatory`, também `check` no banco). Lado seguro para a minimização (LGPD art. 6º III): antes o
  descarte sempre ocorria e continua sempre ocorrendo.
- **Leitura pelos módulos donos**: `RetentionUseCases#retentionFor(category)` (no tenant do job) devolve
  `AppliedRetention` (prazo, unidade, origem `TENANT`|`SYSTEM_DEFAULT`, `cutoff(now)` em dias ou meses de calendário no
  fuso de operação); vazio = nada a descartar. Substituiu o `policyFor` (todos os chamadores migrados: communication,
  assistant, telephony, ingestion). O portal e o scoring passam a depender de `compliance :: usecases` e
  `compliance :: spi` (sem ciclo; [visão geral](../../arquitetura/visao-geral.md) §2.1). Os jobs registram no log
  técnico o prazo e a origem de cada categoria.
- **API**: `GET /api/v1/compliance/retention/policies` traz todas as categorias com `unit`, `retentionAmount` (da
  assessoria, nulo se não configurada), `defaultAmount`, `minAmount`, `maxAmount`, `enabled` (sempre `true` nas com
  padrão) e `configured`; `PUT /policies/{category}` recebe `{retentionAmount, enabled}` (antes `retentionMonths`);
  `DELETE /policies/{category}` ("Usar o padrão", `RETENTION_MANAGE` e todos os credores, como o `PUT`) apaga a
  política da assessoria e a categoria volta ao padrão do sistema — só nas categorias com padrão
  (`retention.no_system_default`, 422, nas outras); sem política, nada muda (decisão 1125).
- **Auditoria** (`retention_policy.created|updated`): categoria, `retentionUnit`, `retentionAmount` (antes/depois),
  `enabled` e, nas categorias com padrão, `effectiveRetentionAmount` (o prazo efetivo de antes — o padrão, na primeira
  configuração — e o de depois), com `systemDefaultAmount` nos metadados. `retention_policy.reset_to_default`: prazo
  apagado (`retentionAmount` antes), `effectiveRetentionAmount` (o da assessoria → o padrão) e `source`
  (`TENANT` → `SYSTEM_DEFAULT`), com categoria, unidade e padrão nos metadados.
- **Banco** (`V0507__compliance_retention_policy_days`): coluna `retention_days` ao lado de `retention_months`; cada
  política usa só a coluna da unidade da categoria (`check ck_retention_policy_period`, com `is not null` explícito na
  coluna da unidade: sem ele, a lógica de três valores do SQL deixaria passar prazo nulo). A mesma migration concede
  `delete` em `retention_policy` ao `app_runtime` (a V0500 revogara; "Usar o padrão" apaga a política). Deploy gradual: as instâncias
  antigas continuam gravando `retention_months` nas categorias antigas (a coluna só deixou de ser obrigatória); durante
  a troca, a listagem numa instância antiga falharia se alguém já tivesse configurado uma categoria nova (enum
  desconhecido) — janela curta, sem efeito nos jobs, que leem só a própria categoria.
- **Testes**: `RetentionPolicyTest` e `RetentionDefaultRegistryTest` (unidade, padrão, limites, corte em dias e meses,
  mínimo exigido pelo módulo dono), `ScoringRetentionDefaultsTest` (lookback como mínimo), `ComplianceModuleIT`
  (listagem com padrão, `check` com prazo nulo, "Usar o padrão" com escopo e auditoria), `retention.spec` (o diálogo
  chama o `DELETE` e não grava o número do padrão), `PortalRetentionIT` (prazo da assessoria × padrão, descarte obrigatório,
  auditoria) e `ScoringRetentionIT` (prazo por assessoria × padrão, isolamento por RLS).

## 8. Resposta sugerida ao titular e cadastro de operadores (LGPD art. 18, I e VII; art. 37 e 39) — 11/11/2026

Pedido do responsável: nas solicitações de **confirmação de tratamento** (art. 18, I) e de **informação sobre
compartilhamento** (art. 18, VII), o sistema reúne o que sabe e monta um **rascunho de resposta**, que o analista confere,
edita e só então usa (revisão humana; nada é enviado sozinho). Decisões 1100–1111.

### 8.1 Fontes de compartilhamento sem acoplar módulos (`shared.privacy`)

O compliance não pode depender de communication, telephony, legal, payment, assistant ou publicapi (eles dependem do
compliance pelo porteiro de contato — haveria ciclo). Mesmo padrão de `shared.pendingwork`: o contrato
`DataSharingSource` é linguagem publicada do kernel, implementado pelo módulo dono e recebido pelo compliance por
injeção de `List<DataSharingSource>` (`DataSharingCollector`). O grafo de módulos não muda.

| Tipo | Papel |
| --- | --- |
| `DataSharingSource` | `id`, `label`, `sharedWith(DataSharingQuery)` (fatos do devedor) e `recipientsInUse()` (prestadores configurados na assessoria) |
| `DataSharingFact` | tipo do destinatário (`CREDITOR`, `PROVIDER`, `LAW_FIRM`, `INTEGRATION`), **chave estável** (`<modulo>.<nome>` ou `<modulo>.<tipo>:<uuid>`, `check` no registro), id, nome, finalidade (`DataSharingPurpose`), primeiro e último uso, quantidade e quantidade por extenso, link da evidência |
| `DataSharingLink` | rota do frontend, filtros (só ids/códigos — validados), permissões da rota (`anyPermission` e `allPermissions`, como o `permissionGuard`) e rótulo |
| `DataSharingUsage` / `DataSharingRows` | linha agregada lida pelos adaptadores JDBC (colunas `code`, `recipient_id`, `name`, `first_at`, `last_at`, `total`, `latest_id`) |

Cada fonte segue o padrão das pendências: `application/service/<Modulo>DataSharing` + porta
`application/port/out/<Modulo>DataSharingQueries` + adaptador `infrastructure/persistence/Jdbc<Modulo>DataSharingQueries`
(consulta pelo índice do devedor). O coletor roda **cada fonte em transação somente leitura própria**
(`TenantExecution.callAsReadOnly`, com o ator da requisição: RLS do tenant); a fonte que falha vai para `unavailable`
(log técnico WARN `Fonte de compartilhamento indisponível`, `source`, `error`, `rootCause` — classe da causa mais
específica — e `sqlState`, nunca a mensagem, que pode trazer parâmetros da consulta) e o rascunho segue com as demais,
com alerta. O rascunho e a lista de provedores sem cadastro **não seguram conexão** enquanto as fontes rodam
(`propagation = NOT_SUPPORTED`; a leitura da solicitação e a montagem com a trilha em transações curtas próprias).

| Fonte | O que registra (por devedor) | Chave | Evidência (link e permissão) |
| --- | --- | --- | --- |
| `debt` | credores com títulos do devedor, atuais e anteriores (cessões em `title_ownership`); contagem de títulos | `debt.creditor:<id>` | ficha do credor (`ORGANIZATION_AREA_VIEW` + `CREDITOR_VIEW`) |
| `communication` | mensagens das conversas do devedor que passaram pelo provedor — recebidas (`INBOUND`) ou enviadas a ele (`provider_message_id` ou `sent_at`); a que ficou na fila ou falhou antes do envio não conta —, agrupadas pelo **provedor da conta de canal** (`WHATSAPP_CLOUD`, `SMTP`, `SANDBOX`) | `communication.<provedor>` | conversa mais recente daquele provedor (`INBOX_VIEW`) |
| `telephony` | chamadas que chegaram à plataforma (discagem iniciada, id do provedor ou atendida), por provedor (`TWILIO`, `PLIVO`, `ALVARIA`, `TARIFANDO`, `SANDBOX`); a recusada pelo porteiro não conta | `telephony.<provedor>` | `/telefonia/chamadas?devedor=` (`TELEPHONY_SUPERVISE` + `DEBTOR_VIEW`) |
| `payment` | cobranças Pix que chegaram ao PSP — registradas (`registered_at`), pagas ou recusadas por ele (`FAILED`, exceto `PIX_ACCOUNT_INACTIVE`, que encerra sem chamar o PSP); cancelada ou vencida antes do registro não conta —, por **conta Pix** (o PSP é identificado pela conta) | `payment.pix_account:<id>` | `/pagamentos/instrucoes?devedor=` (`PAYMENT_VIEW`) |
| `assistant` | turnos do assistente com chamada ao modelo (`model_calls > 0`), por provedor de IA (`bedrock`, `sandbox`) | `assistant.<provedor>` | turno mais recente (`ASSISTANT_REVIEW`) |
| `legal` | casos jurídicos com **escritório parceiro** responsável (`responsible_type = LAW_FIRM`) | `legal.law_firm:<id>` | caso jurídico mais recente (`LEGAL_VIEW`) |
| `publicapi` | tokens de integração cujos lotes de importação trouxeram títulos do devedor | `publicapi.token:<id>` | token (`PUBLIC_API_TOKEN_VIEW`) |

Prestadores em uso (`recipientsInUse`): contas de canal ativas, plataformas de telefonia ativas, contas Pix ativas e o
provedor de IA configurado na instância (`LanguageModelPort`) **só se a assessoria tiver política do assistente
publicada e ligada** (`status = PUBLISHED`, `mode <> OFF`); escritórios, credores e integrações não entram no cadastro
de operadores.

**O que não foi possível (registrado):** histórico de troca de escritório do caso jurídico (só o escritório atual é
guardado; a troca fica na trilha de auditoria) e as medidas extrajudiciais/provedores do jurídico (hoje todos manuais,
texto livre); consultas da API pública por devedor (o log de acesso guarda o padrão da rota, não o id — só a carga por
lote é rastreável, e um título regravado guarda só o último lote); boleto e link de pagamento (sem prestador registrado);
o SMTP é o servidor de envio da plataforma (sem conta por empresa) — o nome da empresa vem do cadastro de operadores.

**Pessoas ligadas a uma empresa devedora (cobrança B2B):** o representante da empresa (sócio administrador,
procurador) é titular dos próprios dados sem ser devedor. Contrato `shared.privacy.RelatedPersonSource`
(`linksOf(cpf, creditorScope)`: vínculo, empresa, papel, categoria de dados e período — nunca o CPF ou o nome),
implementado pelo debt (`RepresentativePrivacySource`, blind index do CPF com finalidade própria). **Pendência:** a
solicitação de titular ainda localiza só devedores; usar a fonte no `verifyIdentity`/rascunho de resposta quando o CPF
não for de devedor.

### 8.2 Cadastro de operadores e suboperadores (compliance)

Tabela `compliance.data_processor` (`V0508`, RLS, `check` de papel, garantia, país ISO, chave e período; única por
assessoria e chave): chave do provedor (casa com a das fontes; manual = `custom.<nome>`), empresa, papel (`OPERATOR`,
`SUB_OPERATOR`, `JOINT_CONTROLLER`), finalidade, categorias de dados (texto curto), país (ISO alfa-2) e — fora do Brasil
— a **garantia do art. 33** (obrigatória no domínio e no banco), referência do contrato/DPA (texto curto, sem anexos),
vigência e ativo. A chave não muda (outro provedor é outro cadastro).

- API `/api/v1/compliance/data-processors`: `GET /` (lista), `GET /unregistered` (prestadores em uso sem cadastro),
  `GET /{id}`, `POST /` (`data_processor.duplicate` 409 para chave repetida), `PUT /{id}`. Permissão
  `DATA_SUBJECT_REQUEST_MANAGE` (a mesma das bases legais e das solicitações); **alterar e `GET /unregistered` exigem
  todos os credores** (o cadastro é da assessoria; a lista de provedores em uso traz contas de canal, telefonia e Pix de
  todos os credores — com escopo parcial, 403 sem vazamento). A tela só busca e mostra a seção para quem pode cadastrar. Auditoria `data_processor.registered` (estado inicial) e `data_processor.updated` (antes e
  depois de cada campo alterado).
- Sem semente: o sistema não cria cadastros sozinhos; a tela mostra os **provedores em uso sem cadastro** para cadastrar
  com a chave, o nome e a finalidade pré-preenchidos (decisão 1103).
- **Operador manual** (`custom.<nome>`, ex.: hospedagem, suporte): nenhuma fonte registra o uso dele, mas trata dados de
  todos os titulares; ativo e vigente, entra no rascunho de todo titular localizado (§8.3, decisão 1122).

### 8.3 Rascunho de resposta

`GET /api/v1/compliance/data-subject-requests/{id}/response-draft` (`DataSubjectResponseDraftUseCases`):

- **Regras**: só `CONFIRMATION` e `INFORMATION_SHARING` (`dsr.draft_unavailable`, 422); identidade confirmada
  (`dsr.identity_not_verified`, 409); solicitação aberta (`dsr.draft_closed`, 409); `DATA_SUBJECT_REQUEST_MANAGE` e
  **todos os credores** (403 sem vazamento), o mesmo alcance de atuar no pedido.
- **Montagem**: fatos das fontes agregados por chave (ex.: duas contas do mesmo provedor viram um destinatário), base
  legal **vigente** de cada credor (`LegalBasisRecord`), cadastro do operador de cada prestador e, com titular
  localizado, os **operadores cadastrados à mão** ativos e vigentes (`custom.*`, como prestadores, sem período nem
  contagem, com a finalidade do cadastro na tabela e no texto — sem eles a frase de completude seria falsa); o texto vem do
  `ResponseDraftComposer` (domínio, sem Spring): linguagem simples, sem códigos internos, enums ou jargão; nome,
  finalidade e país do cadastro do operador quando houver; "Não compartilhamos com outras empresas" só quando todas as
  fontes responderam. Cada parágrafo traz as chaves dos destinatários de onde veio (explicabilidade). Titular não
  localizado (sem devedor ou anonimizado): não há tratamento/compartilhamento a informar.
- **Alertas**: `PROCESSOR_UNREGISTERED`, `PROCESSOR_NOT_CURRENT` (inativo ou fora da vigência),
  `CREDITOR_WITHOUT_LEGAL_BASIS`, `SOURCE_UNAVAILABLE` (perigo) e `TEXT_TOO_LONG` (acima dos 4.000 caracteres da resposta).
- **Só sob pedido**: a tela não monta o rascunho ao abrir a solicitação; a pessoa clica em "Montar resposta sugerida"
  (e "Montar de novo"), porque cada montagem lê dado pessoal e entra na trilha (decisão 1127).
- **Rastreabilidade**: cada geração registra `SENSITIVE_DATA_VIEWED` (`resource=debtor`, `resourceId`,
  `view=data_subject_response_draft`, `requestId`, `requestType`, `recipients`) e a auditoria
  `data_subject_request.response_draft_generated` (`debtorId`, `recipients`, códigos dos alertas, fontes indisponíveis,
  `textSha256`). A resposta devolve `textSha256`; a conclusão (`POST /{id}/complete`, campo opcional `draftSha256`)
  registra na auditoria `fromDraft`, `draftSha256` e `draftEdited` (o texto concluído difere do sugerido) e no log de
  negócio `data_subject_request.completed` os atributos `fromDraft` e `draftEdited`.

### 8.4 Telas e navegação

- **Solicitação** (`request-detail`): cartão "Resposta sugerida" (`ResponseDraftCard`) nos dois tipos, para quem tem
  todos os credores: estado inicial com "Montar resposta sugerida" (nada é consultado ao abrir), carregando, erro
  ("Tentar novamente") e "confirme a identidade"; alertas com atalhos
  (`app-config-link`, nova aba: "Cadastrar operador" → `/compliance/operadores?chave=`, "Registrar base legal" →
  `/compliance/bases-legais?credor=`; "Montar de novo" para fonte indisponível); tabela agrupada (credores, prestadores,
  escritórios, integrações) com finalidade, período, registros, base legal ou cadastro do operador e os links da
  evidência **só quando a pessoa abre a tela de destino**; atalho para a configuração do provedor (contas de canal,
  plataformas de telefonia, contas Pix, políticas do assistente); prévia do texto (somente leitura) com "Vem de:" em
  cada parágrafo. "Usar como resposta" (só em atendimento; antes, a orientação do próximo passo) abre a conclusão com o
  texto editável; o diálogo envia o resumo do rascunho.
- **Operadores e suboperadores** (`/compliance/operadores`, menu Compliance, `DATA_SUBJECT_REQUEST_MANAGE`): provedores
  em uso sem cadastro no topo (só para quem tem todos os credores: "Cadastrar" e atalho para a configuração do provedor,
  com as permissões das constantes das rotas de destino), lista com país, garantia,
  contrato e situação; formulário com país (mais comuns + "Outro país") e garantia só fora do Brasil; `?chave=` abre o
  cadastro (edição se existe; senão, novo com o que se sabe). Sem todos os credores, consulta somente (botões ocultos).
- **Fluidez**: a fila de solicitações aceita `?devedor=` (só o id; aviso "Solicitações do titular" com link ao devedor e
  "Ver todas"; sem todos os credores, a fila do titular ainda abre — o servidor confere o devedor visível); a solicitação
  leva a "todas as solicitações do titular"; a ficha do devedor mostra as solicitações em "Relacionados" (kinds
  `dataSubjectRequest`/`dataSubjectRequestList`, `DATA_SUBJECT_REQUEST_MANAGE`); a lista de chamadas ganhou o filtro
  `?devedor=` (com `DEBTOR_VIEW`, como o filtro por operador).

### 8.5 Testes

`ResponseDraftComposerTest` (inclusive operador manual), `DataProcessorTest`, `DataSharingFactTest`,
`DataSharingCollectorTest` (SQLState), `AssistantDataSharingTest` (provedor de IA só com política publicada) (unidade);
`DataSubjectResponseDraftIT` (PostgreSQL: credores, mensagens, chamadas, Pix e escritório reais; mensagem na fila e
cobrança cancelada antes do registro não contam; agregação por provedor; operador manual ativo e vigente no texto,
inativo e vencido fora; isolamento de outro devedor e de outra assessoria; cadastro do operador no texto; prestadores
sem cadastro, 403 com escopo parcial; 403 sem permissão e com escopo parcial sem vazamento; log de acesso; auditoria do
uso). Front: `response-draft-card.spec` (nada consultado ao abrir), `processor-list.spec` (sem chamada sem todos os
credores), `data-sharing.spec` (permissões dos atalhos = rotas), `request-list.spec` (filtro do titular).

## 9. Aviso ao credor da anonimização e portão único da eliminação (LGPD art. 18 §6º) — 26/11/2026

SEG-20261124-D01h, decisões 1469 e 1478–1486. Backend na fatia 3a; tela, remessa por credor e pendência na 3b.

### 9.1 Portão único (`ErasureGate`)

- Única classe que chama `DebtorUseCases#anonymize` (`ArchitectureTest#onlyErasureGateAnonymizesDebtors`). A execução da
  solicitação de anonimização (`DataSubjectRequestService`) e a retenção `DEBTOR_INACTIVE` (`RetentionService`, uma
  transação por devedor) passam por ele.
- Na transação do chamador (`Propagation.MANDATORY`): o debt trava o devedor (`DebtorService#anonymize` com
  `findByIdForUpdate`), confere os títulos em cobrança e anonimiza; o portão abre em seguida os avisos. Falhou qualquer
  parte, nada fica.
- A trava protege contra outra eliminação simultânea; quem cria vínculo de dívida com o devedor (título, coobrigação)
  pega trava compartilhada com releitura (`refreshForShare`, decisão 1602, §10.4): espera a eliminação e vê o devedor
  anonimizado, ou a eliminação espera e vê o título em cobrança.
- `DebtorUseCases#anonymize` devolve também o documento eliminado (`Anonymization`, `toString` mascarado), só para o
  portão gravar o índice do titular no pedido (§10.1).
- É o ponto em que entram a retenção jurídica antes da eliminação (decisão 1467; ADR 0013 na fatia do jurídico) e a
  releitura por devedor da elegibilidade da retenção (hoje calculada por lote antes da trava).

### 9.2 Aviso (`compliance.creditor_erasure_notice`, V0511)

- Um por par devedor × credor com títulos conservados do titular (`AnonymizedSubjectQueries#referencesOf`, no debt) ou
  com contrato em que o titular era coobrigado, ativo ou encerrado (`#coObligorContractsOf`; revisão da decisão 1480,
  decisão 1605): o item cita "Contrato … (coobrigado)" e o texto pede também que o credor não informe mais a pessoa
  como coobrigada. Credor que nunca teve o titular não recebe aviso (o que ele recebe, se mandar a pessoa, é a recusa
  neutra da linha, §10).
- Guarda origem (`DATA_SUBJECT_REQUEST` ou `RETENTION`) e o id da solicitação ou da execução, a data da anonimização e
  os itens (`creditor_erasure_notice_item`: carteira, referência mascarada por `Document.maskIfDocument`, parcela;
  append-only, RLS pelo aviso). Nenhum nome, documento ou contato; a referência mascarada ainda é pseudonimizada
  (risco SEG-20261126-M02, aceito pelo responsável em 26/11/2026).
- Situação `PENDING` → `NOTIFIED`: a pessoa avisa o credor pelo canal da assessoria e registra canal (`EMAIL`, `PHONE`,
  `LETTER`, `MEETING`, `OTHER`) e data (nem futura nem anterior à anonimização), uma vez só, sem texto livre. O
  `grant update` só alcança as colunas do registro; o aviso não se apaga.
- Texto pronto (`CreditorErasureNoticeText`, decisão 1479): carteira, referência e parcela de cada título, pedido de
  eliminação no sistema do credor e de cargas sem essas linhas.
- Retenção: guarda indefinida, como a solicitação e a execução de retenção que o originam (decisão 1483); `origin_id`
  é polimórfico, sem FK.
- Remessa por credor (decisão 1484): texto único com os avisos pendentes do credor (as 100 eliminações mais antigas, até 2.000 títulos, o
  mesmo critério dos cartões por credor; o restante
  na remessa seguinte), um bloco por titular numerado só na ordem do texto, e registro de vários de uma vez (mesmo
  credor, todos pendentes, travados em ordem de id; uma auditoria por aviso com `batch`; tudo ou nada). O corte pelo
  teto de títulos é a regra pura `RemittanceCut`; a remessa e a contagem usam o índice parcial
  `ix_creditor_erasure_notice_pending_creditor` (V0514; V0512 e V0513 seguem reservadas à retenção jurídica).

### 9.3 Contrato, API e permissões

- `CreditorErasureNoticeUseCases` (`search`, `get`, `registerNotified`): `DATA_SUBJECT_REQUEST_MANAGE` e todos os
  credores, como as solicitações de titulares. Não há criação pela porta: só o portão abre aviso. O ingestion (fatia 5)
  não usa o `get`: ganha métodos próprios e mínimos (`findFor(devedor, credor)` e a situação do aviso, com
  `IMPORT_EXECUTE` e o credor do lote, 404 para outro credor), numa **porta própria** (ex.:
  `CreditorErasureNoticeStatusQueries`), para o ingestion não enxergar a remessa nem o registro.
- **Evidência do pedido de novo arquivo** (decisões 1497 e 1623): o `NoticeView` traz `fileRequests` — os lotes da
  carga do credor bloqueados com o titular do aviso (`import_subject_block.notice_id`) e o registro do pedido de novo
  arquivo de cada um (protocolo, recusa, linhas do titular por `SubjectBlock.linesOf`, envio, canal e quem registrou),
  até 50 — primeiro os sem pedido, do mais recente ao mais antigo — e `fileRequestsTotal`. Vem da porta `compliance :: spi`
  `NewFileRequests`, implementada pelo ingestion (`NoticeFileRequestsProvider`, só leitura, na transação do aviso, que
  já conferiu `DATA_SUBJECT_REQUEST_MANAGE` e todos os credores; índice `ix_import_subject_block_notice`, V2310). Só o
  aviso consulta (`ArchitectureTest#newFileRequestsAreReadOnlyByTheCreditorNotice`). Na tela, o quadro "Pedidos de novo
  arquivo", com atalho ao lote só para quem tem `IMPORT_VIEW`.
- `GET /api/v1/compliance/creditor-erasure-notices?status=&creditorId=&originId=&page=&size=`, `GET /{id}`,
  `POST /{id}/notified` (`{notifiedAt, channel}`), `GET /pending-by-creditor`, `GET /remittance?creditorId=` e
  `POST /notified` (`{noticeIds, notifiedAt, channel}`, 1 a 100 avisos do mesmo credor).
- Pendência `compliance.creditor_erasure_notices` ("Credores a avisar sobre dados eliminados"), da mesma equipe e com o
  mesmo alcance das solicitações de titulares, sem prazo legal próprio (idade pelo aviso mais antigo).
- Auditoria `creditor_erasure_notice.opened` (credor, origem, quantidade de títulos) e `.notified` (canal, data);
  eventos de negócio de mesmo nome ([logs-e-metricas.md](../logs-e-metricas.md) §3.1). Sem eventos de domínio nem porta
  `compliance :: creditor` por ora (decisão 1482): entram com o portal do credor e o e-mail (fase 2, issue #9).

### 9.4 Telas

- Menu e rotas só para quem tem `DATA_SUBJECT_REQUEST_MANAGE` **e** todos os credores (`allCreditors` no item do menu e
  na rota, decisão 1487).
- `/compliance/avisos-credores`: cartões "Credores a avisar" (quantos
  titulares e desde quando); escolher um credor (`?credor=&situacao=PENDING`) monta o aviso pronto, com "Copiar texto"
  e "Registrar aviso" (diálogo com data e hora já preenchidas, canal e a marcação "Já enviei o texto…"; no mesmo minuto
  da eliminação vale o instante dela); tabela com situação, origem (link para o pedido do titular) e data do aviso; `?origem=` vem da solicitação.
  Sem acesso a todos os credores, a tela explica e não consulta nada.
- `/compliance/avisos-credores/:id`: credor (link com as permissões da rota do credor), origem, titular (registro
  anonimizado), títulos citados, texto e registro do envio.
- A solicitação de eliminação executada leva aos avisos que ela abriu. Manual, tour e novidade nas três telas.

### 9.5 Testes

`CreditorErasureNoticeTest`, `CreditorErasureNoticeTextTest` (unidade); `ComplianceModuleIT`
(`anonymizationOpensOneCreditorNoticePerCreditorWithTitlesAndRecordsTheNotice`: um aviso por credor, referência com CPF
mascarada, texto sem dado pessoal, escopo parcial recusado, registro único, itens append-only;
`retentionAnonymizationAlsoOpensTheCreditorNotice`; `remittanceGroupsPendingNoticesOfACreditorAndRegistersThemAtOnce`:
remessa com dois titulares, lote misto recusado sem gravar, registro em lote, pendência só para quem atende titulares
com todos os credores; devedor sem título sem aviso); `ArchitectureTest`. Front: `erasure-notice.rules.spec`
(data futura, anterior e no mesmo minuto da eliminação), `erasure-notice-list.spec` (remessa ao escolher o credor;
nenhuma chamada sem todos os credores).

## 10. Titular eliminado a pedido não volta (decisão 1471) — 26/11/2026

SEG-20261124-D01h; decisões do responsável 1471 e 1498; decisões 1499 e 1600–1608. Parecer preventivo do
`engenheiro-seguranca` (SEG-20261126-E01 a E10) e do `arquiteto` (AQ-01 a AQ-06).

### 10.1 Índice do titular no pedido (V0515)

- `compliance.data_subject_request.erased_subject_hash`: HMAC por tenant (`BlindIndex`, finalidade
  `data_subject_request.document`) do documento **do devedor eliminado**, gravado pelo `ErasureGate` na transação da
  anonimização — também quando o requerente não informou documento. Só o índice, nunca o documento (minimização,
  decisão 1499). Escrita única (gatilho `trg_dsr_erased_subject_write_once`); `check` só em `ANONYMIZATION` executada;
  índice parcial `ix_dsr_erased_subject`. Pedidos já executados com documento receberam o índice na migration.
- `executed_by`: quem executou a eliminação (segregação na liberação, §10.5).
- O reconhecimento vale pela **execução**, não pela conclusão: entre executar e concluir a pessoa já foi eliminada.
  Pedido com a ação executada não pode mais ser recusado (`dsr.already_executed`), só concluído.
- Retenção automática (`DEBTOR_INACTIVE`) não grava índice: a pessoa eliminada pela retenção pode voltar (resíduo
  registrado na decisão 1471). Devedor sem documento também não. A guarda do índice é a do pedido (decisão 1483):
  quando o pedido ganhar prazo de descarte, a recusa acaba junto (decisão 1607).

### 10.2 Onde a recusa vale

- **SPI** `debt :: spi` `ErasedSubjects` (decisão 1600), implementada pelo compliance (`ErasedSubjectsProvider`), com
  injeção obrigatória (sem ela a aplicação não sobe). O compliance recalcula o índice com a finalidade do pedido a
  partir do documento que o debt recebeu; o índice do devedor nunca sai do debt. Tenant do ator (o mesmo da RLS); sem
  ator, falha. Até 5.000 documentos por consulta. Devolve só documentos da entrada.
- **`DebtorRegistry.create`** — o funil de todo devedor novo: carga (devedor e coobrigado da linha), cadastro manual,
  coobrigado manual. Grava e envia ao banco antes de conferir (decisão 1601): a eliminação em andamento segura a
  unicidade do índice do devedor até o commit, e a consulta seguinte já vê o pedido executado.
- **Carga, por bloco** (`ImportBatchProcessor`): as linhas válidas a gravar do bloco são conferidas de uma vez
  (`AnonymizedSubjectQueries#erasedSubjectsAmong`, só o processador chama — `ArchitectureTest`), pelo devedor e pelos
  coobrigados. Só na importação: a validação (`VALIDATE_ONLY`) e a prévia da conferência não consultam (decisão 1498,
  anti-sondagem).
- **Resposta neutra** (decisão 1498): ocorrência `row.not_accepted`, sem campo, "Pessoa não aceita pela assessoria. Não
  a inclua de novo; em caso de dúvida, fale com a assessoria."; no cadastro manual, o mesmo código e texto. O lote
  **não** é bloqueado nem pede novo arquivo (o texto do pedido diria que houve eliminação). A linha inteira é recusada,
  também quando só o coobrigado casa (decisão 1606). Valor da conferência sem identificadores (D01k).
- Coobrigado de devedor existente e título novo: trava compartilhada com releitura antes do vínculo (§10.4).

### 10.3 Tentativas de retorno (`compliance.erased_subject_return`, V0515)

- Cada reconhecimento grava, **em transação própria** (`ErasedSubjectReturnRecorder`, `REQUIRES_NEW`), o pedido, o
  credor (na carga), a origem (`IMPORT`, `DEBTOR_FORM`, `CO_OBLIGOR_FORM`), o lote e quantas linhas — mesmo que a
  criação seja desfeita pela recusa. Sem dado pessoal. Registro imutável; a revisão (`outcome`, uma vez) é a única
  escrita depois (grant por coluna). Retomada de lote depois de queda pode repetir a tentativa de um bloco; a tentativa da corrida com a eliminação, na
  criação do devedor da carga, fica sem credor (resíduos, decisão 1607). Métrica só depois do commit da tentativa.
- Evento de negócio `erased_subject.return_refused` (credor, lote, origem, quantidades; nunca o pedido, o documento
  ou o índice) e métrica `compliance.erased_subject.returns_refused{source}`; alarme de volume (decisão 1608).
- Pendência `compliance.erased_subject_returns` ("Titulares eliminados enviados de novo"): uma por solicitação com
  tentativa sem revisão, para quem atende titulares com todos os credores; abre a fila filtrada
  (`?retorno=pendente`) ou a solicitação.

### 10.4 Travas

`DebtorRepository#refreshForShare` (`PESSIMISTIC_READ` com `refresh`, depois de `flush`: o devedor pode estar no contexto
com o estado de antes da trava, e o flush guarda o nome atualizado pela carga). Chamado em `upsertTitle`, em
`upsertObligationParty`, em `ObligationPartyService#add` e no estorno (`DebtLedgerService`). Ordem: devedor → contrato →
título em todos os caminhos — o estorno lê o devedor do título sem trava e trava o devedor antes do título. Depois da
trava, a eliminação concluída no meio recusa com a mesma resposta neutra (`row.not_accepted`, SEG-20261126-E11). Estorno tardio em título
quitado de titular eliminado deixa o título quitado, com o saldo e o motivo próprio, e audita
`debt_title.reversal_kept_settled` (decisão 1603).

### 10.5 Revisão e liberação (`compliance.erased_subject_release`, V0516)

- `ErasedSubjectReturnUseCases` (`DATA_SUBJECT_REQUEST_MANAGE` e todos os credores): `of`, `keep` (as tentativas
  pendentes ficam `KEPT`) e `release` (motivo de 10 a 500 caracteres; quem executou a eliminação não libera; uma
  liberação por pedido, imutável). Liberado, o documento volta a ser aceito na assessoria inteira; a eliminação feita
  não se desfaz (decisão 1604). Auditoria `data_subject_request.erased_subject_return_kept` e
  `…erased_subject_released`; evento `erased_subject.return_reviewed`.
- Endpoints: `GET /api/v1/compliance/data-subject-requests/{id}/erased-subject-returns`, `POST …/keep`,
  `POST …/release`. Busca `returnPending=true`.
- Tela: cartão "Retorno do titular" no detalhe da solicitação executada (tentativas com link para o lote, "Manter
  recusa", "Liberar retorno" — oculto para quem executou a eliminação) e o filtro "Titular enviado de novo" na fila.

### 10.6 Testes

`ErasedSubjectReturnIT` (carga com devedor e coobrigado, recusa neutra sem bloqueio, prévia sem consulta, cadastro e
coobrigado manuais, escrita única, recusa depois de executar, outra assessoria aceita, estorno que fica quitado, aviso ao
credor do coobrigado, corrida com a eliminação em duas transações, revisão e liberação); `DataSubjectRequestTest`,
`ErasedSubjectReturnTest`, `CreditorErasureNoticeTest`, `CreditorErasureNoticeTextTest`, `DebtTitleTest`;
`ArchitectureTest#erasedSubjectsAreCheckedOnlyByTheirOwners`. Front: `erased-subject-returns-card.spec`,
`compliance.rules.spec`.

## Porteiro: estorno em conferência (H07 parte 3)

Com retenção pendente do par devedor–credor (inclusive coobrigado ativo de título retido), o `ContactGate` nega
`COLLECTION` em todos os canais e origens com `PAYMENT_REVERSAL_HOLD`, sem fim previsto; `AUTHENTICATION`,
`TRANSACTIONAL` e `RESPONSE` seguem as regras normais. Relido a cada decisão — mensagem agendada antes do estorno é
barrada no envio (`SendMessageJob`) e a discagem também (decisões 1644 e 1652).
