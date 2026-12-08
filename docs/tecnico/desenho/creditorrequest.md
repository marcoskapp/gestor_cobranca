# Módulo `creditorrequest` — pedidos e mensagens do credor

Arquitetura na [ADR 0016](../../arquitetura/adr/0016-modulo-creditorrequest-para-mensagens-do-credor.md); decisões
1885–1901 em [decisoes-autonomas.md](../../negocio/decisoes-autonomas.md); visão do produto em
[portal-credor-evolucao.md](../../negocio/portal-credor-evolucao.md) (H-C2/H-C3). Fase atual: **C2, mensagens do credor
na contestação**.

## 1. Escopo

A pessoa do credor escreve à assessoria pelo portal numa contestação que ela vê (regra 1423: a contestação teve pedido
formal ao credor) e que está aberta, com até 5 documentos. A assessoria lê na ficha da contestação, responde só com
texto e, quando o documento serve, junta-o como evidência. As mensagens não mudam a contestação, o título, a cobrança
nem o prazo do devedor (1886). O pedido formal ("Solicitar ao credor", collection §7.3) continua sendo o canal com
prazo e documentos da assessoria.

Fora da C2: outros contextos (pedidos sobre carteira, títulos ou prestação de contas), temas, protocolo, permissão
própria (`CREDITOR_REQUEST_MANAGE`), anexos na resposta da assessoria, retenção por prazo.

## 2. Modelo (V2800)

| Tabela | Conteúdo | Proteções |
| --- | --- | --- |
| `creditorrequest.request` | Conversa: `creditor_id` (do contexto, nunca do cliente), `context_type` (`DISPUTE`), `context_id`, `theme` (`DISPUTE_MESSAGE`), `debtor_id` (só para a anonimização, nunca exposto), `status` (`OPEN`/`CLOSED`, `closed_reason` `CONTEXT_CLOSED`), `awaiting_agency_since`, `agency_due_on`, `last_message_at`, `opened_by` | Uma aberta por contexto (`uq_request_open_context`); RLS; sem `delete` |
| `creditorrequest.request_message` | `sequence_number` por conversa, `kind` (`TEXT`/`FORMAL_REQUEST_SENT`), `author_type` (`CREDITOR`/`USER`/`SYSTEM`), `author_id`, `body_encrypted` (texto cifrado), `anonymized_at`, `formal_request_id` (sem FK), `creditor_id` (contagem diária) | Gatilho de imutabilidade com uma única exceção (anonimizar: texto → nulo); `update` só nas colunas anonimizáveis e de versão |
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
    até", documentos com situação. Autor visto pelo credor: "Você", "Seu time" (outra pessoa do credor) ou "Assessoria"
    (sem id, nome ou e-mail).
  - `postDisputeMessage(disputeId, text, uploads, idempotencyKey)` (`CREDITOR_DISPUTE_RESPOND`).
  - `download(disputeId, documentId)`: só documento `AVAILABLE` da conversa do próprio credor; `FILE_DOWNLOADED`
    `origin=creditor_portal`.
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
| `GET /api/creditor/v1/disputes/{id}/messages/documents/{documentId}/content` | credor | Documento disponível (limite `dispute_message_download`, 20/min); `X-Content-SHA256`, nome saneado, `no-store` |
| `GET /api/v1/creditor-requests` | `DISPUTE_WORK`/`DISPUTE_MANAGE` | Fila: `situation` (`AWAITING`/`ANSWERED`/`CLOSED`), `creditorId`, `mine`, `overdue`; nunca o texto |
| `GET /api/v1/creditor-requests/disputes/{disputeId}` | idem, contestação no escopo | Conversa da contestação; `SENSITIVE_DATA_VIEWED` quando há mensagens |
| `POST /api/v1/creditor-requests/{requestId}/replies` | quem trabalha a contestação | Resposta só texto (até 4.000) |
| `POST /api/v1/creditor-requests/{requestId}/documents/{documentId}/attach` | quem trabalha a contestação | Juntada como evidência (idempotente) |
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
SEG-20261205-81), conversa aberta, só texto; limpa o "aguardando a assessoria".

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
| `creditorrequest.debtor-anonymized` | `DebtorAnonymized` | Marcador `anonymized_debtor` sob trava exclusiva do devedor (envios concorrentes esperam e são recusados); conversas do devedor travadas; texto → nulo; documentos (inclusive a cópia dos juntados) → `REMOVED` com o arquivo apagado; a evidência juntada fica no collection; nomes esquecidos (1892, 1899) |

## 6. Pendência e fila

Fonte `creditorrequest`, item `creditorrequest.dispute_messages` ("Mensagens do credor sem resposta"): conversas abertas
aguardando a assessoria, com o filtro de credores na SQL. A gestão (`DISPUTE_MANAGE`) conta todo o escopo; quem só tem
`DISPUTE_WORK` conta só as contestações sob sua responsabilidade. Um item abre `/cobranca/contestacoes/{id}` na âncora
`#mensagens-do-credor` (campo `fragment` do `PendingWorkItem`); vários abrem
`/cobranca/mensagens-dos-credores?situacao=AWAITING` (com `minhas=1` para quem não gerencia). A fila "Mensagens dos
credores" mostra todo o escopo, com os filtros na URL (`situacao`, `credor`, `minhas`, `vencidas`), links para a
contestação na mesma âncora, e nunca o texto (1895, 1900).

## 7. Dados pessoais, auditoria, logs e métricas

- Texto e nome de arquivo cifrados (`EncryptedStringConverter`); nunca em log técnico, evento de negócio, métrica,
  mensagem de exceção ou problem detail. O nome do arquivo no armazenamento é neutro, e o exibido é saneado (1897).
- Auditoria (só ids, SHA-256, tamanhos, quantidades, direção): `creditor_request.message_sent` (ator `CREDITOR`),
  `creditor_request.message_answered`, `creditor_request.document_attached` (e, no collection,
  `dispute.creditor_document_attached`), `creditor_request.document_released`/`_infected`/`_failed`,
  `creditor_request.formal_request_recorded`, `creditor_request.closed`, `creditor_request.anonymized`.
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
- Assessoria: bloco "Mensagens do credor" na ficha da contestação (`features/creditor-requests/dispute-creditor-messages.ts`,
  carrega à parte; âncora `#mensagens-do-credor`, que rola e foca o título), com o aviso de não copiar o relato do
  devedor, "Responder" e "Juntar como evidência"; recusa de resposta ou juntada com alerta no bloco (409 recarrega a
  conversa; o texto digitado fica); download com estado e recarga no erro; documento juntado e removido pela
  anonimização mostra "Juntado como evidência" com o atalho para a evidência; fila "Mensagens dos credores"
  (`features/creditor-requests/creditor-requests-page.ts`, `/cobranca/mensagens-dos-credores`, menu Cobrança).
- Texto só por interpolação, com `white-space: pre-wrap` (sem HTML, links automáticos ou markdown); os specs conferem.

## 9. Pendências e dívidas registradas

- **Retenção por prazo** das conversas: pendente do jurídico; nenhuma categoria criada (SEG-20261205-75 fica parcial).
- **AQ-05, colisão de nomes**: "pedido ao credor" é o pedido formal do collection; a conversa deste módulo também se
  chama `request`. Nas telas: "Solicitar ao credor" × "Mensagens do credor"/"Mensagens dos credores" (1900).
- **AQ-06, terceira cópia da quarentena** (respostas do credor no collection, evidências de reclamação, documentos das
  mensagens): candidata a um componente compartilhado em `shared` quando houver a quarta.
- Tetos e prazo da assessoria são premissas a calibrar (1887, 1888).
