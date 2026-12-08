# Desenho — Minhas pendências (work inbox)

Pedido do responsável: *"apresentar ao usuário logado o que ele pode fazer (itens pendentes), como por exemplo a aprovação de pagamentos… um dashboard operacional linkável, que leva o usuário até a ação que pode ser executada"*. Padrão de mercado adotado: **work inbox** ("Minhas pendências") — contagens por tipo de pendência, com destaque de prazo e link direto para a tela de ação já filtrada.

## 1. Visão geral

```
 Angular (aba)                                       Backend
 ┌──────────────────────────┐   GET /api/v1/me/pending-work   ┌─────────────────────────────────────────┐
 │ PendingWorkStore (única) │ ──────────────────────────────► │ pendingwork: PendingWorkService          │
 │  ├ indicador (barra sup.)│   60 s, pausa com aba oculta    │  ├ fontes que se aplicam às permissões   │
 │  ├ "Suas pendências"     │ ◄────────────────────────────── │  ├ executor limitado (4) + tempo máx 2 s │
 │  └ /pendencias           │   itens + indisponíveis          │  └ observação diária (log de negócio)    │
 └──────────────────────────┘                                  └──────┬──────────────────────────────────┘
                                                                      │ List<PendingWorkSource> (injeção)
              shared.pendingwork.PendingWorkSource ◄── implementado por payment, negotiation, ingestion,
                                                       settlement, incentive, compliance, collection,
                                                       communication, legal, assistant, scoring
```

- **Contrato no kernel** (`shared.pendingwork`): `PendingWorkSource` (`id`, `label`, `appliesTo(actor)`, `pendingFor(request)`), `PendingWorkItem` (tipo estável, rótulo, orientação, contagens, rota, filtro e, opcional, a âncora da seção na tela de destino — `fragment`, decisão 1900), `PendingWorkCount`, `PendingWorkSeverity`, `PendingWorkRequest` (mesmo "agora" e mesma data de negócio para todas as fontes) e `PendingWorkRows` (leitura padronizada de uma linha de contagem JDBC). É linguagem publicada, como os eventos de integração.
- **Fonte em cada módulo dono**: `application/service/<Modulo>PendingWork` (regra de visibilidade e destino) + porta `application/port/out/<Modulo>PendingWorkQueries` + adaptador `infrastructure/persistence/Jdbc<Modulo>PendingWorkQueries` (contagem indexada, RLS da transação). Quando a tela de destino já tem a regra em Java (fila de aprovação de propostas por alçada), a fonte reutiliza o mesmo componente (`ProposalApprovalQueue`).
- **Agregador** (`pendingwork`, dependências: só `shared`): não conhece os módulos; recebe as implementações por injeção. Uma fonte nova não altera o agregador nem o grafo.

## 2. Itens (fontes implementadas)

