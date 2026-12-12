# Desenho do módulo debt — correção de valor do título e busca rápida

Desenho técnico da correção manual do valor do título (§1–§5), da busca rápida de devedor (§6) e do contato novo
recebido na carga (§7, desenho completo em [contatos-recebidos.md](contatos-recebidos.md)). As regras de negócio estão em
[negocio/correcao-de-valor.md](../../negocio/correcao-de-valor.md) (decisões 802–813, 864, 865, 872 e as revisões do
responsável 888–892), além do pago ao credor (§11). Este documento cobre, por enquanto, só esses temas; o restante do
módulo (devedores, títulos, razão, garantias, prescrição) segue descrito no código e nas decisões.

## 1. Agregados e tabelas

| Agregado | Tabela | Observações |
| --- | --- | --- |
| `TitleAmountAdjustment` | `debt.title_amount_adjustment` + `title_amount_adjustment_line` (`V0304`) | append-only (gatilho); desfecho gravado uma vez; `approval_mode` `WITHIN_LIMIT`/`DUAL_CONTROL`; segregação por `check` |
| `AmountAdjustmentSettings` | `debt.amount_adjustment_settings` (`V0304`, proposta em `V0305`) | uma linha por assessoria (RLS); `approval_threshold` e a proposta de aumento (`proposed_threshold`, `proposed_by`, `proposed_by_name`, `proposed_at`) |
| `TitleAmountDivergence` | `debt.title_amount_divergence` (`V0304`) | carga do credor diferente do valor corrigido |

Sem migration nova nesta mudança: a soma do limite acumulado usa o índice existente
`ix_amount_adjustment_title (tenant_id, title_id, requested_at)`, e a validade da proposta é calculada a partir de
`proposed_at`.

## 2. Alçada (RB06) e limite acumulado por título

`TitleAmountAdjustment.isPureReductionWithin(increases, decreases, recentReductions, threshold)`: dentro do limite só
quando nenhum componente aumenta e `decreases + recentReductions <= threshold`.

- `recentReductions` = `TitleAmountAdjustmentRepository.sumWithinLimitReductionsSince(titleId, now - janela)`: soma
  `previous_balance - new_balance` das linhas que reduziram, nos pedidos `WITHIN_LIMIT` e `APPLIED` do título com
  `requested_at >= now - janela`. Pedidos `DUAL_CONTROL` não entram (já tiveram segunda pessoa).
- Janela: `app.debt.amount-adjustment.cumulative-window` (padrão `P30D`). Teto: o próprio `approval_threshold` (sem
  coluna própria; teto separado fica para decisão futura do responsável).
- **Concorrência**: o pedido trava o título (`findByIdForUpdate`) antes de ler a soma; dois pedidos no mesmo título se
  serializam no lock e o segundo, em `READ COMMITTED`, enxerga o primeiro já confirmado (teste em `TitleAmountLimitIT`:
  dois pedidos simultâneos em componentes diferentes, cada um dentro do limite sozinho → um `WITHIN_LIMIT` e o outro
  recusado com `title_amount.evidence_required`).
- Janela e validade da proposta só em **dias inteiros** (`DebtProperties` recusa subir com outro valor), porque telas,
  manual e tour falam em dias. O manual, o tour e as novidades **não** escrevem 30 e 15 dias à mão: usam os
  marcadores `{{debt.cumulativeWindow}}` e `{{debt.proposalValidity}}`, resolvidos com os valores que
  `DebtManualParameters` (`shared.manual.ManualParameterSource`) publica em `GET /api/v1/helpdesk/manual-parameters`
  — e, na base do chat de suporte, na subida do backend ([ux.md](ux.md) §8.7). Mudar a configuração muda o texto.
- O pedido guarda em memória (`@Transient`) se foi o acumulado que levou a `DUAL_CONTROL` (`isCumulativeLimitReached`):
  mensagem própria em `title_amount.evidence_required`, `cumulativeLimit` na auditoria `title_amount.requested` e no
  evento `title.amount_adjustment_requested`, métrica `debt.title_amount.cumulative_limit`.
- **Prévia** (`GET /titles/{id}/amount-adjustment-context`): `recentReductions` e `cumulativeWindowDays` no
  `AdjustmentContext`; o `adjustmentPreview` da tela aplica a mesma regra e devolve `cumulative` para a mensagem
  "Somada às reduções de R$ X já aplicadas neste título nos últimos N dias…". A prévia lê sem lock; vale o que o pedido
  calcula com o título travado.

## 3. Proposta de aumento do limite com validade

- `AmountAdjustmentSettings.isProposalExpired(now, validity)` / `proposalExpiresAt(validity)`: vence em
  `proposed_at + app.debt.amount-adjustment.proposal-validity` (padrão `P15D`).
- `confirmProposal(by, reviewed, now, validity)`: proposta vencida → `ConflictException`
  `title_amount.proposal_expired` (409), antes da conferência do valor revisado.
- `SettingsView` traz `proposalExpiresAt`, `proposalExpired` e `cumulativeWindowDays`; a aba Limite mostra a data em que
  a proposta vence e, vencida, esconde "Confirmar aumento".
- Pendência `debt.amount_threshold_proposal`: a consulta só conta propostas com `proposed_at > now - validade`.
- Job `DebtJobs.expireThresholdProposals` (`@Scheduled` com `app.debt.amount-adjustment.proposal-expiry-cron`, padrão
  03:50 no fuso de operação; ShedLock `debt.amount-threshold-proposal-expiry`): por assessoria ativa, numa transação
  própria como ator de sistema (`TenantExecution`), chama `TitleAmountAdjustmentService.discardExpiredProposal`, que
  limpa a proposta e registra `title_amount.settings_proposal_expired`. Falha numa assessoria →
  `debt.jobs.failures{job=debt.amount_threshold_proposal_expiry}` e ERROR técnico; as demais seguem. Concorrência com
  uma confirmação: a versão otimista da linha faz um dos dois falhar.

## 4. Pedido sem transação longa (evidência fora da transação)

`TitleAmountAdjustmentService.request` roda com `@Transactional(propagation = NOT_SUPPORTED)` (sobrepõe o
`@Transactional` da classe; a chamada vem pelo proxy, via `TitleAmountAdjustmentUseCases`, sem métodos `default`), no
padrão do envio de PDF (decisão 870):

1. sem evidência: só a transação curta de registro;
2. com evidência: transação curta somente leitura confere o escopo por projeção (`findCreditorIdById`, sem carregar nem
   travar o título) e já recusa `title_amount.pending_exists` antes do envio (o registro confere de novo sob o lock);
3. o arquivo é validado pelo conteúdo e gravado no armazenamento **sem transação aberta**;
4. transação curta (`TransactionTemplate`, `REQUIRES_NEW`): trava o título, lê os saldos e a soma do limite acumulado,
   aplica a regra e grava;
5. `EvidenceFileCleanup.registerOrDiscard` acompanha o desfecho da transação do passo 4 por
   `TransactionSynchronization.afterCompletion`: se ela não começou ou foi desfeita (`STATUS_ROLLED_BACK`: regra recusa,
   pedido pendente, falha no banco), o arquivo é removido (falha na remoção → ERROR técnico com a chave); se o desfecho é
   incerto (`STATUS_UNKNOWN`, ex.: conexão caiu no commit), o arquivo é **mantido** e fica um WARN técnico só com a
   `storageKey` — apagar poderia deixar um pedido confirmado sem a evidência.

Testes: `TitleAmountEvidenceUploadIT` (nenhuma transação ativa durante o envio; pagamento no mesmo título conclui sem
esperar; pedido pendente recusado antes do envio; arquivo removido quando a regra recusa depois do envio) e
`EvidenceFileCleanupTest` (desfeita ou não iniciada remove; incerta ou confirmada mantém).

## 5. Testes

- Domínio e configuração: `TitleAmountAdjustmentTest` (acumulado), `AmountAdjustmentSettingsTest` (validade da
  proposta), `DebtPropertiesTest` (dias inteiros), `EvidenceFileCleanupTest`.
- Integração: `TitleAmountAdjustmentIT`, `TitleAmountLimitIT` (acumulado na janela e fora dela; concorrência no lock
  do título; proposta vencida com o
  relógio de teste `support/MutableClock`, pendência e job), `TitleAmountEvidenceUploadIT`.

## 6. Busca rápida de devedor (`DebtorQuickSearch`, revisão de produto 11/2026 — item 1.3)

Porta `application/port/in/DebtorQuickSearch` (sem endpoint próprio; quem expõe é o collection,
`POST /api/v1/collection/quick-search` — [collection.md](collection.md) §8.4), implementada por
`DebtorQuickSearchService`. O termo é classificado no domínio (`domain/service/QuickSearchTerm`):

| Termo | Critério | Consulta |
| --- | --- | --- |
| CPF/CNPJ completo e válido (com ou sem máscara) | `DOCUMENT` | blind index `debtor.document_hash` |
| Telefone do Brasil completo (DDD + número; `+55` opcional) | `PHONE` | blind index `debtor_contact.value_hash` (`ix_debtor_contact_hash`), com o escopo na consulta; só se o documento não achou ninguém visível (CPF válido de 11 dígitos também pode ser celular) |
| Sem espaço, 3 a 80 caracteres, e que não seja documento nem telefone | `TITLE_CODE` | `debt_title.external_id` exato (`ix_debt_title_external_id`, **V0306**) |
| Com letra e 3+ letras ou dígitos | `NAME` | trecho do nome (`ix_debtor_name_trgm`), pela mesma consulta da lista de devedores |

- Documento ou telefone **incompleto** nunca é buscado como documento, telefone ou nome (nunca por parte de dado
  pessoal); sem espaço, ele só vira busca **exata** pelo código do título no credor (ex.: `071.340` acha o título cujo
  código é exatamente esse). Termo curto ou vazio devolve `criteria` vazio.
- Precedência: o documento é conferido com a visibilidade do ator **antes** de decidir pelo telefone (documento de
  devedor fora do escopo conta como "não achou" e o telefone é buscado).
- Telefone e código do título aplicam o escopo na própria consulta (título no credor ou coobrigação vigente, a regra de
  `DebtorVisibility`), em ordem de id: o limite de candidatos e o "há mais resultados" contam só devedores do escopo;
  `filterVisible` continua como segunda barreira. Credores do resultado em lote (`findDebtorCreditors` e
  `findActiveDebtorCreditors`: duas consultas).
- Escopo: candidatos de documento/telefone/código passam por `DebtorVisibility#filterVisible` (em lote); o nome usa o
  filtro de credores da própria consulta; os credores do resultado são só os do escopo. No máximo 10 devedores, sem
  paginação (`truncated` avisa que há mais).
- Exige `DEBTOR_VIEW` (`AccessScope#requirePermission`, defesa além do `@PreAuthorize`).
- **Log de acesso**: busca por documento ou telefone grava `PERSONAL_DATA_SEARCHED` (`resource=debtor`,
  `purpose=QUICK_SEARCH`, `criteria`, `returned`, `resourceIds` dos devolvidos) — inclusive com zero resultados; o termo
  nunca é gravado (nem em log técnico, evento ou métrica; `QuickSearchTerm#toString` não o contém).
- Testes: `QuickSearchTermTest` (classificação) e `CollectionQuickSearchIT` (escopo, critérios, log de acesso, web).

Lista de títulos por lote: `TitleSearch.importBatchId` (`GET /titles?importBatchId=`) filtra os títulos cuja **última**
carga foi o lote (`debt_title.import_batch_id`, atualizado a cada carga que toca o título; índice parcial
`ix_debt_title_import_batch`). Usado no link "Títulos importados" do lote.

## 7. Recuperação judicial, recuperação extrajudicial e falência (cobrança B2B §7, B6)

