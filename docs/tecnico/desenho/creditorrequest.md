# Módulo `creditorrequest` — pedidos e mensagens do credor

Arquitetura na [ADR 0016](../../arquitetura/adr/0016-modulo-creditorrequest-para-mensagens-do-credor.md); decisões
1885–1901 em [decisoes-autonomas.md](../../negocio/decisoes-autonomas.md); visão do produto em
[portal-credor-evolucao.md](../../negocio/portal-credor-evolucao.md) (H-C2/H-C3). Fases: **C2, mensagens do credor
na contestação** (§1 a §9) e **Portal 3, instruções do credor** (§10;
[ADR 0018](../../arquitetura/adr/0018-instrucoes-do-credor-e-acao-imediata-no-portal.md), decisões 1934–1949).

## 1. Escopo

A pessoa do credor escreve à assessoria pelo portal numa contestação que ela vê (regra 1423: a contestação teve pedido
formal ao credor) e que está aberta, com até 5 documentos. A assessoria lê na ficha da contestação, responde com
texto e até 5 documentos (revisão da decisão 1893) e, quando o documento do credor serve, junta-o como evidência. As mensagens não mudam a contestação, o título, a cobrança
nem o prazo do devedor (1886). O pedido formal ("Solicitar ao credor", collection §7.3) continua sendo o canal com
prazo e documentos da assessoria.

Fora da C2 (o Portal 3 trouxe outros contextos, temas, protocolo e `CREDITOR_REQUEST_MANAGE`, §10): pedidos sobre
prestação de contas. A retenção por prazo foi criada na revisão das decisões 1892/1893 (§9).

## 2. Modelo (V2800)

| Tabela | Conteúdo | Proteções |
| --- | --- | --- |
| `creditorrequest.request` | Conversa: `creditor_id` (do contexto, nunca do cliente), `context_type` (`DISPUTE`), `context_id`, `theme` (`DISPUTE_MESSAGE`), `debtor_id` (só para a anonimização, nunca exposto), `status` (`OPEN`/`CLOSED`, `closed_reason` `CONTEXT_CLOSED`), `awaiting_agency_since`, `agency_due_on`, `last_message_at`, `opened_by` | Uma aberta por contexto (`uq_request_open_context`); RLS; sem `delete` |
| `creditorrequest.request_message` | `sequence_number` por conversa, `kind` (`TEXT`/`FORMAL_REQUEST_SENT`), `author_type` (`CREDITOR`/`USER`/`SYSTEM`), `author_id`, `body_encrypted` (texto cifrado), `anonymized_at`, `formal_request_id` (sem FK), `creditor_id` (contagem diária) | Gatilho de imutabilidade com uma única exceção (anonimizar: texto → nulo); `update` só nas colunas anonimizáveis e de versão (apagamento do texto só pela retenção ou pelas instruções do devedor anonimizado) |
| `creditorrequest.request_document` | `message_id`, `request_id`, `file_key` (anulável), `file_name_encrypted`, `content_type` (pelo conteúdo: pdf/png/jpeg), `size_bytes`, `sha256`, `status` (`PENDING_SCAN`/`AVAILABLE`/`REJECTED`/`FAILED`/`REMOVED`), `verdict`, `engine`, `signature`, `attempts`, `scanned_at`, `attached_evidence_id`/`attached_at`/`attached_by` | Metadados imutáveis, situação só avança, juntada preenchida uma vez (`uq_request_document_evidence`) |

`creditorrequest.anonymized_debtor` (`tenant_id`, `debtor_id`, `anonymized_at`, `source_event_id`; RLS, só `select` e
`insert`): marcador do devedor anonimizado gravado pela reação, que o envio do credor consulta sob a trava do devedor
(1899). O V2800 também tranca no banco: conversa sem `delete`, com `tenant_id`, `creditor_id`, contexto, tema,
`debtor_id`, `opened_by` e `created_at` imutáveis e sem reabrir; filhas com FK composta `(request_id, creditor_id)` e o
documento ligado à mensagem da mesma conversa (`(message_id, request_id)`); veredito, motor, assinatura e
`scanned_at` imutáveis depois de preenchidos e `file_key` imutável enquanto `AVAILABLE` (revisão da C2, AQ-05).

No collection, `V0617` acrescenta `dispute_evidence.creditor_message_document_id` (sem FK, índice único parcial): a
origem da evidência juntada.

Entidades com colunas cifradas usam `@DynamicUpdate`: a cifra é aleatória, e regravar a coluna sem mudança faria o
gatilho recusar (1897).

## 3. Portas