| Tipo | Quem vê (permissão) | Regra (visibilidade, segregação) | Prazo / severidade | Destino |
| --- | --- | --- | --- | --- |
| `payment.external_review` | `PAYMENT_REVIEW` | pagamento externo `INFORMED` no escopo; **quem informou não vê** | sem prazo; idade desde `informed_at` | `/pagamentos/aprovacoes` |
| `payment.divergences` | `RECONCILIATION_MANAGE` | divergência `OPEN` no escopo (sem credor: só com todos os credores) | idade | `/pagamentos/divergencias?situacao=OPEN` |
| `negotiation.proposal_approval` | `NEGOTIATION_APPROVE` | fila de aprovação: escopo, **alçada do aprovador para o credor**, exclui as próprias | validade da proposta | `/negociacao/aprovacoes` (1 item: a proposta) |
| `negotiation.proposal_acceptance` | `AGREEMENT_FORMALIZE` | propostas **do próprio usuário** aprovadas aguardando aceite | validade | `/negociacao/propostas?situacao=APPROVED&autor=MINE` |
| `negotiation.agreement_formalization` | `AGREEMENT_FORMALIZE` | propostas do próprio usuário aceitas aguardando formalização | validade | `…?situacao=ACCEPTED&autor=MINE` |
| `ingestion.review_approval` | `IMPORT_APPROVE` | conferência `AWAITING_APPROVAL` no escopo; **nem quem criou nem quem pediu a efetivação** | idade desde o pedido | `/importacao` (1 item: a conferência) |
| `ingestion.review_alerts` | `IMPORT_EXECUTE` | conferências abertas **do usuário** com alertas de valor sem decisão | idade | idem |
| `settlement.statement_review` | `SETTLEMENT_CLOSE` | demonstrativo `CALCULATED` no escopo | idade | `/prestacao-de-contas/demonstrativos?situacao=CALCULATED` |
| `settlement.statement_approval` | `SETTLEMENT_APPROVE` | `REVIEWED`; **não calculou nem pediu ajuste aplicado**; sem ajuste pendente | idade | `…?situacao=REVIEWED` |
| `settlement.adjustment_approval` | `SETTLEMENT_APPROVE` | ajuste `PENDING_SECOND_APPROVAL` pedido por outra pessoa | idade | demonstrativos (1 item: o demonstrativo) |
| `incentive.statement_approval` | `COMMISSION_STATEMENT_APPROVE` | extrato `CALCULATED/ADJUSTED`; não é o beneficiário, não fechou o período, não ajustou nem resolveu contestação; sem contestação aberta nem ajuste pendente | idade | `/remuneracao/extratos` |
| `incentive.statement_disputes` | `COMMISSION_STATEMENT_MANAGE` | contestação `OPEN` aberta por outra pessoa | idade | `…?situacao=DISPUTED` |
| `incentive.adjustment_approval` | `COMMISSION_STATEMENT_MANAGE` | ajuste pendente pedido por outra pessoa, fora do próprio extrato | idade | extratos |
| `incentive.tier_review` | `TIER_REVIEW` | rodada da classificação de desempenho `PROPOSED` (no máximo uma); vence no prazo de revisão (dias úteis) | prazo de revisão | `/remuneracao/classificacao?rodada=<id>` |
| `compliance.data_subject_requests` | `DATA_SUBJECT_REQUEST_MANAGE` + todos os credores | solicitação aberta com prazo legal até o fim da janela | prazo legal (`due_at`) | `/compliance/solicitacoes-titulares[?vencidas=true]` |
| `ingestion.blocked_batches` | `IMPORT_EXECUTE` (credor do lote no escopo) | lote bloqueado por titular anonimizado sem o pedido de novo arquivo registrado (importacao.md §8.2) | — (sem prazo; idade pelo bloqueio mais antigo) | `/importacao?bloqueados=true` (um só: `/importacao/{id}`) |
| `compliance.creditor_erasure_notices` | `DATA_SUBJECT_REQUEST_MANAGE` + todos os credores | aviso ao credor da anonimização sem registro de envio (conformidade.md §9) | — (sem prazo; idade pelo mais antigo) | `/compliance/avisos-credores?situacao=PENDING` (um só: `/compliance/avisos-credores/{id}`) |
| `compliance.erased_subject_returns` | `DATA_SUBJECT_REQUEST_MANAGE` + todos os credores | solicitação de eliminação com tentativa de retorno do titular (carga ou cadastro) ainda sem revisão (conformidade.md §10.3) | — (sem prazo; idade pela tentativa mais antiga) | `/compliance/solicitacoes-titulares?retorno=pendente` (uma só: `/compliance/solicitacoes-titulares/{id}`) |
| `compliance.vulnerability_suggestions` | `VULNERABILITY_REGISTER` ou `VULNERABILITY_MANAGE` (credor da sugestão no escopo) | sugestão de marcador do assistente pendente | — (sem prazo; idade pela mais antiga) | `/compliance/vulnerabilidade?aba=sugestoes` |
| `complaint.mine_due` | `COMPLAINT_MANAGE` | reclamação do próprio responsável aguardando resposta, com o aviso do canal iniciado ou vencida | prazo da reclamação | `/compliance/reclamacoes?responsavel=me&prazo=soon` |
| `complaint.unassigned_due` | `COMPLAINT_MANAGE` | idem, sem responsável | prazo da reclamação | `/compliance/reclamacoes?sem-responsavel=1&prazo=soon` |
| `debt.amount_adjustment_approvals` | `TITLE_AMOUNT_APPROVE` | correções de valor `PENDING_APPROVAL` pedidas por **outra pessoa**, no escopo | idade | `/titulos/correcoes-de-valor?aba=aprovacoes` (1 item: o título) |
| `debt.amount_threshold_proposal` | `TITLE_AMOUNT_APPROVE` + todos os credores | aumento do limite de correção de valor proposto por **outra pessoa**, aguardando confirmação | idade | `/titulos/correcoes-de-valor?aba=limite` |
| `debt.company_registry_alerts` | `DEBTOR_MANAGE` ou `DEBT_TITLE_MANAGE`, com `DEBTOR_QUALIFY_VIEW` | alertas da Receita abertos de devedor com título em cobrança no escopo (título ou coobrigação), fora os de insolvência já no marcador (debt.md §17.2) | — (sem prazo; idade pelo mais antigo) | `/devedores/alertas-receita` (um só: `/devedores/{id}`) |
| `debt.amount_divergences` | `TITLE_AMOUNT_ADJUST` | divergências `OPEN` entre o valor corrigido e a carga do credor, no escopo | idade | `/titulos/correcoes-de-valor?aba=divergencias` (1 item: o título) |
| `collection.callbacks_due` | `CASE_WORK` ou `TASK_MANAGE` | retornos **atribuídos ao usuário** pendentes até o fim do dia e perdidos dos últimos 30 dias | horário do retorno | `/cobranca/agenda?periodo=late|today` (1 item: o caso) |
| `collection.disputes_mine` | `DISPUTE_WORK` ou `DISPUTE_MANAGE` | contestações abertas/em análise **sob responsabilidade do usuário** com o prazo mais próximo (interno ou de resposta) até o fim da janela | prazo mais próximo | `/cobranca/contestacoes?responsavel=me` (1 item: a contestação) |
| `collection.disputes_due` | `DISPUTE_MANAGE` | supervisão: contestações abertas/em análise no escopo **sem responsável** ou com prazo (interno ou de resposta) vencido | prazo mais próximo | `/cobranca/contestacoes?responsavel=supervisao` |
| `collection.dispute_debtor_notices` | `DISPUTE_WORK` ou `DISPUTE_MANAGE` | resolvidas com resposta ao devedor pendente (do usuário; gestão: todas do escopo) | idade | `/cobranca/contestacoes?situacao=RESOLVED&resposta-pendente=1[&responsavel=me]` |
| `collection.dispute_adjustments` | `DISPUTE_WORK` ou `DISPUTE_MANAGE` | resolvidas com ajuste no título pendente (do usuário; gestão: todas do escopo) | idade | `/cobranca/contestacoes?situacao=RESOLVED&ajuste-pendente=1[&responsavel=me]` |
| `collection.dispute_mail_replies` | `DISPUTE_WORK` ou `DISPUTE_MANAGE` | respostas do credor por e-mail aguardando a confirmação da posição (das contestações do usuário; gestão: todas do escopo) | idade desde o recebimento | `/cobranca/contestacoes?email-pendente=1[&responsavel=me]` (1 contestação: a página dela) |
| `collection.dispute_return_reported` | `DISPUTE_WORK` ou `DISPUTE_MANAGE` | recebimento do produto informado pelo credor no portal a confirmar (aberto e da espera atual; das contestações do usuário; gestão: todas do escopo) | idade desde a informação | `/cobranca/contestacoes?devolucao-informada=1` (`&responsavel=me` fora da gestão) |
| `creditorrequest.dispute_messages` (fonte `creditorrequest`, "Pedidos dos credores") | `DISPUTE_WORK` ou `DISPUTE_MANAGE` | mensagens do credor pelo portal sem resposta da assessoria (conversa aberta aguardando; filtro de credores na SQL; das contestações abertas **sob responsabilidade do usuário**; gestão: todas do escopo; decisão 1895) | vencida = além do "a assessoria responde até" (2 dias úteis) | `/pedidos-dos-credores?tema=DISPUTE_MESSAGE&situacao=AWAITING` (`&minhas=1` fora da gestão; o endereço antigo redireciona, decisão 1941); um item abre `/cobranca/contestacoes/{id}#mensagens-do-credor` (campo `fragment`, decisão 1900) |
| `creditorrequest.suspensions_to_acknowledge` | `CASE_MANAGE`, ou `CASE_WORK` como responsável do caso | suspensões na hora pelo credor (título ou devedor) sem "Ciente" (Portal 3, decisão 1940) | idade | `/pedidos-dos-credores?tema=SUSPEND&situacao=TO_ACKNOWLEDGE`; um item abre `/pedidos-dos-credores/{id}` |
| `creditorrequest.resume_requests` | `DEBT_TITLE_MANAGE` (título), `CASE_MANAGE` (devedor), `PORTFOLIO_MANAGE` (carteira/credor) | pedidos de retomada abertos | vencida = além do prazo da assessoria (2 dias úteis) | `/pedidos-dos-credores?tema=RESUME&situacao=OPEN` |
| `creditorrequest.information` | `CASE_MANAGE` ou o responsável do caso (título/devedor); `PORTFOLIO_MANAGE` (carteira/credor) | informações do credor sem "Ciente" | idem | `/pedidos-dos-credores?tema=INFORMATION&situacao=OPEN` |
| `creditorrequest.debtor_situation` | `VULNERABILITY_SENSITIVE_VIEW` | situação do devedor informada pelo credor sem "Ciente" (dado sensível; decisão 1938) | vencida = além de 1 dia útil | `/pedidos-dos-credores?tema=DEBTOR_SITUATION&situacao=OPEN` |
| `creditorrequest.portfolio_suspension_requests` | `PORTFOLIO_MANAGE` | pedidos de suspensão da carteira ou de todo o credor | vencida = além de 2 dias úteis | `/pedidos-dos-credores?tema=SUSPEND&situacao=OPEN` |
| `creditorrequest.triage` | `CREDITOR_REQUEST_MANAGE` | pedidos "Outro" a classificar | idem | `/pedidos-dos-credores?tema=OTHER&situacao=OPEN` |
| `collection.dispute_mail_quarantine` | `DISPUTE_MANAGE` | e-mails do credor em quarentena no escopo (remetente, autenticação, vírus, limites) | idade desde o recebimento | `/cobranca/contestacoes/configuracao?aba=emails` |
| `communication.my_conversations` | `INBOX_VIEW` | conversas **do usuário** aguardando resposta | vencida = além do limite do SLA de primeira resposta do canal | `/conversas?aba=mine&aguardando=true` |
| `communication.queue_conversations` | `INBOX_VIEW` | conversas na fila (dono fila/nenhum) aguardando, no escopo | idem | `/conversas?aba=queue&aguardando=true` |
| `communication.template_approval` | `TEMPLATE_MANAGE` | rascunhos aguardando decisão do provedor ou aprovados sem publicar (template da assessoria: só com todos os credores) | idade | `/conversas/templates?situacao=DRAFT` |
| `legal.deadlines_due` | `LEGAL_MANAGE` | prazos pendentes até o fim da janela sob responsabilidade do usuário (do prazo ou, sem ele, do caso); escritório parceiro: só casos do seu escritório | `due_date` | `/juridico` (1 item: o caso) |
| `assistant.turn_reviews` | `ASSISTANT_REVIEW` | turnos sorteados para revisão sem avaliação, no escopo | idade | `/assistente/revisao` |
| `scoring.challenger_decision` | `SCORING_MANAGE` + todos os credores | desafiante validado; **quem treinou não vê** | idade | `/score/modelos/:id` |