Desenho de produto em [cobranca-b2b.md](cobranca-b2b.md) §7. Código em `debt/{domain/model/InsolvencyProceeding,
application/service/InsolvencyService, web/InsolvencyController}`; migration `V0311__debt_insolvency_proceeding.sql`.

- **Tabela** `debt.insolvency_proceeding`: `debtor_id`, `kind` (`JUDICIAL_RECOVERY`, `EXTRAJUDICIAL_RECOVERY`,
  `BANKRUPTCY`), `case_number` (20 dígitos CNJ), `court`, `filed_on`, `converted_from`/`converted_on` (convolação),
  `status` (`ACTIVE`, `ENDED`), `ended_on`, `end_reason`, `note`. RLS (`shared.enable_tenant_rls`); `check` em `kind`,
  `status`, formato do número, `(status = 'ENDED') = (ended_on is not null)`, motivo obrigatório no encerramento,
  encerramento depois do pedido e convolação só de recuperação judicial para falência; índice único parcial
  `uk_insolvency_active` (no máximo um `ACTIVE` por devedor). Sem `delete` para `app_runtime` (o histórico fica).
- **Número CNJ**: `shared.domain.CnjNumber` (módulo 97, ISO 7064), o mesmo do jurídico — movido de
  `legal.domain.model` para `shared.domain` para não duplicar a regra; cada módulo informa o prefixo do código de erro
  (`insolvency.cnj_invalid`, `lawsuit.cnj_invalid`). O ano do número deve ser o da data do pedido
  (`insolvency.cnj_year_mismatch`); a data do pedido não pode ser futura.
- **Casos de uso** (`InsolvencyUseCases`): `register` (só PJ — `insolvency.debtor_not_company`, 422; devedor
  anonimizado → 409; já há ativo → `insolvency.already_active`, 409; a **origem da informação** é obrigatória e vira o
  motivo da auditoria), `convertToBankruptcy` (art. 73: o mesmo processo muda de tipo, com data da decretação e motivo),
  `end` (data e motivo), `ofDebtor` (ativo e histórico; devedor visível ao ator) e `isUnderInsolvency` (booleano para a
  elegibilidade do collection, sem escopo — chamado por ator de sistema).
- **Escopo**: registrar, convolar e encerrar exigem escopo sobre **todos** os credores do devedor
  (`DebtorVisibility#requireFullScope`, 403): a suspensão vale para a cobrança em todos eles. A consulta exige o devedor
  visível (404).
- **Web**: `GET /debtors/{id}/insolvency` (`DEBTOR_VIEW` ou `CASE_VIEW` — quem atende o caso precisa saber por que ele
  está suspenso), `POST /debtors/{id}/insolvency`, `POST /insolvency-proceedings/{id}/bankruptcy` e
  `POST /insolvency-proceedings/{id}/end` (`DEBTOR_MANAGE`).
- **Rastreabilidade**: auditoria `insolvency.registered` / `insolvency.converted` / `insolvency.ended` (com motivo);
  eventos de negócio `debtor.insolvency_registered` / `_converted` / `_ended` (tipo e durações, sem texto livre);
  métrica `debt.insolvency.changes{action,kind}` (sem devedor).
- **Integração**: cada mudança publica `DebtorInsolvencyChanged` (`shared.events.debt`: `debtorId`, `active`, `kind`).
  O collection reavalia os casos ativos do devedor em todos os credores e marca `DEBTOR_INSOLVENCY`
  ([collection.md](collection.md) §2); a régua respeita a elegibilidade ([campanhas.md](campanhas.md)). Interações não
  são apagadas e acordo em vigor **não** é cancelado (decisão humana: a dívida pode estar no plano de recuperação);
  acordo **novo** é recusado pela negociação (`CollectionCaseEligibilityAdapter`: `DEBTOR_INSOLVENCY` bloqueia como a
  anonimização). O processo vale para a empresa inteira: `isUnderInsolvency` e a publicação (um evento por unidade)
  consideram matriz e filiais pela raiz do CNPJ (`DebtorRepository#findIdsByDocumentRootHash`); `ofDebtor` traz o
  histórico das unidades, `canManage` e o texto livre só para quem vê o cadastro. Auditoria com motivo fixo (o texto
  livre fica no processo) e `insolvency.anonymized` na anonimização.
- **LGPD**: o número, o juízo e as datas são dados públicos da empresa. A nota e o motivo do encerramento são texto livre
  (podem citar pessoas): a anonimização do devedor os neutraliza (`InsolvencyAnonymizationListener`, consumidor
  `debt.insolvency-anonymized` de `DebtorAnonymized`). A tela orienta a não registrar dado pessoal.
- **Tela**: `app-insolvency-notice` (em `features/debt/components`), na ficha do devedor (com as ações, para quem tem
  `DEBTOR_MANAGE`, fora do painel da estação) e na ficha do caso (só o aviso): "Empresa em recuperação judicial desde
  …", processo, suspensão da cobrança e atalho para o caso jurídico aberto da empresa (um → abre o caso; vários → menu;
  nenhum → orientação de habilitar o crédito). Só para PJ: com pessoa física nada é consultado.
- **Testes**: `InsolvencyIT` (marcador → casos inelegíveis nos dois credores → a régua não envia → convolação →
  encerrado → elegíveis e a régua volta a enviar; só PJ; escopo total; número CNJ; um ativo; anonimização) e
  `CnjNumberTest`.

Carteiras em que o devedor tem títulos (todas, sem filtro de escopo): `DebtTitleUseCases#portfolioIdsOfDebtor`, usado
pelo compliance para o superendividamento por regime da carteira ([conformidade.md](conformidade.md) §1.5).

## 8. Cobrança B2B: empresa, pessoa de contato e representantes (B1–B3)

Desenho funcional em [cobranca-b2b.md](cobranca-b2b.md) §3 a §5. Migration `V0310__debt_company_profile.sql`.

* **Empresa** (`Debtor`): `trade_name_encrypted` (nome fantasia, `EncryptedStringConverter`, até 200) e
  `document_root_hash` (blind index da raiz do CNPJ, finalidade `debtor.document_root`; nulo para CPF), com `check` de
  que só pessoa jurídica ativa os tem. Raiz e unidade no domínio: `Document#cnpjRoot`, `#cnpjBranch`, `#isHeadOffice`;
  `Debtor#establishmentLabel` ("Matriz" / "Filial 0002"). Pessoa jurídica não tem data de nascimento
  (`debtor.birth_date_company` no cadastro manual; a carga ignora com aviso); nome fantasia só para PJ
  (`debtor.trade_name_individual`). `DebtorView` ganhou `tradeName` e `establishment` (no fim do record).
* **Outras unidades**: `DebtorUseCases#otherUnits(debtorId, page)` → `GET /debtors?sameCompanyAs=<id>` (o filtro leva o
  id do devedor de referência, nunca o CNPJ); mesma raiz, sem o devedor de referência, com o escopo por credor da busca
  (`DebtorJpaRepository#searchByDocumentRoot`, índice parcial `ix_debtor_document_root`). Cadastros anteriores à V0310
  recebem a raiz pela varredura diária `debt.document_root_backfill` (`DebtJobs`, ShedLock, lotes de 500 por
  assessoria; o blind index usa a chave da aplicação e não pode ser calculado pela migration) e pela próxima carga
  (`Debtor#assignDocumentRoot`, auditado como `documentRootAssigned`).
* **Pessoa de contato** (`DebtorContact`): `person_name_encrypted` (até 120), `person_role` (`FINANCE`,
  `ACCOUNTS_PAYABLE`, `OWNER_PARTNER`, `LEGAL`, `OTHER`, com `check`) e `decision_maker`
  (`contact.decision_maker_without_person` sem nome nem papel). `ContactView` traz o nome **mascarado como o valor**
  (`maskedPersonName` = "A***"), o papel e `decisionMaker`; o nome completo vem em `RevealedContact.personName`, na
  mesma revelação auditada do valor (`DEBTOR_SENSITIVE_VIEW` + `SENSITIVE_DATA_VIEWED`). Na edição, `personName` nulo
  mantém o nome (a tela só conhece o mascarado) e vazio remove. Auditoria com o nome mascarado (iniciais).
* **Representantes** (`CompanyRepresentative`, `debt.company_representative`, RLS): fora de `debt.debtor` — nunca em
  listas, buscas, filas, segmentos, score ou réguas. CPF (`document_encrypted` + `document_hash`, finalidade própria
  `debt.representative.document`), nome cifrado, papel (`MANAGING_PARTNER`, `ATTORNEY_IN_FACT`, `OTHER`),
  `can_negotiate`, `valid_until`, `evidence_note` (até 200), `source` (`MANUAL`/`IMPORT`), `ended_at` + `end_reason`;
  único por (empresa, CPF) enquanto vigente (índice parcial). Só devedor PJ (`representative.company_required`); só CPF
  (`representative.cpf_required`); duplicado vigente → 409 `representative.duplicate`; encerrado não muda
  (`representative.ended`). `canNegotiateOn(hoje)` = vigente, dentro da validade e com poder.
  * Caso de uso `CompanyRepresentativeUseCases` (`port/in`): `list`, `add`/`update`/`end` (`DEBTOR_MANAGE`),
    `revealDocument` (`DEBTOR_SENSITIVE_VIEW` + `SENSITIVE_DATA_VIEWED`, `resource=company_representative`), e para
    outros módulos `negotiator(companyId, cpf)` (o blind index é calculado aqui — o portal nunca conhece a finalidade),
    `hasNegotiators` e `get`. REST `/api/v1/debtors/{id}/representatives` (`GET`, `POST`, `PUT /{rid}`,
    `POST /{rid}/end`, `GET /{rid}/document`).
  * Auditoria `company_representative.created` / `.updated` / `.ended` com nome mascarado e CPF mascarado.
  * LGPD: a anonimização da empresa apaga os representantes (`representativesRemoved` na auditoria); a solicitação de
    titular do representante localiza-o pelo CPF pela fonte `RelatedPersonSource` (`shared.privacy`, implementada por
    `RepresentativePrivacySource`: só ids, papel e período, com o escopo por credor da consulta).
* **Carga** (`DebtIngestionPort`): `DebtorRecord.tradeName` e `representatives` (`RepresentativeRecord`),
  `ContactRecord.personName`/`personRole` — construtores antigos mantidos. Representante e pessoa de contato inválidos
  voltam como aviso (`representative.*`, `contact.person_role_invalid`); contato existente sem pessoa recebe a da carga.
  `RepresentativeRecord.role`/`canNegotiate` nulos = não informados: mantêm o papel e o poder cadastrados (na criação,
  `OTHER` e sem poder).
* **Testes**: `CompanyProfileTest` (domínio), `CompanyDebtorIT` (carga idempotente com nome fantasia, pessoa de contato e
  representantes; unidades pela raiz com escopo; raiz preenchida na carga; regras e validade dos representantes; carga sem papel e poder mantém o cadastro manual;
  permissões; fonte do titular; anonimização).

## 9. Contato novo recebido na carga (`V0309`)

Resumo do que o módulo implementa ([contatos-recebidos.md](contatos-recebidos.md) é o desenho completo):

* `debt.debtor_contact` ganha a carga de origem e a última carga que enviou o contato (`first_import_batch_id`,
  `last_import_batch_id`, `last_received_at`), `received_after_registration`, `novelty_until`, `first_attempt_at` e
  `first_effective_at`; `debt.debtor` ganha `created_import_batch_id` (devedor criado por carga). Índices parciais para a
  recálculo (`ix_debtor_contact_novelty`), para a varredura (`ix_debtor_contact_novelty_due`, contatos novos sem tentativa) e para o relatório/filtro da carga (`ix_debtor_contact_first_batch`).