- `creditorrequest :: creditor` (`application.port.in.creditor.CreditorRequestUseCases`), só ator `CREDITOR`, credor
  sempre o do ator, usada só pelo `creditorportal`:
  - `disputeConversation(disputeId)` (`CREDITOR_PORTAL_OVERVIEW`): mensagens, `readOnly`, "a assessoria responde
    até", documentos com situação, `fromAgency` e `downloadable`. Autor visto pelo credor: "Você", "Seu time" (outra
    pessoa do credor) ou "Assessoria" com `authorName` = primeiro nome e inicial do último sobrenome de quem respondeu
    (`identity` `UserDisplayNames.shortNamesForCreditor`, saneado, até 40 caracteres; sem id nem e-mail; usuário
    desativado mantém a mesma forma — revisão da 1893).
  - `postDisputeMessage(disputeId, text, uploads, idempotencyKey)` (`CREDITOR_DISPUTE_RESPOND`).
  - `download(disputeId, documentId)`: só documento `AVAILABLE` da conversa do próprio credor; o documento enviado
    pela assessoria só para quem tem `CREDITOR_DISPUTE_RESPOND` (os demais recebem 404, o link fica oculto e a conversa
    não traz o nome original do arquivo, SEG-20261211-01);
    `FILE_DOWNLOADED` `origin=creditor_portal` com `direction` (`to_creditor`/`from_creditor`).
- `creditorrequest :: usecases` (`CreditorRequestDeskUseCases`, assessoria): `conversationOfDispute`, `reply`,
  `attachAsEvidence`, `search` (fila) e `openDocument`.
- Do collection, só `collection :: requests` (`DisputeRequestContexts`): `forCreditorRead`, `forCreditorPost` (com
  `FOR SHARE` na contestação), `forAgencyRead`, `forAgencyWork`, `openDisputesAssignedToCurrentUser` e
  `attachCreditorMessageDocument`. Outro credor → 404 com `SCOPE_DENIED`; inexistente ou sem pedido → o mesmo 404 sem
  `SCOPE_DENIED`; encerrada → 409 só depois de confirmada a visibilidade.
- Internas: `RequestContextPolicy` (só `DisputeContextPolicy`), `CreditorRequestQueries` (contagens, fila e pendência
  em SQL com o filtro de credores do ator).

## 4. API

| Rota | Quem | O quê |
| --- | --- | --- |
| `GET /api/creditor/v1/disputes/{id}/messages` | credor, `CREDITOR_PORTAL_OVERVIEW` | Conversa (limite de leitura `dispute_messages`, 60/min; `no-store`) |
| `POST /api/creditor/v1/disputes/{id}/messages` | credor, `CREDITOR_DISPUTE_RESPOND` | Multipart: `message` (JSON com `text`) e até 5 `files`; `Idempotency-Key` obrigatória; limitador `dispute_message` (10/min) depois da permissão |
| `GET /api/creditor/v1/disputes/{id}/messages/documents/{documentId}/content` | credor | Documento disponível (limite `dispute_message_download`, 20/min); `X-Content-SHA256`, nome neutro pelo tipo (`documento.pdf/png/jpg`, decisão 2070), `no-store` |
| `GET /api/v1/creditor-requests` | `DISPUTE_WORK`/`DISPUTE_MANAGE` | Fila: `situation` (`AWAITING`/`ANSWERED`/`CLOSED`), `creditorId`, `mine`, `overdue`; nunca o texto |
| `GET /api/v1/creditor-requests/disputes/{disputeId}` | idem, contestação no escopo | Conversa da contestação; `SENSITIVE_DATA_VIEWED` quando há mensagens |
| `POST /api/v1/creditor-requests/{requestId}/replies` | quem trabalha a contestação | Multipart: `message` (JSON com `text`, até 4.000) e até 5 `files` (10 MB cada); `Idempotency-Key` obrigatória; `ReplySizeFilter` (5 × 10 MB + 1 MiB, 413/411) |
| `POST /api/v1/creditor-requests/{requestId}/documents/{documentId}/attach` | quem trabalha a contestação | Juntada como evidência (idempotente; só documento do credor, senão 404; devedor anonimizado → 409) |
| `GET /api/v1/creditor-requests/{requestId}/documents/{documentId}/content` | leitor da conversa | Documento disponível; `FILE_DOWNLOADED` `origin=internal` |

Contrato do portal no snapshot `contracts/creditor-portal/dispute-messages.txt`. O `CreditorRequestSizeFilter` limita o
corpo por rota (mensagens: 5 × 10 MB + 1 MiB), e o Tomcat limita partes (`max-part-count: 25`: o maior envio legítimo
é a resposta interna do credor, 1 JSON + 20 evidências) (1894). O download interno manda `X-Content-Not-Scanned` quando
o documento foi liberado sem verificação de vírus; o autor da assessoria (`authorId`) só sai quando é USER.

## 5. Fluxos