Severidade: `OVERDUE` (algum item vencido), `DUE_TODAY` (algum vence hoje), `NORMAL`. A **janela "perto do prazo"** (`app.pending-work.due-soon-days`, 3 dias corridos) vale para as fontes que só listam o que vence em breve (solicitações de titulares, contestações, prazos jurídicos). Aprovações sem prazo são `NORMAL` e mostram a idade do item mais antigo. Com **um único item** e id conhecido, o link abre o próprio item.

### 2.1 Candidatas não implementadas

| Candidata | Motivo |
| --- | --- |
| Tabulação obrigatória pendente na telefonia | A estação já abre a tabulação no pós-atendimento e o job `TabulationDeadlineJob` tabula automaticamente em 15 min: com atualização de 60 s o item seria ruído e duplicaria o fluxo da estação. |
| Rascunhos do assistente no modo copiloto | Aparecem dentro da conversa do operador, que já está em `communication.my_conversations`. |
| Autorização do credor para indicação ao jurídico (`LEGAL_AUTHORIZE`) | Não estava entre as candidatas; a fila existe no painel jurídico. Próximo candidato natural. |
| Pedidos do portal que fogem da autonegociação | Viram conversa na fila humana (`HandoffRequested`) e entram em `communication.queue_conversations`. |
| Fila por equipe nas conversas | O `communication` não conhece a composição das equipes (depende só de `collection`); a fila mostrada é a do escopo de credores, igual à aba "Fila" da caixa de entrada. |