* `DebtIngestionPort.DebtorRecord` leva `importBatchId`: `DebtorRegistry.upsertFromImport` marca como novo o contato
  criado para devedor que já existia antes da carga (`Debtor#existedBefore`) e registra o reenvio dos já existentes
  (`ContactRegistry#receiveFromImport`); publica `DebtorContactNoveltyChanged` quando o fim da novidade do devedor muda
  (`ContactNoveltyTracker`).
* Uso do contato: consumidor `debt.contact-usage` (`DebtEventListeners`) de `InteractionRecorded`, `CallCompleted` e
  `MessageStatusChanged` com `contactId` → `ContactNoveltyService#recordUse`. Contato inválido perde o selo: invalidar ou
  revalidar um contato novo também recalcula a novidade do devedor.
* Varredura diária `debt.contact_novelty_sweep` (`DebtJobs`, 03:40, ShedLock): devedores com janela vencida sem tentativa
  nos últimos `sweep-lookback` (padrão 7 dias) têm a novidade republicada.
* Prazo por assessoria: `ContactNoveltySettings` (`debt.contact_novelty_settings`, uma linha por assessoria, RLS),
  `ContactNoveltyUseCases` e `GET/PUT /api/v1/debtors/contact-novelty-settings` (`DEBTOR_MANAGE`); padrão do sistema
  `app.debt.contact-novelty.window-days` (30).
* Leitura: `ContactView.receipt` / `ContactSummary.receipt` (selo), `ChannelContact.newPending` (ordem do discador),
  `DebtorUseCases.DebtorFilter` (`newContact`, `newContactBatchId`), `DebtIngestionPort#contactReceipt` (contador do
  relatório da carga) e `DebtorSegmentationQueries` (tipo de pessoa e fim da novidade para o collection na abertura do caso).
* Testes: `DebtorContactTest` (domínio) e `ContactReceiptIT` (fluxo entre debt, collection e campaign).

## 10. Anonimização do titular: contato neutralizado no lugar (`V0312`)

`DebtorService.anonymize` não apaga mais os contatos do devedor (SEG-20261124-D01a, decisão 1457): conversas,
interações (imutáveis por gatilho) e chamadas de outros módulos apontam para `debt.debtor_contact`, e a exclusão
barrava a anonimização inteira de todo devedor já contatado. `DebtorContact#anonymize` grava `anonymized_at`, troca o
valor por `anonimizado` e o blind index pelo SHA-256 de `anonymized:<id>` (não reproduzível a partir de um contato
real), deixa o contato inválido, sem WhatsApp, sem nome e papel da pessoa; a tela mostra "Contato removido". O `check`
`ck_debtor_contact_anonymized` garante isso no banco. Depois disso o contato recusa toda alteração (`contact.anonymized`,
422), a revelação é recusada, o uso não é contado e `contactsForChannel` não o oferece. Cada módulo que guarda dado
do titular consome `DebtorAnonymized` e limpa o que é dele ([ADR 0012](../../arquitetura/adr/0012-anonimizacao-do-titular-por-modulo-dono.md)).
Testes: `DebtModuleIT#anonymizationRemovesPersonalDataButKeepsTitles`, `DebtorContactTest#anonymizedContactIsNeutralizedAndRefusesEveryChange`.

## 11. Pago ao credor: quem recebeu o dinheiro (`V0313`, H07)

Decisões 1466 e 1521–1526. O pagamento feito diretamente ao credor (origem `CREDITOR_DIRECT` ou `CREDITOR_REPORT` no
payment) é destacado nos títulos.

- **Razão**: `title_ledger_entry.received_by` (`AGENCY` ou `CREDITOR`) só em `PAYMENT` e `REVERSAL` (`check`
  `ck_title_ledger_received_by`); `TitleLedger.applyPayment` exige o receptor (`DebtLedgerPort.PaymentApplication
  .receivedBy`, padrão `AGENCY`) e `reversePayment` repete o do pagamento estornado. Lançamentos anteriores ficam
  nulos (valem assessoria; sem carga retroativa no razão append-only).
- **Cache no título**: `debt_title.creditor_paid_total`, parte de `paid_total` recebida pelo credor, líquida dos
  estornos (`TitleBalance.creditorPaidTotal`, gravada por `DebtTitle.recordPosting` na mesma transação; `check`
  `0 <= creditor_paid_total <= paid_total`). Índice parcial `ix_debt_title_creditor_paid` (`creditor_paid_total > 0`, o mesmo predicado do filtro).
- **Leitura**: `TitleView.creditorPaidTotal`, `TitleSummary.creditorPaidTotal` (ficha do devedor),
  `LedgerEntryView.receivedBy` e o filtro `TitleSearch.paidToCreditor` (`GET /api/v1/titles?paidToCreditor=true`).
  A API pública não expõe o campo (decisão 1524).
- **Telas**: selo "Pago ao credor" na lista de títulos (filtro "Recebimento", `?recebido=credor`) e na ficha do
  devedor e na estação (aba Títulos, `CaseUseCases.TitleInfo.creditorPaidTotal`); no detalhe, "ao credor: R$ …" no total pago e o aviso com "Ver no razão"; no razão, "Pago ao credor" ou "Estorno de pago ao credor".
- **Auditoria**: o lançamento grava `receivedBy` nos metadados de `debt_title.payment_applied` e `payment_reversed`.
- **Testes**: `TitleLedgerTest` (receptor, estorno e obrigatoriedade) e
  `PaymentExternalIT#paymentReceivedByTheCreditorMarksTitleAndAgreementUntilReversed` (título avulso, acordo, filtro
  e estorno).

## 12. Referências conservadas do titular anonimizado (`AnonymizedSubjectQueries`, D01h)

Os títulos e contratos de origem do titular anonimizado ficam (LGPD art. 16 I e II), com o identificador do credor.
São a única referência que sobra dele no debt, e servem para três coisas (SEG-20261124-D01h, decisões 1469–1472):

- **Recusa na carga:** `DebtIngestionService#requireSubjectNotAnonymized` recusa com `title.subject_anonymized`
  (`DebtIngestionPort.SUBJECT_ANONYMIZED`) a linha cujo contrato de origem ou título, no credor, é de devedor
  anonimizado, antes de gravá-los; a transação da linha desfaz o devedor criado para ela. Teste:
  `DebtModuleIT#importOfTitleOfAnonymizedDebtorIsRejectedWithoutCreatingDebtor`.
- **Recusa em lote** (ingestion, por bloco): `anonymizedKeys(creditorId, títulos, contratos)` devolve os
  identificadores de título e de contrato do credor que são de devedor anonimizado; o chamador
  manda no máximo um bloco; exige `IMPORT_EXECUTE` e acesso ao credor. Usa `uk_debt_title_external` e `uk_origin_contract_external` (sem índice novo).
- **Reconferência no encerramento do lote** (ingestion, decisão 1625): `anonymizedKeysSince(creditorId, since)` devolve,
  dos títulos do credor cujo devedor foi anonimizado a partir de `since` (`debtor.anonymized_at`), o devedor e a chave
  HMAC (`AnonymizedKey`, a mesma regra da `titleKey` do `referencesOf`; `toString` sem a chave; `kind` `TITLE` hoje, o
  contrato entra com o SEG-20261130-06). Lê por projeção (`AnonymizedTitleKeySource`), sem entidade gerenciada: a
  anonimização pela retenção vai em massa e a consulta roda com o lote travado. Exige `IMPORT_EXECUTE` e acesso ao credor; só leitura, sem trava. Índice
  parcial `ix_debtor_anonymized_at` (`V0317`: `tenant_id, anonymized_at` só dos anonimizados). Só o `SubjectRecheck` do
  ingestion chama (`ArchitectureTest#anonymizedKeysSinceAreReadOnlyByTheSubjectRecheck`). Teste:
  `DebtModuleIT#importOfTitleOfAnonymizedDebtorIsRejectedWithoutCreatingDebtor`.
- **Referências do titular** (compliance e ingestion, na anonimização): `referencesOf(debtorId)` devolve os títulos do
  devedor anonimizado (vazio se não estiver), com `displayReference` mascarado por `Document.maskIfDocument` (CPF/CNPJ
  inteiro ou embutido, decisão 1472); exige `DATA_SUBJECT_REQUEST_MANAGE` e todos os credores (o sistema tem os dois).
  Em vez do identificador, o record leva a `titleKey` (chave HMAC, a mesma das linhas da carga): o identificador cru
  nunca sai do debt (decisão 1476; o `toString` omite a chave).
- **Identificador com CPF/CNPJ trocado na anonimização** (decisão 1476, decisões 1610–1621; `V0316`): no
  `DebtorService#anonymize`, depois de gravar o devedor, o `ExternalIdAnonymizer` troca o `external_id` dos títulos e
  dos contratos de que o titular é o devedor, quando traz documento (`Document.maskIfDocument` diferente do valor), por
  `anon:` + HMAC (`shared.crypto.ExternalIdDigest`: assessoria, finalidade de título ou de contrato, credor e
  identificador sem espaços nas pontas) e guarda a forma mascarada em `external_id_display` (até 1.440). O contrato de
  outro devedor em que ele era coobrigado fica como está. Telas, views e textos usam `displayExternalId()`.
  - **Banco:** o gatilho `debt.external_id_anonymize_only` aceita só a troca de ida (para `anon:<64 hex>`, com o devedor
    anonimizado e a forma de exibição junto); `check` reserva o prefixo `anon:` e amarra a forma de exibição à troca.
  - **Carga:** `ExternalIdLookup` compara sempre pelas duas formas (crua e anonimizada) no upsert do título (com
    trava) e do contrato e nas consultas de anonimizados; o título trocado continua recusado e não volta com o
    identificador cru. Quem só consulta (busca rápida, `by-external-id` da API pública, pagamento do credor por número
    do título) busca pelo cru e não acha o título trocado (decisão 1611); o prefixo reservado devolve "não encontrado".
  - **Anteriores à versão:** job `debt.external-id-anonymization`, enfileirado pela `V0316` uma vez por assessoria
    (cursor por devedor anonimizado, idempotente, auditoria `debtor.external_ids_anonymized` só com quantidades).
  - **Rotação da chave do índice cego:** exige manter a chave anterior só para verificação (o cru não existe mais;
    `anon:<versão>:` reservado, decisão 1621, SEG-20261126-E10).

## 13. Titular eliminado a pedido não volta (SPI `ErasedSubjects`, decisão 1471)

- **SPI** `debt.application.port.spi.ErasedSubjects` (decisão 1600), implementada só pelo compliance, dono do pedido do
  titular; injeção obrigatória. O debt consulta em dois lugares (`ArchitectureTest#erasedSubjectsAreCheckedOnlyByTheirOwners`):
  `DebtorRegistry.create` (todo devedor novo: carga, cadastro manual e coobrigado manual) e
  `AnonymizedSubjectQueries#erasedSubjectsAmong` (recusa por bloco da carga; `IMPORT_EXECUTE` e o credor).
- `DebtorRegistry.create` grava com `saveAndFlush` e confere depois (decisão 1601); reconhecido, recusa com
  `DebtIngestionPort.SUBJECT_NOT_ACCEPTED` (`row.not_accepted`) e texto neutro (decisão 1498), e a criação é desfeita.