**Envio do credor** (`CreditorRequestService`), nesta ordem (1898): contexto com `FOR SHARE` → `Idempotency-Key` →
texto normalizado (NFC; sem NUL, controles exceto `\n`/`\t` — inclusive os C1 —, caracteres de direção nem as marcas
U+061C/U+200E/U+200F) → documentos lidos (até 10 MB + 1, tipo pelo conteúdo, PDF ativo ou ilegível recusado) → hash do
pedido (HMAC `BlindIndex` do texto, finalidade `creditor_request.message_text`, mais o SHA-256 de cada documento; nunca
o SHA-256 sem chave do texto) → repetição devolve a conversa sem gastar teto nem gravar → documentos na quarentena
(`QUARANTINE`, nome neutro, SHA-256 conferido, apagados se a transação for desfeita) **fora da trava** → trava por
credor e trava compartilhada por devedor (advisory locks com `lock_timeout` de 3 s pelo `ShortLockWait`, decisão 1930: passou disso, 429
`creditor_request.busy` com `Retry-After: 3`) → devedor anonimizado → 409 `creditor_request.debtor_anonymized` →
idempotência relida sob a trava (a mesma chave ao mesmo tempo grava uma vez) → conversa (`PESSIMISTIC_WRITE`) → tetos
diários → mensagem, documentos e job de varredura na mesma transação → auditoria, evento de negócio e métrica. Arquivo
de envio repetido ou recusado sai depois do commit.

**Tetos** (1887, premissas [revisar]): por contestação e dia, 20 mensagens e 10 documentos; por conversa, 50
documentos; por credor e dia, 200 mensagens e 500 MB. Dia no fuso do negócio. Estouro: 429
`creditor_request.daily_limit` com `Retry-After` até a meia-noite. O evento `creditor_request.daily_limit` e a métrica
são gravados na mesma transação, que é confirmada (`noRollbackFor = LimitExceededException.class` no caso de uso e na
porta do portal; nada foi gravado antes do teto), sem abrir segunda conexão (SEG-20261205-77, 1898).

**"A assessoria responde até"** (1888): 2 dias úteis depois da mensagem do credor, com os feriados do calendário da
assessoria (`compliance :: usecases`). Só lembrete e "vencido".

**Varredura** (`creditorrequest.document_scan`, até 8 tentativas, payload só com o id; 1889): limpo, ou verificação
desligada (`NOT_SCANNED`, destacado nas telas) → `CREDITOR_REQUEST_DOCUMENT` e `AVAILABLE`; infectado → conteúdo
apagado, `REJECTED`, `MALWARE_DETECTED`; tentativas esgotadas → `FAILED` com o conteúdo apagado.

**Resposta da assessoria** (`CreditorRequestDeskService#reply`): `forAgencyWork` (sem responsável, quem responde
assume), contestação aberta (encerrada e conversa ainda não fechada pela reação → 409 `creditor_request.closed`,
SEG-20261205-81), conversa aberta; limpa o "aguardando a assessoria". Com documentos (revisão da 1893), nesta ordem:
`Idempotency-Key` (escopo `creditorrequest.reply`, por usuário; hash com o HMAC `BlindIndex` do texto, finalidade
`creditor_request.reply_text`, e o SHA-256 de cada documento) → documentos lidos e conferidos pela mesma quarentena do
envio do credor (`RequestDocumentIntake`) → repetição devolve a conversa → arquivos na quarentena → trava do devedor
(anonimizado → arquivos descartados e 409 `creditor_request.debtor_anonymized`) → trava curta do usuário (só com
arquivos) → conversa `FOR UPDATE` → tetos da assessoria (por contestação e dia, 10 documentos; por conversa, 50
documentos de cada lado; por usuário e dia, 100 documentos e 1 GB; estouro: 429 e evento
`CREDITOR_REQUEST_DAILY_LIMIT`, gravado mesmo com a recusa) → mensagem, documentos e varredura na mesma transação →
auditoria `message_answered` com ids, SHA-256 e tamanhos. Documento `NOT_SCANNED` é liberado com o aviso, como no envio
do credor (decisão 2067).

**Juntada** (1890, SEG-20261205-74): trava a conversa e o documento; já juntado → devolve a mesma evidência; não
`AVAILABLE` → 409; o stream e o SHA-256 vão ao collection, que exige quem trabalha, contestação aberta e o teto de
evidências, copia para `EVIDENCE` recalculando o hash (divergente → 409), refaz o sniff (tipo divergente → 409) e a
checagem de PDF ativo, e é idempotente pela origem. O collection nunca recebe o nome original: chave e
`dispute_evidence.file_name` com nome neutro (`documento-do-credor.pdf/png/jpg`), e a versão da contestação sobe
(1899, SEG-20261205-78). Nenhuma chave de armazenamento passa entre módulos.

**Reações** (`CreditorRequestEventListeners`, `TenantEventListener`, idempotentes):

