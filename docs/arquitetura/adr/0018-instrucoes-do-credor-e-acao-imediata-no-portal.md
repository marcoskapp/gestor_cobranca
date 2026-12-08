# ADR-0018 — Instruções do credor no `creditorrequest` e ação imediata orquestrada pelo `creditorportal` com comandos `:: creditor` nos donos

**Situação.** Aceita (07/12/2026); revisada antes da publicação na `master` pelas correções das revisões (itens 4 e 6;
decisões 1957 e 1958). Portal 3, corte mínimo
([portal-credor-evolucao.md](../../negocio/portal-credor-evolucao.md) §4, D15–D18, H-P3.1–3); decisões 1934–1949;
riscos SEG-20261205-68 e SEG-20261207-63 a -65. Amplia a [ADR 0016](0016-modulo-creditorrequest-para-mensagens-do-credor.md)
(o `creditorrequest` passa a ter outros contextos além da contestação) e a
[ADR 0017](0017-consulta-de-titulos-no-portal-do-credor.md) (as portas `:: creditor` passam a ter comandos, não só
leituras).

**Contexto.** A pessoa do credor passa a mandar instruções à assessoria pelo portal: suspender a cobrança (na hora, no
título ou no devedor da carteira; como pedido, na carteira ou em todo o credor), retomar a cobrança, informar algo,
avisar uma situação do devedor (falecimento, recuperação judicial, superendividamento, vulnerabilidade — dado sensível,
LGPD art. 11) ou outro assunto. A suspensão na hora muda o título (debt) ou o caso (collection); as demais viram um
pedido que a assessoria trata numa central com prazo, responsável e conversa. A suspensão é a primeira ação do credor
que muda a cobrança: uma sessão tomada suspenderia a carteira título a título (SEG-20261205-68).

**Decisão.**

1. **Instruções na mesma tabela das mensagens da contestação** (`creditorrequest.request`, V2801/V2802): contextos
   `TITLE`, `CASE`, `PORTFOLIO` e `CREDITOR` ao lado de `DISPUTE`; o tema escolhido pelo credor (`theme`) é imutável e a
   triagem muda só `routed_theme`; colunas novas nulas na C2 (`protocol`, `effect`, `stage`, `assignee_user_id`,
   `acknowledged_at/by`, `reason_code`, `effect_reference`, `title_id`, `case_id`) com `check` de coerência; a situação
   vista pelo credor é derivada (`status` + `stage` + `closed_reason`), sem coluna nova de situação; o gatilho
   `request_guard()` ganha os imutáveis novos, nunca reabre e grava o Ciente uma vez. A semântica da C2 não muda
   (`CreditorDisputeMessagesIT` passa sem mudança).
2. **Contexto lido no dono por portas de leitura próprias**: `debt :: requests` (`TitleRequestContexts`) e a
   ampliação de `collection :: requests` (`CaseRequestContexts`), declaradas só pelo `creditorrequest`
   (`ArchitectureTest.onlyCreditorRequestUsesTitleRequestContexts`); a carteira vem de `organization :: usecases`. O
   número do título não é copiado: é lido na hora, em lote de até 50, e o titular anonimizado vira "Título
   indisponível".
3. **Quem vê e quem age por uma função pura** (`RequestRouting`: tema encaminhado × local → permissões e
   "responsável do caso"), usada pela fila (a SQL recebe arrays de pares), pela pendência e pela ficha. "Situação do
   devedor" só com `VULNERABILITY_SENSITIVE_VIEW` (Compliance); a triagem (`CREDITOR_REQUEST_MANAGE`) nunca vê os temas
   de conformidade.
4. **Ação imediata orquestrada pelo `creditorportal` numa transação só** (padrão de
   `CreditorPaymentPortalService.report`): (1) `creditorrequest :: creditor` `prepareImmediate` — repetição pela
   `Idempotency-Key` devolve o pedido sem MFA nem efeito; travas por credor e por devedor com espera curta
   (`ShortLockWait`, decisão 1930); tetos por pessoa e por credor contados na tabela sob a trava e devolvidos como
   **valor** (o portal confirma a transação com o evento do teto e só depois responde 429); (2) conferência no dono sem
   efeito (`requireCanSuspend`/`requireCanHold`), antes de gastar a tentativa do MFA; (3) `identity :: creditor`
   `stepUp.verify` com `TITLE_SUSPEND`/`CASE_SUSPEND`; (4) **comando no dono** — `debt :: creditor`
   `CreditorTitleCommands.suspend` ou `collection :: creditor` `CreditorCaseCommands.placeCreditorHold` — que consome o
   comprovante, trava a linha e audita; (5) `recordImmediate`: o pedido nasce `CLOSED`/`IMMEDIATE_APPLIED` com o
   protocolo e a mensagem do sistema. O pedido existe se e só se o efeito foi gravado. *Emenda (decisões 1958 e
   1959):* o dono grava o id do pedido de origem (`debt_title.creditor_suspension_request_id`,
   `collection_case.creditor_hold_request_id`) e o `recordImmediate` confere esse efeito pelas portas de leitura antes de
   registrar (sem ele, a transação é desfeita); o `Ticket` do passo 1 é opaco (só o id) e só a implementação do
   `creditorrequest` o aceita de volta; `prepareImmediate` e `recordImmediate` exigem a transação do portal
   (`MANDATORY`); o comando do dono trava o título ou o devedor com espera curta (429 `title.busy` / `case.busy`).