- **Trava compartilhada** `DebtorRepository#refreshForShare` (decisão 1602): `flush` e `refresh` com `PESSIMISTIC_READ`
  antes de criar título (`DebtIngestionService#upsertTitle`), coobrigação (`#upsertObligationParty`,
  `ObligationPartyService#add`), no estorno (`DebtLedgerService`) e na linha "pago/cancelado" da carga
  (`DebtIngestionPort#lockReportedTitle`, decisão 1624: na transação do chamador, `MANDATORY`, devolve o status do
  título lido por projeção depois da trava e recusa titular anonimizado com `title.subject_anonymized`; só para linha
  que não grava). Nos dois últimos, `TitleHolderLock` lê o devedor do título sem trava e o trava antes do
  título. Ordem devedor → contrato → título em todos os caminhos. Se a eliminação terminou entre a busca e a trava,
  recusa neutra `row.not_accepted` (`DebtorRegistry#requireNotErasedMeanwhile`).
- **Estorno** que deixaria aberto título quitado de titular eliminado: o título fica `SETTLED` com o saldo e o motivo
  `DebtTitle.ERASED_HOLDER_REASON` (`keepSettledAfterErasure`), auditoria `debt_title.reversal_kept_settled`
  (decisão 1603).
- `DebtorUseCases#anonymize` devolve `Anonymization` (o cadastro e o documento eliminado, `toString` mascarado), só para
  o portão do compliance gravar o índice do titular no pedido.
- `AnonymizedSubjectQueries#coObligorContractsOf`: contratos em que o titular era coobrigado, para o aviso ao credor
  (decisão 1605).

Testes: `ErasedSubjectReturnIT`, `DebtTitleTest#reopenedTitleOfErasedHolderStaysSettled`.

## 14. O que a carga do credor fez com o título (`V0314`, H07 parte 2b)

Decisões 1576–1581 e 1632–1633. Resposta 2 do responsável (25/11/2026): a carga pode encerrar o título ao reduzir o principal.

- **Saldo zerado pela carga**: `debt_title.settled_by_import_batch_id` + `settled_by_import_at`, gravados por
  `DebtTitle#markSettledByImport` só no caminho da carga (`DebtIngestionService#updateTitle`, logo depois do
  `TitleLedger.adjustPrincipal`), com o lote em processamento, na mesma transação, e só quando o ajuste levou o título a
  `SETTLED` (auditoria `debt_title.settled_by_import`). Toda mudança de status limpa as colunas (`DebtTitle#moveTo`); a
  reabertura pelo razão registra a mudança de `settledByImportBatchId` na auditoria do lançamento
  (`TitleLedger.Posting.previousSettledByImportBatchId`). Reprocessamento (outro lote) não sobrescreve: o título
  quitado não é alterado pela carga. Linha recusada por titular anonimizado (D01h) não grava nada (a recusa vem antes).
- **Suspensão por "credor informou pagamento/cancelamento"**: `suspension_reason_code`
  (`CREDITOR_REPORTED_PAID`/`CREDITOR_REPORTED_CANCELLED`, `check`), `suspension_import_batch_id` e `suspended_at`
  (`check`: motivo codificado exige lote e instante), gravados por `DebtTitleUseCases#suspendReportedByCreditor`
  (só ator `SYSTEM` com `IMPORT_EXECUTE` — os demais atores são recusados com `denyActorType`; chamado pelo `RowWriter`
  com o lote em processamento; uma única auditoria `debt_title.suspended_by_creditor_report` com a mudança de status, o
  motivo codificado e o lote). Vai para o `DebtIngestionPort` quando o `DebtIngestionService` for liberado pela frente
  do D01h (decisão 1580). A saída da suspensão — manual (`transition`) ou pelo razão
  (`TitleLedger.Posting.previousSuspensionImportBatchId`, registrado pelo `LedgerRecorder`) — registra a mudança de
  `suspensionImportBatchId` na auditoria. O texto livre do motivo nunca é lido: sem tratamento de títulos suspensos antes
  da `V0314` (o sistema não está em produção e o sandbox é recriado; decisão 1579). Com `CREDITOR_REPORTED_CANCELLED`, a
  suspensão grava também o motivo do cancelamento informado pelo credor, quando a linha o traz (§18, `V0326`).