| Consumidor | Evento | Efeito |
| --- | --- | --- |
| `creditorrequest.dispute-closed` | `DisputeStatusChanged` para `RESOLVED`/`WITHDRAWN` | Conversa `CLOSED`/`CONTEXT_CLOSED` (só leitura) |
| `creditorrequest.formal-request` | `DisputeCreditorRequested` (novo, `shared.events.collection`, sem texto) | Mensagem `SYSTEM`/`FORMAL_REQUEST_SENT`; sai da pendência |
| `creditorrequest.title-resumed` | `TitleStatusChanged` saindo de `SUSPENDED` (Portal 3) | `RESUMED:<motivo>` no pedido retomado guardado no título (§10.5) |
| `creditorrequest.case-hold-released` | `CaseCreditorHoldChanged` com `held = false` (Portal 3, decisão 1957) | `RESUMED:<motivo>` no pedido retomado guardado no caso (§10.5) |
| `creditorrequest.debtor-anonymized` | `DebtorAnonymized` | Marcador `anonymized_debtor` sob trava exclusiva do devedor (envios e respostas concorrentes esperam e são recusados); conversas do devedor travadas. Contestação (revisão da 1892): texto e documentos ficam, inclusive a cópia dos juntados; só os nomes de arquivo saem (`scope=DISPUTE`). Instrução: encerrada (`ANONYMIZED`), texto → nulo, documentos → `REMOVED` com o arquivo apagado, nomes esquecidos (`scope=INSTRUCTION`). A evidência juntada fica no collection (1899) |

## 6. Pendência e fila

Fonte `creditorrequest`, item `creditorrequest.dispute_messages` ("Mensagens do credor sem resposta"): conversas abertas
aguardando a assessoria, com o filtro de credores na SQL. A gestão (`DISPUTE_MANAGE`) conta todo o escopo; quem só tem
`DISPUTE_WORK` conta só as contestações sob sua responsabilidade. Um item abre `/cobranca/contestacoes/{id}` na âncora
`#mensagens-do-credor` (campo `fragment` do `PendingWorkItem`); vários abrem
`/pedidos-dos-credores?tema=DISPUTE_MESSAGE&situacao=AWAITING` (com `minhas=1` para quem não gerencia; o endereço antigo
`/cobranca/mensagens-dos-credores` redireciona para ele, decisão 1941). A fila "Mensagens nas contestações", na central
"Pedidos dos credores", mostra todo o escopo, com os filtros na URL (`situacao`, `credor`, `minhas`, `vencidas`), links para a
contestação na mesma âncora, e nunca o texto (1895, 1900).

## 7. Dados pessoais, auditoria, logs e métricas

- Texto e nome de arquivo cifrados (`EncryptedStringConverter`); nunca em log técnico, evento de negócio, métrica,
  mensagem de exceção ou problem detail. O nome do arquivo no armazenamento é neutro, e o exibido é saneado (1897).
- Auditoria (só ids, SHA-256, tamanhos, quantidades, direção): `creditor_request.message_sent` (ator `CREDITOR`),
  `creditor_request.message_answered`, `creditor_request.document_attached` (e, no collection,
  `dispute.creditor_document_attached`), `creditor_request.document_released`/`_infected`/`_failed`,
  `creditor_request.formal_request_recorded`, `creditor_request.closed`, `creditor_request.anonymized` (com `scope`,
  `textsKept`/`documentsKept`/`namesRemoved`), `creditor_request.retention_erased` (oculta em "Minha atividade").
- Leitura da conversa pela assessoria: `SENSITIVE_DATA_VIEWED` com `anonymizedDebtor` quando o devedor já foi
  anonimizado (decisão 2065).
- "Minha atividade" do credor: só `creditor_request.message_sent` (`DISPUTE_MESSAGE_SENT`).
- Eventos de negócio e métricas: [logs-e-metricas.md](../logs-e-metricas.md) (`creditor_request.*`,
  `creditor_requests.*`, sem dimensão de assessoria, credor ou pessoa).
- Nenhum caminho de IA lê este módulo (`ArchitectureTest.aiPathsNeverDependOnCreditorRequests`).

## 8. Telas

- Portal do credor: bloco "Mensagens à assessoria" na ficha da contestação (`creditor-dispute-messages.ts`): conversa, "a assessoria
  responde até", compositor (texto e até 5 documentos) só com `CREDITOR_DISPUTE_RESPOND`, só leitura depois do
  encerramento; download com conferência estrita do código de integridade. Recusas explicadas pelo `code` (teto diário
  sem dizer de quem é o teto, `busy`, encerrada, chave reutilizada, devedor anonimizado); a `Idempotency-Key` é
  renovada em qualquer 409 e quando o texto ou os arquivos mudam, e "Mensagem enviada." some quando o texto muda.
  A resposta aparece como "Assessoria · Ana S."; documento da assessoria com "Baixar" só para quem responde
  contestação (os demais veem a dica de quem baixa).