## 3. Desempenho e resiliência

- Cada fonte roda em **transação somente leitura própria** (`TenantExecution.callAsReadOnly`, com o mesmo ator), com `statement_timeout` local igual a `app.pending-work.timeout` (2 s): consulta lenta é interrompida no banco, não só abandonada.
- **Executor limitado** (`pendingWorkExecutor`, 4 threads por instância, fila 500, recusa explícita): a tela inicial de muitos usuários não esgota o pool de conexões. Fonte recusada volta como `BUSY`.
- O agregador espera no máximo o tempo limite pelo conjunto; fonte que falha (`ERROR`), estoura o tempo (`TIMEOUT`, tarefa cancelada) ou é recusada (`BUSY`) vai para `unavailable` e as demais seguem na resposta.
- Contagens por índice existente (fila de revisão de pagamento, divergências abertas, fila de propostas, agenda, contestações abertas, conversas por dono, prazos jurídicos, revisão do assistente) ou novo: `V1090` (rascunhos de template) e `V1890` (extratos, contestações e ajustes da remuneração).
- **Sem cache no servidor**: a interface faz uma única consulta por aba (indicador, tela inicial e lista compartilham a `PendingWorkStore`) a cada 60 s, pausada com a aba oculta; as contagens são baratas. Cache por usuário fica como evolução se `pendingwork.request.duration` pedir.