- **Expand/contract**: a `V0314` (expand) só acrescenta colunas anuláveis e `check`s que a versão anterior não viola; a
  coerência com o status (lote só em `SETTLED`, motivo só em `SUSPENDED`) fica para a migration de **contract** (pendência
  na issue [#42](https://github.com/marcoskapp/gestor_cobranca/issues/42), junto com a do §22). A leitura sempre filtra pelo status.
  - **Gatilho**: só depois que todas as instâncias rodarem a versão com a `V0314` (troca concluída, nenhuma instância
    antiga no balanceador). Antes disso, uma instância antiga que muda o status do título não limpa as colunas e teria a
    transação recusada pelo `check` novo.
  - **Caso RC-07** (revisão de código): durante a troca, uma instância antiga pode reabrir, reativar ou cancelar um título
    sem limpar o lote ou o motivo. A migration de contract limpa esses restos **antes** dos `check`s (o status vale; a
    leitura já os ignorava), e os `check`s entram `not valid` e depois `validate` (a verificação das linhas existentes
    não bloqueia as escritas):

    ```sql
    -- contract da V0314 (faixa do debt; número definido quando for escrita)
    update debt.debt_title set settled_by_import_batch_id = null, settled_by_import_at = null
     where settled_by_import_batch_id is not null and status <> 'SETTLED';
    update debt.debt_title set suspension_reason_code = null, suspension_import_batch_id = null, suspended_at = null
     where suspension_reason_code is not null and status <> 'SUSPENDED';
    -- motivo do cancelamento informado pelo credor (V0326, §18): só com CREDITOR_REPORTED_CANCELLED
    update debt.debt_title set reported_cancellation_reason_code = null
     where reported_cancellation_reason_code is not null
       and suspension_reason_code is distinct from 'CREDITOR_REPORTED_CANCELLED';
    alter table debt.debt_title
        add constraint ck_debt_title_settled_by_import_status
            check (settled_by_import_batch_id is null or status = 'SETTLED') not valid,
        add constraint ck_debt_title_suspension_reason_status
            check (suspension_reason_code is null or status = 'SUSPENDED') not valid,
        add constraint ck_debt_title_reported_cancellation_suspension
            check (reported_cancellation_reason_code is null
                or suspension_reason_code = 'CREDITOR_REPORTED_CANCELLED') not valid;
    alter table debt.debt_title validate constraint ck_debt_title_settled_by_import_status;
    alter table debt.debt_title validate constraint ck_debt_title_suspension_reason_status;
    alter table debt.debt_title validate constraint ck_debt_title_reported_cancellation_suspension;
    ```
  - **Rollback**: o rollback da aplicação não reverte o banco (as migrations só avançam). Voltar para a versão anterior à
    `V0314` funciona com as colunas presentes (ela as ignora). Depois da contract, voltar para uma versão anterior a ela
    exige antes uma migration nova que remova os dois `check`s (`alter table debt.debt_title drop constraint ...`), porque
    a versão antiga não limpa as colunas ao mudar o status.
- **Lista** (`CreditorReportedTitlesQueries`, `GET /api/v1/titles/creditor-reported`, `PAYMENT_VIEW`; aba "Pela carga do
  credor" de "Baixas informadas pelo credor", [pagamentos.md](pagamentos.md) §5.0): duas partes (zerado; suspenso com
  motivo codificado e lote) com o escopo por credor na SQL (`JdbcCreditorReportedTitlesReader`), período obrigatório até
  366 dias, `size` ≤ 100, `sort` `occurredAt`/`amount`; o filtro por lote só vale com `IMPORT_VIEW` (sem a permissão, é
  ignorado). Referência do título só com `DEBTOR_VIEW` ou `CASE_VIEW` (nula para titular anonimizado; o link para o
  título continua), nome só com `DEBTOR_VIEW`, lote só com `IMPORT_VIEW`; não lê o schema do ingestion — o rótulo do
  lote (data, layout, origem; nunca o arquivo) vem de `ImportBatchUseCases#labels` (teste `ImportBatchLabelsIT`).
  Índices `ix_debt_title_settled_by_import` e `ix_debt_title_creditor_report`. Métrica `debt.creditor_reported.queries`.
- **Testes**: `DebtTitleTest` (domínio), `CreditorReportedIsolationIT#importSettlementIsRecordedOnlyBySettlingImportAndClearedWhenTheTitleReopens`,
  `IngestionModuleIT` (suspensão com motivo codificado e lote).

## 15. Estorno em conferência: retenção da cobrança após estorno de pagamento recebido pelo credor (`V0315`, H07 parte 3)

Decisões do responsável de 25/11 e 26/11/2026 (decisão 1644) e decisões 1645–1670. O estorno de um pagamento recebido
pelo credor (origem `CREDITOR_DIRECT`/`CREDITOR_REPORT`) **não retoma a cobrança sozinho**: o payment cria, na mesma
transação do estorno e antes de publicar os `PaymentReversed`, uma retenção `debt.reversal_hold` (porta
`ReversalHoldPlacement#place` na interface `debt :: reversal-hold`, só do payment — regra ArchUnit
`onlyPaymentPlacesReversalHolds`; `MANDATORY`; erro desfaz o estorno inteiro — RS-108).

- **Registro** (um por estorno, empilha): credor, devedor, pagamento, estorno (único por tenant), motivo do
  estorno, quem estornou (`USER`/`SYSTEM`), quem informou (só usuário interno), situação `PENDING | RELEASED | ENDED`,
  liberação (quem, quando, motivo codificado, justificativa ≤ 500) e encerramento. Itens em `debt.reversal_hold_item`
  (`TITLE`, `AGREEMENT` — um ou mais acordos, decisão 1678 —, `INSTALLMENT`, `ALLOCATION`). RLS (a tabela filha pela linha-mãe), sem `DELETE` para `app_runtime`, itens
  append-only e gatilho `reversal_hold_guard` (campos da criação imutáveis; retenção encerrada não muda de situação; a
  justificativa só pode ser limpa) — RS-123. Check de segregação no banco.
- **Independente do status do título** (RS-109): nada no título a encerra; só a liberação humana e a anonimização do
  titular (`ReversalHoldAnonymizationListener`, consumidor de `DebtorAnonymized`: pendente → `ENDED`, justificativa
  limpa). Titular eliminado (decisão 1603) não recebe retenção.
- **Onde vale**: porteiro do compliance (`isHeld`: devedor principal ou coobrigado ativo de título retido; nega
  `COLLECTION` com `PAYMENT_REVERSAL_HOLD`), elegibilidade do collection (`PAYMENT_REVERSAL_HOLD`), negociação
  (`title.reversal_hold` em todos os títulos do par), quebra do acordo (`breakExemptInstallmentIds`: retida ou liberada
  há menos de `grace-days`), instrução de pagamento (`heldAmong`, `pendingInstallmentIds`), portal do devedor
  (`PortalDebts.titlesInPortal` sem os `heldTitleIds`), score (`createdForAllocation`). A ligação devedor–credor do
  registro externo (RS-124) é outra porta, `DebtorCreditorLinkQueries#linked` (consulta escalar antes das travas).
  Colocação, liberação e encerramento notificam os títulos retidos e os títulos próprios, no mesmo credor, dos
  coobrigados ativos (decisão 1673).
- **Liberação** (`release`, via `/api/v1/payment/reversal-holds/{id}/release`): só `USER` com `PAYMENT_REVIEW`; 404 igual
  fora do escopo, de outra assessoria ou inexistente antes de qualquer regra (consulta escalar de credor/devedor);
  trava compartilhada do devedor → `FOR UPDATE` da retenção; versão (409), situação (409), segregação (422
  `reversal_hold.self_release`, Admin incluído), motivo e justificativa (422), confirmação (409). `AuditEntry`
  `reversal_hold.released` com o estado anterior/novo, pagamento, estorno, credor e o tamanho da justificativa (nunca
  o texto). Colocação e liberação publicam `TitleStatusChanged` dos títulos retidos (gatilho interno `REVERSAL_HOLD`)
  para o collection reavaliar.
- **Telas**: aba "Estornos em conferência" (payment), selo "Estorno em conferência" (`GET /api/v1/titles/reversal-holds
  ?debtorId=`, `DEBTOR_VIEW` ou `CASE_VIEW`; pagamento só com `PAYMENT_VIEW`) e pendência "Estornos de pagamento ao
  credor para conferir" (`DebtPendingWork`, sem as do próprio autor/informante; vencida depois de
  `app.debt.reversal-hold.overdue-after`, padrão 5 dias). Nunca liberação automática por prazo (RS-113).
- **Credor**: não estorna, não libera nem vê a retenção (RS-119); a API pública omite o motivo `PAYMENT_REVERSAL_HOLD`.
- **Roteiro de rollback** (decisão 1654, [revisar]): voltar para uma versão sem a parte 3 **não** desfaz a V0315 nem a
  V0815 (expand); a versão anterior ignora as retenções pendentes — o contato de cobrança e as ofertas voltam para os
  pares retidos — e não lê casos com o motivo `PAYMENT_REVERSAL_HOLD` (a tolerância a valor desconhecido só existe a
  partir desta versão). Antes de um rollback: listar as retenções `PENDING` na aba "Estornos em conferência", avisar o
  financeiro e, se o rollback for inevitável, suspender manualmente o contato desses pares (restrição de contato do
  credor). Antes da produção, reavaliar um deploy anterior só com a tolerância.

## 16. Estorno do desconto e referência do título para o settlement (`V0318`, 02/12/2026)

Transparência da prestação de contas e arquivo de baixas do portal do credor; decisões 1684, 1690;
[ADR-0013](../../arquitetura/adr/0013-settlement-le-referencia-do-titulo-pelo-debt.md).

- **Desconto referenciado ao pagamento**: `DebtLedgerPort.DiscountApplication` ganhou `paymentId` (construtor antigo
  mantido, referência = acordo). Com ele, `TitleLedger.applyDiscount` grava o `DISCOUNT` com
  `reference_type = 'agreement_payment'` (`TitleLedgerEntry.REF_AGREEMENT_PAYMENT`) e o id do pagamento do acordo; o
  `LedgerPostingJob` do negotiation passa sempre o pagamento. Um novo pagamento que volte a quitar o acordo concede o
  desconto de novo (outra referência; o índice único `uk_title_ledger_reference` não barra).
- **Estorno do desconto** (decisão do responsável de 02/12/2026): novo tipo `LedgerEntryType.DISCOUNT_REVERSAL`
  (débito, positivo; checks `ck_title_ledger_type`/`ck_title_ledger_sign` na `V0318`), `TitleLedger.reverseDiscount`
  (espelha os `DISCOUNT` do pagamento; sem desconto desse pagamento, nada é lançado) e
  `DebtLedgerPort#reverseDiscount(DiscountReversal(titleId, paymentId, reversedAt, reason))`. O `LedgerPostingJob`
  chama depois do `reversePayment` do mesmo pagamento: o saldo do título volta inteiro. Aceito em qualquer situação do
  título (`DebtTitle#requireAcceptsPosting`, como o `REVERSAL`), com o devedor travado antes (decisões 1602/1603: título
  de titular eliminado continua quitado); idempotente por (tipo, referência). `TitleBalance` desconta o estorno de
  `discounted`; não entra no total pago. Auditoria `debt_title.discount_reversed`; gatilho `DISCOUNT_REVERSAL` no
  `TitleStatusChanged`/`title.status_changed`. Desconto lançado antes desta versão (referência = acordo) não é
  estornado. Testes: `TitleLedgerDiscountReversalTest`, `NegotiationAgreementIT`.
- **`debt :: references`** (`application.port.in.references.TitleDisplayReferences`, `TitleDisplayReferenceService`):
  em lote (≤ 1000), só títulos do credor informado (outro credor ou credor fora do escopo → omitido), devolve
  `displayReference` (`displayExternalId` + `/parcela`), `titleReference`, `installmentNumber`, `masked`
  (identificador trocado na anonimização), `contractReference` (forma de exibição do contrato, também mascarada) e
  `currentStatus`. Lê por projeção só de leitura (`TitleDisplayRow`, `ContractDisplayRow`, sem carregar entidades;
  `coalesce(external_id_display, external_id)` = a regra de `displayExternalId`, decisão 1729). Só o settlement usa
  (`ArchitectureTest.onlySettlementReadsTitleDisplayReferences`).
## 17. Qualificação do devedor pessoa jurídica — F1 (`V0319`)

Regra de produto em [qualificacao-devedor-pj.md](../../negocio/qualificacao-devedor-pj.md) (decisões 1760–1767). Nesta
fase o operador consulta as fontes públicas no próprio navegador e só **registra** o que viu; o sistema não faz
nenhuma chamada externa.

- **Tabelas**: `debt.company_verification` (uma linha por verificação: `kind`, `source`, `result`, `verified_on`,
  `reputation_score`/`complaint_count` só na reputação registrada, `note` até 280; imutável) e
  `debt.company_qualification_settings` (uma linha por assessoria: base legal `CREDIT_PROTECTION`/
  `LEGITIMATE_INTEREST`, referência obrigatória para legítimo interesse). RLS e `check` nos catálogos e na reputação.
- **Domínio**: `CompanyVerificationRules` (combinações tipo × fonte × resultado, validade de 180 dias; a data da
  consulta fica entre hoje − 180 dias e hoje) e `CompanyQualificationCalculator` (resumo `ALERT`/`VERIFIED`/
  `PARTIAL`/`NOT_VERIFIED` com os motivos e `stale`; vale a verificação mais recente de cada tipo).
- **Recuperação judicial e falência** não têm registro próprio: o resumo lê o marcador de insolvência (§7, empresa
  inteira) e a ficha leva ao registro do marcador quando o ator pode registrá-lo (`canRegisterInsolvency`).
- **Caso de uso** `CompanyQualificationUseCases` (`CompanyQualificationService`, `CompanyQualificationController`):
  `GET /debtors/{id}/company-qualification` (`DEBTOR_QUALIFY_VIEW`, devedor visível; acesso no log como
  `SENSITIVE_DATA_VIEWED` com `resource=company_qualification`; a observação só com `DEBTOR_VIEW`),
  `POST …/verifications` (`DEBTOR_QUALIFY`, só PJ, base legal registrada, devedor não anonimizado) e
  `GET|PUT|DELETE /company-qualification/settings[/legal-basis]` (`DEBTOR_QUALIFY_MANAGE`).
- **Rastreabilidade**: auditoria `company_verification.recorded` (sem a observação),
  `company_qualification.legal_basis_registered|cleared` e `company_verification.anonymized`; eventos de negócio
  `company.verification_recorded` e `company.qualification_legal_basis_changed`; métrica
  `debt.company_verification.recorded{kind,result}` ([logs-e-metricas.md](../logs-e-metricas.md)).
- **Anonimização**: `CompanyQualificationAnonymizationListener` apaga as verificações do devedor
  (`debt.company-qualification-anonymized`). O registro trava o devedor com trava exclusiva e releitura
  (`refreshForUpdate`, decisões 1481/1602) antes de conferir se ele foi anonimizado e de contar o teto, e a ficha de
  devedor anonimizado sai vazia.
- **Volume** (decisão 1768): no máximo 20 registros por devedor em 24 horas (`company_qualification.daily_limit`,
  contado sob a trava); a ficha lê a mais recente de cada tipo (até cinco linhas) e as 50 últimas do histórico.
- **Fora do score e da oferta**: nenhum outro módulo consome a qualificação nesta fase (decisão 1761).
- **Testes**: `CompanyQualificationCalculatorTest` (critério e combinações), `CompanyQualificationServiceTest` (trava
  antes da conferência da anonimização e da contagem do teto) e `CompanyQualificationIT` (base legal, só PJ, escopo por
  credor, insolvência no resumo, auditoria, log de acesso, teto diário, leitura limitada, anonimização).
- **F2**: a base de referência e a consulta (F2.1) estão no módulo `companyregistry`
  ([companyregistry.md](companyregistry.md)); a verificação automática no `debt` (F2.2a) está no §17.1.
- **Pendências para a F2** (parecer do `arquiteto`, 02/12/2026): migration nova com `origin` (`MANUAL`/`AUTOMATIC`) e
  `source_snapshot` (data da base da Receita) em `company_verification`, com a precedência entre manual e automático
  no `CompanyQualificationCalculator`; e uma ADR, antes de começar, sobre onde guardar a base aberta do CNPJ (tabela
  global de referência × arquivo no S3 com carga filtrada), com custo, job mensal com trava e minimização do quadro de
  sócios.

### 17.1 Verificação automática pela base aberta do CNPJ — F2.2a (`V0321`)

Regra de produto em [qualificacao-devedor-pj.md](../../negocio/qualificacao-devedor-pj.md) §4–§5; decisões 1772, 1773,
1830 e 1837–1846; avaliação preventiva SEG-20261204-51 a -60.

- **Modelo** (`V0321`): `company_verification` ganha `origin` (`MANUAL` padrão/`AUTOMATIC`) e, só na automática,
  `source_snapshot` (primeiro dia do mês da base, igual a `verified_on`), `status_date`, `special_status` (lista
  fechada), `special_status_date`, `legal_nature`, `natural_person`, `opened_on` e `main_cnae`. `check`s: a automática é
  sempre situação cadastral da Receita, sem observação e nunca "não encontrado"; a manual não tem campo da Receita;
  pessoa natural leva só situação, data e natureza. A automática guarda também a carga da base de onde veio
  (`source_load_id`, V0332; decisão 1967): o mês republicado pela Receita depois de descartado é carga nova. Índice
  único parcial `(tenant_id, debtor_id, source_load_id) where origin = 'AUTOMATIC'` (era por mês até a V0332).
  `CompanyVerification.automatic(...)` monta a linha a partir de `RegistryFacts` (o que a Receita disse, no
  vocabulário do `debt`, com o mês e a carga).
- **Precedência** (decisão 1772): vale a mais recente pela data do fato (automática = dia 1º do mês da base); no
  empate, a manual. Automática fora do `RegistryScope` — de mês posterior ao ativo (decisão 1837) ou de carga
  descartada pela plataforma, mesmo com o mês de volta (decisão 1967) — não conta no resumo, na idempotência nem na
  retenção, e aparece no histórico como "base descartada". As cargas descartadas vêm do `companyregistry` a cada
  leitura (`CompanyRegistryLookup#discardedLoads`, lista curta; `CompanyRegistryVerifier#currentScope`); nada é
  marcado nas linhas do `debt`. Se a manual que vale difere da automática do mês ativo, o resumo
  marca `divergent`, as duas contam e a situação da Receita entra no alerta (decisão 1840; SEG-20261204-59).
- **Pessoa natural** (MEI, empresário individual, natureza desconhecida; decisão 1834): com a automática mais recente
  indicando pessoa natural, o resumo só considera a situação cadastral (no máximo `PARTIAL`), a ficha e o histórico só
  mostram esse tipo, o registro manual de outro tipo é recusado (`company_qualification.natural_person`, 422, conferido
  sob a trava) e as verificações manuais de endereço, telefone, presença e reputação são apagadas na gravação da
  automática, com auditoria (decisão 1839).
- **Consulta sob demanda**: `POST /debtors/{id}/company-qualification/registry-check` (`DEBTOR_QUALIFY`). O documento é o
  do devedor carregado sob escopo, nunca do pedido; trava exclusiva e releitura antes de conferir a anonimização (como
  na F1); base legal e base ativa obrigatórias; no mesmo mês devolve a existente sem consultar
  (`ALREADY_VERIFIED`); "não encontrado" não grava nada e fica auditado. A resposta registra `SENSITIVE_DATA_VIEWED`
  (`resource=company_qualification`, `action=registry_check`), como a ficha (SEG-20261205-03). Já consultado o mês em
  uso, o botão some (`canCheckRegistry` falso). Limite de 30 por minuto e 300 por dia por pessoa
  e 3.000 por dia por assessoria (`debt.company_registry_check_usage`, no banco, a recusa desfaz a contagem; linhas com
  mais de 7 dias apagadas pelo agendamento diário; decisão 1841; SEG-20261204-54).
- **Job da carteira** (`CompanyRegistryCheckJob`, `debt.company-registry-check`, um por assessoria com `dedup_key`
  fixa): disparado no fim de cada carga (`completeImport`, junto com o `PortfolioLoaded`), ao registrar a base legal
  (F2.3, decisão 1966) e pelo agendamento diário
  (`CompanyRegistryJobs`, `app.debt.company-registry.daily-cron`, padrão 07:30, depois da troca de mês da base e fora
  da janela noturna), só com base legal registrada. Candidatos: PJ não anonimizada, com documento e título `OPEN` ou
  `SUSPENDED` (carteira ativa, decisão 1844), sem automática do mês, pelo índice parcial `ix_debtor_registry_candidate`
  `(tenant_id, id)` (só PJ ativas; AQ-01). Lotes de 500 em transações próprias (sem transação longa): trava
  compartilhada dos devedores (`for share`, conferida no SQL gerado e em IT) com releitura do documento (só id e
  documento, SEG-20261204-53/-57), releitura de quem já tem a automática, base legal e mês conferidos a cada lote (para
  sem avançar a marca d'água; SEG-20261204-58); contagens somadas só depois do commit do lote. Depois da primeira
  passada, até 3 passadas completas de conferência que pulam os já tentados sem gravação e param quando não há
  candidato novo (pegam carga durante a execução e devedor antigo que ganhou título; RC-01/RC-02). A marca d'água
  (`debt.company_registry_watermark`, decisão 1830) significa "passada completa no mês, sem troca de mês nem retirada da
  base legal"; o que entrar depois da última passada fica para o agendamento seguinte (até cerca de 24 h; CNPJ não
  encontrado é consultado de novo a cada dia do mês, na base local). O
  agendamento diário enfileira sempre (e não só quando o mês muda), o que cobre cadastro manual, assessoria nova, base
  legal registrada depois e a volta ao mês anterior (decisão 1842). O job não chama `ErasedSubjects`: titular eliminado já
  é devedor anonimizado sem documento.
- **Retenção** (decisão 1846): o agendamento diário apaga as automáticas que só repetem a anterior do mesmo devedor,
  de meses anteriores ao mês anterior ao ativo (auditoria `company_verification.retention_purged`, só contagem).
- **Rastro** (decisão 1843): auditoria por verificação na consulta sob demanda; no job, uma auditoria
  (`company_verification.requalification_run`) e um evento de negócio por execução, só com contagens — a linha da
  verificação já registra origem e mês. Métricas `debt.company_registry.check{outcome}` e
  `debt.company_registry.requalification{outcome}`; `debt.company_verification.recorded` ganhou `origin`
  ([logs-e-metricas.md](../logs-e-metricas.md)).
- **Pedido de acesso do titular** (decisão 1767g, trazido para a F2.2 pela decisão 1839): `forDataSubject` devolve todas
  as verificações, com a observação e os campos da Receita, e o `DataSubjectExportBuilder` as inclui em
  `verificacoesDaEmpresa`.
- **Arquitetura**: `debt` passa a depender de `companyregistry :: usecases`; dentro do `debt`, só
  `CompanyQualificationService`, `CompanyRegistryVerifier` e `CompanyRegistryCheckJob` usam a porta
  (`ArchitectureTest#onlyTheQualificationLooksUpTheCompanyRegistryInsideDebt`, SEG-20261204-55).
- **Testes**: `CompanyQualificationCalculatorTest` (precedência, divergência, pessoa natural, mínimo da automática),
  `CompanyQualificationServiceTest` (ordem trava → limite → consulta → gravação, idempotência sem consulta, não
  encontrado auditado, limite, anonimização sob a trava, pessoa natural) e `CompanyRegistryCheckIT` (sob demanda com
  escopo, job da carteira com marca d'água e idempotência, pessoa natural, volta ao mês anterior, sem base legal e verificação da carteira ao registrá-la,
  retenção, limite contado no banco com a recusa que não conta, e a trava `for share` que bloqueia `for update` de outra
  conexão).
### 17.2 Alertas da Receita como pendência prioritária — F2.2b (`V0322`)

Decisões 1772, 1837, 1838, 1840, 1847–1849, 1884 e 1902; avaliação preventiva SEG-20261204-51/-52.

O critério de "aberto que pede revisão" (`JdbcCompanyRegistryAlertQueries.OPEN`) e o escopo por credor (`scope`) estão
repetidos na view `analytics.src_company_registry_alert` do painel "Alertas da Receita" (decisão 1988): mudar um exige
mudar o outro no mesmo commit; `CompanyQualificationIndicatorsIT` compara o painel com a lista em cada escopo.

- **Modelo** (`debt.company_registry_alert`, RLS): um alerta aberto por devedor e tipo — `REGISTRATION` (situação
  `CLOSED`, `UNFIT`, `SUSPENDED` ou `NULL_REGISTRATION`) ou `INSOLVENCY` (`JUDICIAL_RECOVERY` ou `BANKRUPTCY` na situação
  especial; `LIQUIDATION`, `INTERVENTION` e `OTHER` ficam só na ficha, decisão 1834). Guarda a situação e a data dela, o
  mês da base e `branch_only` (filial com a matriz ativa: só conferência, sem sugerir devolução; decisão 1838). Só ids,
  enums e datas; o motivo da dispensa (até 280) não vai para auditoria nem evento e é apagado 12 meses depois da
  dispensa pelo agendamento diário, um lote de 500 por transação fora do pedido do dia (`dismiss_note_purged_at`,
  auditoria `company_registry_alert.note_retention_purged` por alerta, falha em
  `debt.jobs.failures{job=debt.company_registry_alert_note_retention}`; SEG-20261207-03, decisão 1902) — a situação e a data dispensadas ficam e continuam segurando o alerta.
- **Abertura** (`CompanyRegistryAlerts.evaluate`, chamado pelo `CompanyRegistryVerifier` a cada automática gravada, na
  consulta sob demanda e no job): situação diferente de ativa abre o alerta de situação; em filial (ordem ≠ 0001,
  decisão 1847) a matriz é consultada na mesma base e, ativa, o alerta fica só de conferência. Recuperação judicial ou
  falência abre o alerta de insolvência, salvo com o marcador de insolvência já em curso na empresa. A mesma situação
  com a mesma data mantém o alerta aberto; situação diferente fecha o anterior (`SITUATION_CHANGED`) e abre outro. Uma
  dispensa do mesmo fato (situação e data) não volta (decisão 1772), mas a dispensa de uma conferência de filial não
  cobre o alerta completo quando a matriz deixa de estar ativa (decisão 1884).
- **Fechamento**: dispensa com motivo (`POST /company-registry-alerts/{id}/dismiss`, `DEBTOR_MANAGE`, escopo sobre todos
  os credores do devedor, trava e releitura do devedor, recusa de anonimizado; SEG-20261204-52); e na varredura diária
  (`CompanyRegistryJobs.sweepAlerts`, no agendamento das 07:30, em transação própria — uma falha não desfaz o pedido do
  job do dia — com falha em `debt.jobs.failures{job=debt.company_registry_alert_sweep}`): mês posterior ao ativo
  (`MONTH_DISCARDED`; também o alerta aberto por automática de carga descartada, pelo `source_load_id` do alerta,
  V0332), devedor sem título em cobrança (`NO_ACTIVE_TITLES`) e insolvência já no marcador
  (`INSOLVENCY_REGISTERED`). Os devedores do mês descartado — os de alerta aberto e os que tiveram o alerta fechado por
  "situação mudou" por esse mês — são reavaliados pela automática que voltou a valer, em lotes de 500 com transação
  própria (decisão 1837). Por carga descartada, cada fechamento é reavaliado uma vez (nenhum alerta do tipo criado
  depois dele) e só com título em cobrança (decisão 1981). Até a varredura, a lista, a contagem e a ficha (mesmo critério, `findReviewableByDebtorId`)
  já escondem o alerta de devedor sem título e o de insolvência no marcador (decisão 1848). Não há tela de devolução de títulos: o
  alerta orienta pedir a devolução ao credor e fecha sozinho quando não resta título em cobrança (decisão 1848).
- **Lista** (`GET /company-registry-alerts`, `DEBTOR_QUALIFY_VIEW` e `DEBTOR_VIEW`, porque traz a razão social; tela
  `/devedores/alertas-receita` com as mesmas permissões): escopo por
  credor no próprio SQL, na lista e no total (título num credor do escopo ou coobrigação vigente; SEG-20261204-51), a
  conferência de filial por último e o mais antigo primeiro; acesso registrado (`SENSITIVE_DATA_VIEWED`,
  `resource=company_registry_alerts`). Cada linha leva à ficha.
- **Pendência** `debt.company_registry_alerts` ([pendencias.md](pendencias.md)): para quem tem `DEBTOR_MANAGE` ou
  `DEBT_TITLE_MANAGE` e `DEBTOR_QUALIFY_VIEW`; mesma consulta da lista (só contagem e o devedor do único item).
- **Ficha**: o bloco "Situação da empresa" mostra cada alerta com o que fazer, "Registrar o processo" (insolvência, para
  quem pode registrar o marcador) e "Dispensar com motivo" (`canDismissAlerts`).
- **Anonimização**: os alertas são apagados com as verificações (`company_verification.anonymized` com a contagem).
- **Desempenho**: a matriz de uma filial irregular é consultada uma a uma na base (índice pontual) e a avaliação lê os
  alertas abertos do devedor a cada automática gravada; a consulta de insolvência por raiz usa `OR` sobre os processos
  ativos (poucos por assessoria). Juntar as matrizes por lote e separar o `OR` em dois `exists` ficam para quando a
  carteira PJ pedir (pareceres RC-06/RC-07 e AQ-02).
- **Mês descartado e republicado** (decisão 1967, supera a 1849): a idempotência é por devedor e carga, e o que veio de
  carga descartada nunca volta a valer. O alerta aberto por carga descartada fica na lista até a varredura diária do
  dia seguinte (o mesmo prazo da decisão 1837; nada é suspenso por alerta, decisão 1761).
- **Testes**: `CompanyRegistryAlertsTest` (abertura, mesma situação, dispensa lembrada, filial, insolvência com e sem
  marcador, informativas, varredura por mês e por carga descartada), `CompanyRegistryCheckIT#aRepublishedMonthIsANewLoadAndTheDiscardedLoadNeverCountsAgain`, `CnpjUnitsTest` e `CompanyRegistryAlertIT` (job abrindo alertas, filial com matriz
  ativa, escopo por credor na lista e na dispensa, dispensa com escopo parcial recusada e lembrada no mês seguinte, mês
  descartado, devolução dos títulos, troca de situação entre meses, alerta restaurado depois do descarte, contagem da
  pendência fora do escopo, retenção do motivo sem reabrir o fato e anonimização).

### 17.3 Estado guardado da qualificação (`V0335`, F2.3c-1, [ADR 0021](../../arquitetura/adr/0021-estado-guardado-da-qualificacao-pj.md))

- **Tabelas**: `debt.company_qualification_state` (uma linha por devedor PJ com verificação ou marcador de
  insolvência na raiz; linha ausente = "não verificada") com `status`, `registration_result` (a situação que vale:
  a automática do mês ativo quando há divergência, senão a do cadastro), `insolvency_active`, `divergent`,
  `natural_person`, `stale_from` (dia em que a verificação mais antiga entre as últimas de cada tipo passa de 180 dias),
  `registry_snapshot`/`registry_load_id` (mês e carga usados), `computed_at` e `calculator_version`; e
  `debt.company_qualification_transition` (de/para, situação, insolvência, gatilho `MANUAL_VERIFICATION`,
  `AUTOMATIC_VERIFICATION`, `INSOLVENCY_CHANGED` ou `REGISTRY_RECONCILIATION`, instante). Ambas com RLS por tenant e
  sem documento nem nome.
- **Quem grava**: só o `CompanyQualificationStates`, sempre pelo `CompanyQualificationCalculator.stored(...)`
  (`VERSION = 1`; regra no `ArchitectureTest`). Recalcula na mesma transação da verificação manual
  (`CompanyQualificationService.record`), da automática (`CompanyRegistryVerifier.record`: carga, consulta sob demanda
  e job mensal) e da mudança do marcador de insolvência (`InsolvencyService.publish`: todas as unidades da raiz, na
  ordem dos ids, com as linhas das unidades travadas e relidas antes por `lockRegistryDocuments`), sob
  `pg_advisory_xact_lock` por devedor (`QualificationStateLock`; ordem: linha do devedor, depois a trava consultiva).
  Sem base legal (decisão 2052), só o registro manual recalcula, e ele exige a base. Devedor pessoa física ou
  anonimizado não tem estado. Alerta não é gatilho: o calculador não lê alertas.
- **Mudança**: grava a transição (tabela só de acréscimo: sem `update` para a aplicação), a auditoria
  `company_qualification.state_changed` (de/para o resumo, a situação e a insolvência; meta com o gatilho) e a métrica `debt.company_qualification.state_changed{trigger,to}`. Recalcular
  sem mudança só atualiza mês, carga, validade e versão.
- **Conferência diária** (`CompanyRegistryJobs.daily`, depois do pedido do dia e da retenção das automáticas
  repetidas; job `debt.company_qualification_reconcile`; parada sem base legal): lotes de 500 por transação recalculam os
  estados com outro mês ativo, com carga descartada ou apagada pela retenção, com outra versão da regra, calculados
  antes do registro da base legal vigente ou com a insolvência diferente da raiz atual (raiz atribuída depois, unidade
  anonimizada), e preenchem os devedores PJ verificados (ou sob insolvência) sem estado — o preenchimento inicial
  depois da `V0335`. A consulta parte do estado, das verificações e dos processos ativos (nunca do cadastro inteiro).
  Mudanças fora dos gatilhos aparecem no estado em até um dia (decisão 2058). O mês e as cargas descartadas vêm do `RegistryScopes`, que só lê esses
  dois dados do `companyregistry`.
- **Titular e anonimização**: o pedido de acesso traz `resumoDaQualificacao` (resumo, situação, insolvência, vencida,
  calculado em e as mudanças); a anonimização apaga o estado e o histórico junto com as verificações, sob a mesma
  trava do recálculo (`qualificationState` na meta de `company_verification.anonymized`).
- **Consumidores**: a fila do `collection` (§17.4); segmento e campanha, view do `analytics` sobre o estado e as
  transições e agregado no portal ficam para as etapas seguintes. Com a base legal retirada, o estado continua guardado
  e não é lido por eles (decisão 2052).
- **Testes**: `CompanyQualificationCalculatorTest` (validade e divergência no `stored`), `CompanyQualificationIT`
  (paridade com a ficha em cada gatilho, matriz e filial sob insolvência, histórico, auditoria, anonimização,
  preenchimento pela conferência, raiz que mudou fora da insolvência e base legal retirada e registrada de novo),
  `ArchitectureTest` (só o `CompanyQualificationStates` usa os repositórios, SQL sobre as tabelas só no dono, leitura
  do titular só pelo compliance), `CompanyRegistryCheckIT` (carga, mês descartado alcançado pela conferência, MEI no
  pedido do titular).

### 17.4 Leitura do estado para a fila e o segmento (`V0336`, F2.3c-2)

- **Disponibilidade** (decisão 2059): `company_qualification_settings.states_reconciled_at` é preenchido pela primeira
  conferência diária completa depois do registro da base legal e volta a nulo quando a base é registrada de novo ou
  retirada. O resumo só vale como critério com a base registrada e o marcador preenchido.
- **Eventos** (`shared.events.debt`, só identificadores; SEG-20261207-31): `DebtorQualificationChanged(debtorId)`,
  publicado pelo `CompanyQualificationStates` quando o resumo muda; `CompanyQualificationAvailabilityChanged(available)`,
  publicado com `false` ao registrar ou retirar a base quando o critério valia e com `true` ao preencher o marcador.
- **Porta** `CompanyQualificationSegmentationQueries` (`port/in`):
  - `statusOf(ids)`, até 1.000 devedores: resumo dos devedores PJ visíveis e não anonimizados (sem estado =
    `NOT_VERIFIED`); vazio fora da disponibilidade; pessoa física e anonimizado ausentes. Sem checagem de permissão do ator,
    porque o roteamento também roda no comando de quem não vê a qualificação (decisão 2063); os chamadores ficam presos no
    `ArchitectureTest` (`CaseSynchronizer` e `QueueService` do collection).
  - `availability()`: `AVAILABLE`, `NO_LEGAL_BASIS` ou `PENDING_RECONCILIATION`; exige `DEBTOR_QUALIFY_VIEW` de quem
    não é processo do sistema (SEG-20261209-10).
- **Testes**: `CompanyQualificationQueueIT` (collection), `QualificationEventsTest`.

## 18. Motivo padronizado do cancelamento e unidades da empresa (`V0324`, devolução B2B fase A; `V0326`, fase B3)

* `debt_title.cancellation_reason_code` (`CancellationReason`: `PRODUCT_RETURN`, `PAID_TO_CREDITOR`,
  `REGISTRATION_ERROR`, `CREDITOR_AGREEMENT`, `DISPUTE_UPHELD`, `OTHER`; check: só com `status = CANCELLED`, criado `not valid` na V0324 e validado na V0325 para não varrer a tabela sob lock
exclusivo).
  `DebtTitle#cancel(CancellationReason, String)`; `DebtTitleUseCases#cancel(id, reasonCode, reason, version)` audita o
  código; `TitleView.cancellationReasonCode`. Opcional no contrato (decisão 1856): a tela exige; a API pública aceita
  `reasonCode` opcional em `POST /public-api/v1/titles/{id}/cancel` e devolve `cancellationReasonCode` no `TitleDto`
  (fase B3, decisão 1871).
* **Motivo do cancelamento informado pelo credor na carga** (fase B3, decisões 1870 e 1872–1873;
  `V0326`/`V0327`): `debt_title.reported_cancellation_reason_code` (mesmos códigos de `CancellationReason`; `check` só
  dos valores, criado `not valid` na V0326 e validado na V0327, como a V0324/V0325). Gravado por
  `DebtTitle#suspendReportedByCreditor(code, reportedCancellation, reason, lote, instante)` — só com
  `CREDITOR_REPORTED_CANCELLED` (guarda `title.reported_cancellation_reason_invalid`) — e limpo com as demais colunas da
  suspensão em `DebtTitle#moveTo` (reativação, cancelamento, devolução, quitação). Contrato:
  `DebtTitleUseCases#suspendReportedByCreditor(titleId, reportedSituation, reportedCancellationReason, importBatchId,
  reason)` (código inválido ou fora de `CANCELLED` → 422 `title.reported_cancellation_reason_invalid`); a auditoria
  `debt_title.suspended_by_creditor_report` leva `reportedCancellationReasonCode` quando informado. Leitura:
  `DebtTitle#reportedCancellationReason()` (só em `SUSPENDED` com `CREDITOR_REPORTED_CANCELLED`) →
  `TitleView.reportedCancellationReasonCode`; a tela do título mostra "Motivo do credor" e o sugere no cancelamento (o
  `codigo` do atalho da contestação tem precedência). Expand/contract como a `V0314`: a coerência com a suspensão fica no
  domínio; a migration de contract da `V0314` (§14) limpa também esta coluna fora de `CREDITOR_REPORTED_CANCELLED`
  antes dos `check`s de coerência. O título que já estava suspenso não é alterado por uma carga posterior (o motivo de
  uma nova linha `CANCELADO` não é gravado), como o restante da suspensão. A saída da suspensão pela transição manual
  audita também a limpeza de `reportedCancellationReasonCode` (decisão 1875). Limites da troca de versão: uma instância
  anterior à B3 que reative e volte a suspender o título pela carga com `CANCELADO` não limpa a coluna, e o motivo
  antigo reaparece até a próxima transição (só classificação, sem efeito financeiro; aceito enquanto não há produção).
  Voltar para uma versão anterior à B3 depois que algum layout ou mapa da Importação PDF usar `motivo_cancelamento`
  impede o carregamento desse layout (enum desconhecido em `LayoutColumn`, padrão já existente nos campos canônicos).
* Porta `CompanyUnitsQueries#companyUnits(debtorId)` (`CompanyUnitsQueryService`, só leitura): o próprio devedor e os
  outros com o mesmo `document_root_hash` (matriz e filiais); usada pela reincidência das contestações de produto
  (collection, decisão 1854). Não devolve documento nem nome.

## 19. Contestação citada na correção de valor (devolução B2B fase B, decisões 1864, 1865 e 1867)

* Porta `debt :: spi` `TitleDisputeReferences#find(disputeId)` (ADR-0010), implementada pelo collection
  (`DisputeTitleReferences`, só leitura): credor, títulos, `Standing` (`PENDING`, `UPHELD`, `PARTIALLY_UPHELD`,
  `REJECTED`, `WITHDRAWN`), `CreditorAuthorization` do último desfecho do credor, valor autorizado no abatimento e valor
  afetado da alegação. Tipos do debt, traduzidos pelo collection com `switch` exaustivo. O debt injeta por
  `ObjectProvider`, mas **recusa** o pedido com contestação quando a implementação falta.
* Pedido (`register`, título travado): `DisputeReference#supports` (cobre o título, mesmo credor, nem improcedente nem
  retirada); senão `title_amount.dispute_invalid` (422). Antes a referência não era conferida.
* Aprovação (`approve`): confere de novo; senão `title_amount.dispute_no_longer_valid` (409) — decisão 1865.
* `DisputeSupport` (`ApprovalView.dispute` e `GET /titles/{id}/amount-adjustment-dispute?disputeId=`,
  `TITLE_AMOUNT_ADJUST`): situação, desfecho, valores, quantidade de títulos e `valid`; contestação de outro título ou
  credor volta só com o id (`DisputeSupport.invalid`).
* Tela: o atalho da contestação procedente leva só `contestacao`; o diálogo busca o `DisputeSupport` e reduz o
  principal pelo valor autorizado (abatimento) ou afetado (cancelamento parcial), limitado ao saldo e só com um título
  (decisão 1867). Nenhum valor vem pela URL.

## 20. Portal do credor: consulta de títulos (Portal 2, `V0329`, 07/12/2026; ADR 0017)

* **Porta `debt :: creditor`** (`application.port.in.creditor.CreditorTitleQueries`, `CreditorTitleQueryService`): só
  o ator `CREDITOR`, credor do ator, cada método na própria transação somente leitura com o tempo limite das fontes do
  portal (`CreditorPortalReadTimeout`). `search` (busca **exata** pelo número do título ou do contrato de origem no
  credor, `JdbcCreditorTitleSearchReader`; termo canônico de 1 a 80 caracteres sem prefixo reservado, titular
  anonimizado fora; 50 por página por (vencimento, id) com cursor opaco), `title` (outro credor → vazio com
  `SCOPE_DENIED`), `debtorName` (`CREDITOR_DEBTOR_NAME_VIEW`, `SENSITIVE_DATA_VIEWED` com `resource=debtor_name` e o
  título; anonimizado → sem nome e sem registro) e `portfolios`. O record `CreditorTitle` é a lista branca: referência
  de exibição (`displayExternalId`, mascarada pela `externalIdMasked()`), contrato, parcela, vencimento, valores,
  carteira, documento mascarado, situação, motivo codificado do cancelamento, origem da suspensão e o bloqueio por
  contestação — nunca nome, contato, observação, texto do motivo ou lote (decisão 1903).
* **Origem da suspensão** (`debt_title.suspension_origin`, `SuspensionOrigin`, V0329; decisão 1904): gravada na
  transição para `SUSPENDED` e limpa em toda saída de `SUSPENDED`; `DebtTitle#suspend` exige a origem. A carga do
  credor declara a origem pela porta própria `DebtIngestionPort#suspendAtCreditorRequest` (ator de sistema com
  `IMPORT_EXECUTE` → `CREDITOR_IMPORT`); nas demais suspensões a origem vem do tipo do ator
  (`DebtTitleService#suspensionOrigin`: integração = API, pessoa, assistente ou outro job de sistema = assessoria;
  credor e devedor não suspendem; `CREDITOR_PORTAL` reservado ao Portal 3; decisão 1919). Os já suspensos (backfill da
  V0329, por assessoria por causa da RLS forçada; `SuspensionOriginBackfillMigrationIT`): motivo codificado da carga →
  `CREDITOR_IMPORT`; os demais → `AGENCY`.
* **`DebtTitleUseCases#getAll(ids)`** (até 500, só os títulos do escopo, ordenados por id): leitura em lote usada
  pelo collection e pelo payment para resolver os títulos da página do portal.

## 21. Portal do credor: suspensão do título pelo credor e retomada com motivo (Portal 3, `V0330`, 07/12/2026; ADR 0018)

* **Comando do credor** (`debt :: creditor` `CreditorTitleCommands`, `CreditorTitleCommandService`, transação
  obrigatória do portal): `requireCanSuspend(titleId)` sem efeito (`CREDITOR_TITLE_SUSPEND`, título do próprio credor
  senão 404, aberto senão 409 `title.not_open`, já suspenso → 409 `title.already_suspended`) e `suspend(titleId,
  reasonCode, requestId, proof)`: consome o comprovante `TITLE_SUSPEND` (`subjectRef = "title:" + id`), trava a linha
  (`findByIdForUpdate`), confere de novo e suspende com origem `CREDITOR_PORTAL` e `status_reason` montado do código
  (`CreditorSuspension.Reason.statusReason()`, nunca o texto do credor); auditoria `debt_title.suspended` com
  `suspensionOrigin`, motivo, `creditorRequestId`, sessão e instante do MFA; `TitleStatusChanged` como hoje. A linha
  espera no máximo 3 s (`ShortLockWait`) → 429 `title.busy` (decisão 1959). O título guarda o pedido de origem
  (`creditor_suspension_request_id`, `creditor_suspended_at`, `creditor_suspension_reason` — os três juntos, só em
  `SUSPENDED` com origem `CREDITOR_PORTAL`, limpos em toda saída; decisão 1958), que o `creditorrequest` confere antes
  de registrar o pedido e a ficha da assessoria usa para "Ver o pedido". Com "situação do devedor" o `status_reason`
  fica neutro (SEG-20261207-66). Só `DebtTitleService` chama `DebtTitle.suspendAtCreditorRequest` (ArchUnit).
* **O `suspend` genérico recusa o ator do credor e do devedor** (403, `accessScope.denyActorType`); só o comando acima
  suspende a pedido do credor (`ArchitectureTest.onlyTheCreditorCommandSuspendsAtTheCreditorRequest`).
* **Retomada com motivo** (decisão 1935; `V0330`: `creditor_released_at` + `creditor_release_reason`, trio com
  `creditor_released_request_id` e `check`; ficam até a retomada seguinte, porque o aviso ao credor é assíncrono): reativar título com origem `CREDITOR_PORTAL` exige o motivo
  (`CREDITOR_ASKED`, `SITUATION_RESOLVED`, `SUSPENDED_BY_MISTAKE`; a integração grava `CREDITOR_SYSTEM`, que a
  assessoria não pode enviar — 422 `creditor_suspension.release_reason_invalid`, SEG-20261207-67) — sem ele, recusa
  `title.creditor_release_reason_required`. A retomada grava também o pedido retomado (`creditor_released_request_id`,
  trio com o instante e o motivo), por onde o `creditorrequest` acha o pedido de origem. `POST …/titles/{id}/reactivate` aceita o corpo opcional
  `{releaseReason}`; `TitleView.suspensionOrigin` diz à tela quando pedir.
* **Leitura para os pedidos** (`debt :: requests` `TitleRequestContexts`, só do `creditorrequest`:
  `ArchitectureTest.onlyCreditorRequestUsesTitleRequestContexts`): `forCreditor` (outro credor → 404), `forAgencyRead`,
  `forSystem` e `referencesOf` (até 50, titular anonimizado → "Título indisponível"); nenhuma cópia do número no
  pedido.

## 22. Portal do credor: ficha "Devedor" (08/12/2026; ADR 0020)

* **Porta `debt :: creditor` `CreditorDebtorQueries`** (`CreditorTitleQueryService`, `JdbcCreditorDebtorReader`), só
  leitura e sempre com o credor do ator: `anchor(título)` resolve o devedor do título (vazio para outro credor ou
  titular anonimizado) com o documento mascarado e o corte da devolução (`visibleUntil`: `returned_at` do último título
  `RETURNED` quando todos estão devolvidos, decisões 2009 e 2021); `titles(devedor, cursor)` lista os títulos do devedor neste
  credor (situação pela regra do Portal 2; tudo devolvido → "Devolvido", sem ler acordo nem caso); `timeline` com
  `TITLE_RECEIVED`, `TITLE_SUSPENDED`, `TITLE_RELEASED`, `TITLE_SETTLED`, `TITLE_CANCELLED` e `TITLE_RETURNED` (faixa
  110–150) tirados do estado gravado (decisão 2005: sem histórico de situação); `references` e `titleIdsIn` (até 500,
  para o filtro de carteira dos pedidos). Cada fato sai com dia, tipo (ordem única por faixa do dono), id estável e só campos da lista branca; o leitor recebe o devedor, o credor do ator, a carteira opcional, o período e o corte `until` (`shared.paging.TimelineQuery`) e devolve até página + 1 fatos depois da posição do cursor (`dia desc, tipo asc, id desc`).
* O id do devedor só circula até o `creditorportal`; nenhum leitor cita colunas cifradas, nomes ou `external_id`
  (regra no `ArchitectureTest`).
* **`returned_at` e `cancelled_at`** (`V0333` + `V0334`, decisão 2021): `DebtTitle.returnToCreditor(motivo, instante)`
  e `cancel(…, instante)` gravam o instante da transição. Os fatos `TITLE_CANCELLED`/`TITLE_RETURNED` e o corte saem
  dessas colunas, com `coalesce(…, updated_at)` enquanto houver título sem a data; regravar o título depois não move o
  corte. `anchor` devolve também a referência do título âncora (`DebtTitle.displayReference()`, mascarada quando o
  número tem dado pessoal) e `titles` só traz os totais na primeira página (decisão 2023).
- **Expand/contract**: a `V0333` (expand, `lock_timeout` de 5 s) só acrescenta as colunas anuláveis e os `check`s de
  **implicação** `ck_debt_title_returned_at` (`returned_at is null or status = 'RETURNED'`) e `ck_debt_title_cancelled_at`,
  `not valid`, que a versão anterior (que devolve e cancela sem preencher as datas) não viola. A `V0334`, em transação
  própria, preenche os títulos já devolvidos ou cancelados assessoria a assessoria (`set_config`, decisão 849) pelo
  instante da auditoria da transição (`shared.audit_event`, `debt_title.returned`/`debt_title.cancelled`, os únicos
  caminhos para esses status; `updated_at` só como reserva, ex.: trilha expurgada — SEG-20261208-23) e valida os dois
  `check`s. O preenchimento ficou na `V0334`, e não na `V0333`, porque na mesma transação do `ALTER TABLE` a trava
  exclusiva da tabela duraria o `UPDATE` inteiro; na `V0334` o `UPDATE` só trava linhas em status final e o `VALIDATE`
  não bloqueia leituras nem gravações. A leitura sempre usa `coalesce(returned_at, updated_at)` /
  `coalesce(cancelled_at, updated_at)`.
  - **Acompanhamento**: issue [#42](https://github.com/marcoskapp/gestor_cobranca/issues/42), junto com a coerência de
    lote e motivo do §14 (uma só migration de contract na tabela). Leitores do `coalesce(…, updated_at)` a simplificar
    depois do contract: `JdbcCreditorDebtorReader` (dois pontos) e a view `analytics.src_company_returned_title`
    (dias até a devolução, decisão 1997), que então pode ganhar um índice parcial de títulos devolvidos pela data.
  - **Gatilho**: só depois que todas as instâncias rodarem a versão com a `V0333` (troca concluída, nenhuma instância
    antiga no balanceador). Antes disso, uma instância antiga que devolve ou cancela não grava a data e teria a
    transação recusada pelo `check` de igualdade.
  - **Restos da troca**: títulos devolvidos ou cancelados por instâncias antigas durante a troca ficam sem a data. A
    migration de contract os preenche **antes** dos `check`s (mesma regra da `V0334`: auditoria, depois `updated_at`), e
    os `check`s entram `not valid` e depois `validate`:

    ```sql
    -- contract da V0333 (faixa do debt; número definido quando for escrita). Assessoria a assessoria (set_config,
    -- decisão 849), como na V0334:
    update debt.debt_title d
       set returned_at = coalesce((select max(a.occurred_at) from shared.audit_event a
                                    where a.tenant_id = d.tenant_id and a.entity_type = 'debt_title'
                                      and a.entity_id = d.id and a.action = 'debt_title.returned'), d.updated_at)
     where d.status = 'RETURNED' and d.returned_at is null;
    update debt.debt_title d
       set cancelled_at = coalesce((select max(a.occurred_at) from shared.audit_event a
                                     where a.tenant_id = d.tenant_id and a.entity_type = 'debt_title'
                                       and a.entity_id = d.id and a.action = 'debt_title.cancelled'), d.updated_at)
     where d.status = 'CANCELLED' and d.cancelled_at is null;
    alter table debt.debt_title
        add constraint ck_debt_title_returned_at_required
            check (status <> 'RETURNED' or returned_at is not null) not valid,
        add constraint ck_debt_title_cancelled_at_required
            check (status <> 'CANCELLED' or cancelled_at is not null) not valid;
    -- em migration própria (transação própria):
    alter table debt.debt_title validate constraint ck_debt_title_returned_at_required;
    alter table debt.debt_title validate constraint ck_debt_title_cancelled_at_required;
    ```
  - Depois da contract, o `coalesce` da leitura (`JdbcCreditorDebtorReader`) pode sair.
  - **Rollback**: voltar para a versão anterior à `V0333` funciona com as colunas e os `check`s de implicação presentes
    (ela não as grava). Depois da contract, voltar para uma versão anterior a ela exige antes uma migration nova que
    remova os `check`s de igualdade.