- Assessoria: bloco "Mensagens do credor" na ficha da contestação (`features/creditor-requests/dispute-creditor-messages.ts`,
  carrega à parte; âncora `#mensagens-do-credor`, que rola e foca o título), com o aviso de não copiar o relato do
  devedor (e de não anexar documento de saúde ou de outro devedor), "Responder" com até 5 documentos (confirmação
  "Enviar documentos ao credor" com os nomes) e "Juntar como evidência" (só nos documentos do credor); recusa de resposta ou juntada com alerta no bloco (409 recarrega a
  conversa; o texto digitado fica); download com estado e recarga no erro; documento juntado e removido pela
  anonimização mostra "Juntado como evidência" com o atalho para a evidência; fila "Mensagens dos credores"
  (`features/creditor-requests/creditor-requests-page.ts`, embutida na central `/pedidos-dos-credores` com
  `?tema=DISPUTE_MESSAGE`, §10.6).
- Texto só por interpolação, com `white-space: pre-wrap` (sem HTML, links automáticos ou markdown); os specs conferem.

## 9. Pendências e dívidas registradas

- **Retenção por prazo** (revisão das 1892/1893, [ADR 0022](../../arquitetura/adr/0022-conversa-da-contestacao-na-anonimizacao-e-retencao.md); atende a AQ-03): categoria `CREDITOR_REQUESTS` do `compliance`
  (padrão de 5 anos, de 1 a 10 anos, ajustável pela assessoria; V0517), lida pelo `CreditorRequestRetentionJob`
  (`creditorrequest.retention`, todo dia às 03:40, ShedLock, lotes de 200 pelo cursor `(closed_at, id)`, até 25 rodadas
  por tenant; a falha de um pedido não prende os demais). Vale para
  todos os pedidos encerrados do módulo (contestação e instruções), contando de `closed_at`: texto → nulo, documentos
  → `REMOVED` com o arquivo apagado, nomes esquecidos; auditoria `creditor_request.retention_erased` (na contestação, na trilha `dispute` com `requestId`), métrica
  `creditor_requests.retention.erased`, falha em `creditor_request.jobs.failures`. O prazo padrão é premissa a
  confirmar com o jurídico (SEG-20261205-75 pendente de aceite do responsável).
- **Retirar documento enviado** (assessoria ou credor): não entrou na revisão da 1893 (decisão 2068).
- **Leitura antecipada do título na suspensão na hora**: as portas do debt leem o título (entidade gerenciada) antes
  de o comando travar a linha; uma alteração assíncrona do título nesse intervalo faz o comando decidir sobre o estado
  antigo e falhar no flush com 409 "recarregue" (rollback completo, sem inconsistência). No caso já foi corrigido por
  projeção (decisão 1959); no título fica para uma mudança própria (projeção nas leituras de contexto do debt e IT de
  corrida).
- **AQ-05, colisão de nomes**: "pedido ao credor" é o pedido formal do collection; a conversa deste módulo também se
  chama `request`. Nas telas: "Solicitar ao credor" × "Mensagens do credor"/"Mensagens dos credores" (1900).
- **AQ-06, terceira cópia da quarentena** (respostas do credor no collection, evidências de reclamação, documentos das
  mensagens): candidata a um componente compartilhado em `shared` quando houver a quarta.
- Tetos e prazo da assessoria são premissas a calibrar (1887, 1888; no Portal 3, 1937 e 1938).
- **Protocolo da contestação** (`collection` `DisputeTexts.protocol`: os 8 primeiros caracteres hexadecimais do UUIDv7 da
  contestação): é a parte alta do instante de criação, então as contestações criadas no mesmo intervalo de ~65 s têm o
  mesmo protocolo, e ele é previsível pela data. Hoje só é exibido (não serve de busca nem de prova de posse). Fica
  para trocar pelo gerador aleatório das instruções (`RequestProtocol`, decisão 1939) — decisão 1948,
  SEG-20261207-64; não corrigido no Portal 3.
- **Mensagem já enfileirada e contato manual** não reavaliam a marca do credor no caso (SEG-20261207-63, decisão 1947).
- **Instruções de carteira ou de todo o credor** não têm devedor: a anonimização do devedor não alcança um dado
  pessoal digitado nelas apesar do aviso (SEG-20261207-65, decisão 1949); a retenção por prazo apaga depois do
  encerramento, mas uma instrução aberta não tem prazo.

## 10. Instruções do credor (Portal 3, ADR 0018)

### 10.1 Temas, locais e efeito