## 4. Segurança e LGPD

- `GET /api/v1/me/pending-work` com `ACTOR_USER`; nunca há id de usuário na URL. `Cache-Control: no-store`.
- Só contagens, datas e ids técnicos (o id do único item, para o link). Nenhum nome, documento, contato ou valor. `PendingWorkItem` valida o formato do tipo, da rota (relativa, sem query), dos filtros (só códigos e ids) e da âncora (`[a-z][a-z0-9-]{0,39}`).
- Cada fonte aplica a mesma regra da tela de destino: permissão, escopo por credor (`AccessScope` + RLS) e segregação de funções.

## 5. Logs e métricas

- Negócio: `pending_work.observed` uma vez por usuário, tipo e dia (`pendingwork.daily_observation`, `insert … on conflict do nothing`; retenção 30 dias pelo job `pendingwork.retention`). Atributos em `logs-e-metricas.md` §3.11.
- Técnico: WARN por fonte com falha ou tempo excedido (`source`, `error`/`timeoutMs`). Métricas `pendingwork.*` em `logs-e-metricas.md` §5.

## 6. Interface

- **Barra superior**: `app-pending-work-indicator` (ícone `inbox`, antes da troca de tema) com selo do total (vermelho com algum vencido), rótulo acessível com total, vencidos e de hoje; menu `ngbDropdown` com as 6 primeiras pendências e "Ver todas as pendências".
- **Tela inicial**: seção "Suas pendências" no topo (até 6 cartões, borda e selo por severidade com ícone e texto), estado vazio positivo "Nada pendente", aviso das áreas indisponíveis, erro com "Tentar novamente".
- **Lista completa** `/pendencias` (também no menu): agrupada por área, na ordem de urgência.
- **Atualização**: 60 s enquanto houver consumidor e a aba estiver visível; ao voltar à aba, recarrega se os dados tiverem mais de 60 s; ao abrir o menu ou a tela inicial, se tiverem mais de 15 s. Mudança de total ou de vencidos é anunciada por `LiveAnnouncer` polido, uma vez por mudança, nunca na primeira carga. SSE não foi usado: a infraestrutura existente é específica da caixa de entrada (LISTEN/NOTIFY de conversas).
- **Telas de destino** que passaram a aceitar o filtro pela URL: agenda (`periodo`), caixa de entrada (`aba`, `aguardando`), propostas (`situacao`, `minhas` → `mine=true` na API), templates (`situacao`), solicitações de titulares e contestações (`vencidas`).

## 7. Testes

- `PendingWorkItemTest`, `PendingWorkServiceTest` (falha e tempo limite isolados, permissões, descarte de zerados, ordenação, dia de negócio, faixas de idade).
- `PendingWorkApiIT` (PostgreSQL real): segregação do pagamento externo e do demonstrativo, escopo por credor, todas as fontes reais executando sob RLS sem indisponibilidade, ausência de dado pessoal, observação diária única, 401/403.
- Frontend: `pending-work.format`, `PendingWorkStore` (compartilhamento, pausa com aba oculta, anúncio, erro, saída da sessão), indicador, seção da tela inicial e lista completa, filtros de destino.