5. **Marca própria do credor no caso** (`collection_case.creditor_hold_*`, V0618), separada da retenção `SUSPENDED`
   da assessoria e da fase jurídica: sobrevive a elas, deixa o caso inelegível (`CREDITOR_SUSPENDED`, fora da fila e da
   régua) e só sai pela retomada da assessoria (`CASE_MANAGE`, motivo da lista fechada). No título, a retomada da
   suspensão com origem `CREDITOR_PORTAL` passa a exigir motivo (V0330).
6. **Retomada avisada ao credor** — *emendado pela decisão 1957*: no título, o `creditorrequest` reage a
   `TitleStatusChanged` (já existente); no caso, a **`CaseCreditorHoldChanged`** (`shared.events.collection`, novo: só
   ids e o sentido `held`), publicado sempre que a marca do credor é posta ou retirada — o `CaseStatusChanged` só anuncia
   mudança de status ou de elegibilidade (decisão 35) e não saía quando o caso já estava inelegível por outro motivo,
   e forçá-lo confundia os demais consumidores. A reação lê a liberação no dono (`forSystem`), acha o pedido pelo id
   gravado no dono (`creditor_released_request_id` / `creditor_hold_released_request_id`, decisão 1958), trava a linha e
   só então confere se a mensagem `RESUMED:<motivo>` já existe. O `campaign` também consome o evento novo para a pausa
   `CREDITOR_SUSPENDED`.
7. **O `suspend` genérico recusa o ator do credor** (403): a única porta do credor para suspender é o comando do dono
   (`ArchitectureTest.onlyTheCreditorCommandSuspendsAtTheCreditorRequest`). Uma chamada, um alvo; sem lote e sem
   carteira inteira na hora.

**Alternativas rejeitadas.**

- **Suspender por evento** (o `creditorrequest` publica, debt e collection reagem): rejeitada — o pedido nasceria
  "Concluído" antes de o efeito existir, o MFA não seria consumido no dono e a falha viraria inconsistência silenciosa.
- **O `creditorrequest` chamando os comandos dos donos**: rejeitada — o módulo passaria a depender de debt e
  collection para escrever (sobe no grafo) e a servir a ação do credor, que é do portal (ADR 0011).
- **Usar a retenção `SUSPENDED` ou a restrição `CREDITOR_REQUEST` para o caso**: rejeitada — a retenção se perde na
  entrada e na saída do jurídico e na retenção da assessoria; a marca própria não.
- **Módulo novo para as instruções**: rejeitada — duplicaria a conversa, os documentos em quarentena, a anonimização, a
  pendência e o prazo da assessoria que a C2 já tem.
- **Tetos em memória ou `count` sem trava**: rejeitada — com N instâncias o teto vira N vezes e duas chamadas no
  limite passariam (mesmo motivo da ADR 0017).

**Consequências.**

- Portas novas: `debt :: requests`, `debt :: creditor` (comando), `collection :: creditor` (comando) e a ampliação de
  `collection :: requests`; o `creditorrequest` passa a declarar `debt :: requests` e `organization :: usecases`.
- Migrations `collection/V0618`, `debt/V0330`, `creditorrequest/V2801` e `V2802`.
- Evento novo `CaseCreditorHoldChanged` (emenda do item 6, decisão 1957), consumido pelo `campaign` e pelo
  `creditorrequest`.
- Permissões novas: `CREDITOR_REQUEST_SEND` e `CREDITOR_TITLE_SUSPEND` (credor) e `CREDITOR_REQUEST_MANAGE`
  (assessoria); propósitos de MFA `TITLE_SUSPEND` e `CASE_SUSPEND`.
- A fila "Mensagens dos credores" vira a central "Pedidos dos credores" (`/pedidos-dos-credores`), com o endereço
  antigo redirecionado para o filtro das mensagens nas contestações.
- Um alarme novo (`creditor-immediate-suspensions`) e dois tetos novos no `creditor-daily-limit`. Sem custo nem serviço
  AWS novo.
- Testes: `RequestRoutingTest`, `CollectionCaseTest`, `CreditorCaseHoldTest`, `CreditorInstructionsPortalIT`
  (isolamento, MFA errado e repetido, perfil sem permissão, tetos concorrentes, idempotência, atomicidade com falha no
  último passo, duas suspensões simultâneas do mesmo título, marca do caso atravessando o jurídico) e
  `CreditorInstructionGuardIT` (gatilhos da V2801/V2802).