| Tema (`theme`, imutável) | Locais | Efeito (`effect`) | Quem trata na assessoria (`RequestRouting`, decisão 1940) |
| --- | --- | --- | --- |
| Suspender cobrança (`SUSPEND`) | título ou devedor na carteira: **na hora**, pela ficha do título (MFA); carteira ou todo o credor: pedido | `IMMEDIATE` / `OPERATIONAL` | título/caso: `CASE_MANAGE` e o responsável do caso (`CASE_WORK`), para o Ciente; carteira/credor: `PORTFOLIO_MANAGE` |
| Retomar cobrança (`RESUME`) | título, devedor, carteira ou credor | `OPERATIONAL` | título: `DEBT_TITLE_MANAGE`; caso: `CASE_MANAGE`; carteira/credor: `PORTFOLIO_MANAGE` |
| Informação (`INFORMATION`) | qualquer | `INFORMATION` | título/caso: `CASE_MANAGE` e o responsável; carteira/credor: `PORTFOLIO_MANAGE` |
| Situação do devedor (`DEBTOR_SITUATION`) | título ou devedor | `INFORMATION` | só `VULNERABILITY_SENSITIVE_VIEW` (Compliance), prazo de 1 dia útil (decisão 1938) |
| Outro (`OTHER`) | qualquer | `RULE` | triagem: `CREDITOR_REQUEST_MANAGE` |

Quem trata vê e age; o responsável do caso age nos pedidos dos seus casos; a triagem lê os temas que não são de
conformidade e reclassifica só entre `RESUME`, `INFORMATION` e `OTHER` (`routed_theme`), nunca para ou de
`DISPUTE_MESSAGE`, `SUSPEND` ou `DEBTOR_SITUATION` (auditoria `creditor_request.triaged` + mensagem do sistema
`RECLASSIFIED:<TEMA>`). "Situação do devedor" nunca aparece a outro perfil da assessoria nem, no portal, a outra pessoa
do credor além de quem enviou (LGPD art. 11).

### 10.2 Modelo (V2801, V2802)

Mesma `creditorrequest.request`: contextos `TITLE`, `CASE`, `PORTFOLIO`, `CREDITOR`; `context_reference` só na
contestação; colunas das instruções nulas na C2 — `protocol` (`PC-XXXX-XXXX`, Crockford base32 aleatório, único por
assessoria, nova tentativa na colisão; decisão 1939), `routed_theme`, `effect`, `stage` (`RECEIVED`/`IN_ANALYSIS`, só
aberto), `assignee_user_id`, `acknowledged_at/by` (uma vez), `reason_code` (motivo codificado da suspensão),
`effect_reference`, `title_id`, `case_id`; `closed_reason` + `COMPLETED`, `DECLINED`, `ACKNOWLEDGED`,
`IMMEDIATE_APPLIED`, `ANONYMIZED`. A suspensão imediata nasce `CLOSED`/`IMMEDIATE_APPLIED`, pendente de Ciente.
Situação para o credor derivada (`InstructionSituation`): Recebido, Em análise, Concluído, Recusado (motivo como
mensagem de texto cifrada) e Encerrado. Índices de fila, de Ciente e dos tetos (`effect = 'IMMEDIATE'`, por credor e
por pessoa). `request_guard()` nova: imutáveis da C2 + `protocol`, `effect`, `reason_code`, `title_id`, `case_id`;
nunca reabre; `routed_theme`, `stage` e responsável só com o pedido aberto. V2802: mensagens do sistema
`ACTION_APPLIED`, `RECLASSIFIED` e `SITUATION_CHANGED` com `system_code` (`TITLE_SUSPENDED:<motivo>`,
`CASE_SUSPENDED:<motivo>`, `IN_ANALYSIS`, `ACKNOWLEDGED`, `COMPLETED`, `DECLINED`, `RECLASSIFIED:<TEMA>`,
`RESUMED:<motivo>`), sem corpo; as telas traduzem o código (nunca o mostram). `CreditorInstructionGuardIT` confere os
gatilhos.

### 10.3 Portas

- `creditorrequest :: creditor` `CreditorInstructionUseCases`: `open` (texto + até 5 documentos pela quarentena da C2,
  agora em `RequestDocumentIntake`), `list` por aba (Aguardando você, Em andamento, Concluídos; "só os que eu
  enviei"), `detail`, `reply`, `download`, `similarOpen` (aviso de duplicado: mesmo tema e local em aberto),
  `awaitingYouCount` (contador "aguardando você" do menu do portal, decisão 1962), `prepareImmediate` e
  `recordImmediate` (ambos exigem a transação do chamador, `MANDATORY`).
- `CreditorInstructionDeskUseCases` (assessoria): `search`, `detail` (`SENSITIVE_DATA_VIEWED` no log de acesso),
  `take`, `acknowledge`, `complete` (referência do efeito ou resposta), `decline` (motivo; recusado em registro —
  Informação e Situação do devedor, 409 `creditor_request.acknowledge_instead`, decisão 1961), `reclassify` (devolve
  a ficha, ou vazio → 204 quando quem reclassificou deixa de ver o pedido; a reclassificação fica gravada, decisão
  1954), `openable` (`GET /{id}/openable`: só diz se o link para a ficha leva a algum lugar, sem log de acesso —
  usado pelo aviso do caso e pela ficha do título, decisão 1953), `reply` (com
  "pergunta ao credor": o credor responde em até 5 dias úteis, só lembrete; recusado em "Situação do devedor"),
  `openDocument`. A ficha devolve as ações permitidas (`TAKE`, `ACKNOWLEDGE`, `COMPLETE`, `DECLINE`, `REPLY`,
  `RECLASSIFY`, `RESUME_TITLE`, `RESUME_CASE`); a tela só mostra essas. "Informação" e "Situação do devedor" fecham
  com Ciente, nunca com Concluir (decisão 1942). As ações travam o pedido (`findByIdForUpdate`) antes da primeira
  leitura: a regra de quem age vale para o tema atual. O responsável do caso vê e age pelos casos **ativos** atribuídos
  a ele (`activeAssignedToCurrentUser`, no escopo de credores do usuário), sem teto de pedidos (decisão 1960).
- Leitura nos donos: `debt :: requests` (`TitleRequestContexts`: `forCreditor`, `forAgencyRead`, `forSystem`,
  `referencesOf` ≤ 50), `collection :: requests` (`CaseRequestContexts`: `forCreditorByTitle`, `forAgencyRead`,
  `forSystem`, `activeAssignedToCurrentUser`), `organization :: usecases` (carteira; outro credor → 404). Os
  contextos trazem os ids gravados no dono: pedido da suspensão em vigor e o do último retomado (decisão 1958).

### 10.4 Suspensão na hora

`POST /api/creditor/v1/titles/{titleId}/suspension` e `/case-suspension` (`Idempotency-Key`; `{reasonCode, note?,
code}`), orquestrada pelo `creditorportal` numa transação (`CreditorInstructionsPortalService`): `prepareImmediate`
(repetição → mesmo pedido sem MFA; travas por credor e por devedor com `ShortLockWait`; tetos de 10 por pessoa e 30
por credor por dia, decisão 1937, devolvidos como valor → a transação confirma o evento `creditor_request.daily_limit`
com `limit=title_suspensions|case_suspensions` e depois responde 429) → `requireCanSuspend`/`requireCanHold` (estado
e permissão no dono, sem gastar o MFA) → `stepUp.verify` (`TITLE_SUSPEND`/`CASE_SUSPEND`) → comando no dono (consome
o comprovante; título com origem `CREDITOR_PORTAL` e `status_reason` montado do código; caso com a marca do credor,
V0618, decisão 1934) → `recordImmediate`. Falha em qualquer passo desfaz tudo. Duas suspensões simultâneas do mesmo
título: uma vale, a outra recebe 409. Motivos (`CreditorSuspension.Reason`): negociação direta, pagamento em análise,
dívida em revisão, situação do devedor, decisão comercial, outro.

Correções das revisões (decisões 1955, 1958 e 1959):

- **Motivo sensível**: com "situação do devedor", observação → 422 `creditor_request.sensitive_note` no
  `prepareImmediate`, antes do MFA (não gasta o código); o `status_reason` do título e do caso fica neutro ("Suspenso
  a pedido do credor (portal)"); o relato vai pela instrução "Situação do devedor", que só o Compliance lê
  (SEG-20261207-66).
- **Efeito conferido no dono**: o comando grava o id do pedido (`debt_title.creditor_suspension_request_id`, com
  `creditor_suspended_at` e `creditor_suspension_reason`; `collection_case.creditor_hold_request_id`) e o
  `recordImmediate` confere pelas portas de leitura que o efeito deste pedido existe — sem ele, `IllegalStateException`
  e a transação é desfeita. O `Ticket` do passo 1 é opaco (interface com só o id; a implementação é privada do
  serviço): outro objeto → `IllegalArgumentException`.
- **Espera curta nos donos**: a linha do título (`findByIdForUpdate`) e a trava dos casos do devedor no collection
  esperam no máximo 3 s (`ShortLockWait`) → 429 `title.busy` / `case.busy` com `Retry-After: 3`, em vez de prender a
  conexão da sessão do credor atrás de um lote longo.

### 10.5 Retomada e reações

A assessoria retoma no dono, com motivo da lista fechada (`CREDITOR_ASKED`, `SITUATION_RESOLVED`,
`SUSPENDED_BY_MISTAKE`; `CREDITOR_SYSTEM` só pela integração — a assessoria que o envia recebe 422
`creditor_suspension.release_reason_invalid`, SEG-20261207-67, decisão 1956): título por `reactivate` (a V0330 guarda o
instante, o motivo e o pedido retomado), caso por `POST /api/v1/collection/cases/{id}/creditor-hold/release`
(`CASE_MANAGE`; a V0618 guarda o pedido retomado). O `creditorrequest` reage a `TitleStatusChanged` (saindo de
`SUSPENDED`) e a `CaseCreditorHoldChanged` (`held = false`; decisão 1957), lê a liberação no dono, acha o pedido pelo
id gravado (`creditor_released_request_id` / `creditor_hold_released_request_id`, não por data), trava a linha e só
então confere se já há `RESUMED`, gravando `RESUMED:<motivo>` no pedido de origem (idempotente; auditoria
`creditor_request.resumed`), que o credor lê como "A
assessoria retomou a cobrança: …" (decisão 1935). A ficha mostra "Retomar" (`RESUME_TITLE`/`RESUME_CASE`) só enquanto
o pedido é a suspensão em vigor: título suspenso pelo portal com este pedido de origem ou caso ativo com a marca deste
pedido (uma suspensão seguinte pela assessoria não reabre o atalho no pedido antigo). A anonimização do devedor encerra as instruções abertas dele
(`ANONYMIZED`) e apaga textos e documentos (a contestação, desde a revisão da 1892, mantém os dela).

### 10.6 Pendências, central e telas

Itens da fonte `creditorrequest` (quem vê pelo `RequestRouting`, filtro de credores na SQL):
`suspensions_to_acknowledge`, `resume_requests`, `information`, `debtor_situation`, `portfolio_suspension_requests` e
`triage`, além de `dispute_messages`. Um item abre `/pedidos-dos-credores/{id}`; vários, a central com o filtro.

- Assessoria: central "Pedidos dos credores" (`features/creditor-requests/creditor-requests-central.ts`,
  `/pedidos-dos-credores?tema=&local=&situacao=&credor=&minhas=&vencidas=`, item de menu próprio com as permissões da
  central), com as instruções (`creditor-instructions-list.ts`) e, em `?tema=DISPUTE_MESSAGE`, as mensagens nas
  contestações; ficha `/pedidos-dos-credores/:id` (`creditor-instruction-page.ts`) com a conversa, as ações devolvidas
  pelo servidor e o atalho (`app-config-link`) para retomar no título ou no caso, só com a permissão de destino. Na
  ficha do caso, aviso "Suspenso a pedido do credor" com o link para o pedido; retomada pelo diálogo de motivo
  (`shared/components/creditor-release-dialog`), também na ficha do título com origem no portal.
- Portal: "Meus pedidos" (`/credor/:slug/pedidos`, abas na URL), ficha do pedido, "Nova instrução"
  (`/credor/:slug/pedidos/novo`, `CREDITOR_REQUEST_SEND`; título e tema pela URL quando vem da ficha do título; aviso
  de duplicado e de não informar dados de devedores na carteira ou no credor) e, na ficha do título, "Suspender
  cobrança" (`CREDITOR_TITLE_SUSPEND`, só na situação que permite; aviso de acordo em vigor) e "Enviar instrução".
- Permissões: credor `CREDITOR_REQUEST_SEND` (Gestão, Financeiro, Jurídico) e `CREDITOR_TITLE_SUSPEND` (só Gestão);
  assessoria `CREDITOR_REQUEST_MANAGE` (Supervisor, Gestor, Administrador) — decisão 1936.

### 10.7 Auditoria, eventos e métricas

Auditoria: `creditor_request.opened` (`effect`), `.taken`, `.acknowledged`, `.completed`, `.declined`, `.triaged`,
`.message_answered`, `.instruction_message_sent`, `.resumed`, `.closed`; `debt_title.suspended` (origem,
`creditorRequestId`, instante do MFA); `collection_case.creditor_hold_placed`/`_released`. Eventos de negócio e
métricas em [logs-e-metricas.md](../logs-e-metricas.md) (`creditor_request.*`, `creditor_requests.*`); nunca o texto
do credor, o nome do devedor ou o credor como dimensão.

## 11. Ficha "Devedor" do portal do credor (08/12/2026; ADR 0020)

- `creditorrequest :: creditor` ganha `CreditorDebtorRequestQueries` (`CreditorDebtorRequestQueryService`,
  `JdbcCreditorDebtorRequestReader`): `timeline` com `REQUEST_OPENED` (faixa 510) — protocolo, tema, situação e se
  foi a própria pessoa, sem texto nem documentos — dos pedidos do devedor no credor do ator, de qualquer pessoa do
  time, exceto o tema "Situação do devedor", que só aparece para quem enviou (filtro no SQL e conferido de novo no
  serviço; decisões 1938 e 2011). Com o filtro de carteira, só os pedidos dos títulos do devedor naquela carteira
  (decisão 2010). Cada fato sai com dia, tipo (ordem única por faixa do dono), id estável e só campos da lista branca; o leitor recebe o devedor, o credor do ator, a carteira opcional, o período e o corte `until` (`shared.paging.TimelineQuery`) e devolve até página + 1 fatos depois da posição do cursor (`dia desc, tipo asc, id desc`).
