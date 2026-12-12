# Logs e métricas

## 1. Três fluxos separados

| Fluxo | Como gerar | Arquivo / destino | Persistência adicional |
| --- | --- | --- | --- |
| Técnico | logger da classe (`LoggerFactory.getLogger(X.class)`) | `technical.log` → `/gestor-cobranca/<env>/technical` | — |
| Negócio | `BusinessEventLogger.log(BusinessEvent...)` | `business.log` → `/gestor-cobranca/<env>/business` | `shared.business_event` (mesma transação) |
| Acesso | `AccessLogger.log(AccessEvent...)` | `access.log` → `/gestor-cobranca/<env>/access` | `shared.access_log` (transação própria) |

Os appenders são independentes (`additivity=false`): eventos de negócio e de acesso nunca aparecem no log técnico e vice-versa. Todos são JSON de uma linha (`JsonLogFormatter`), prontos para o CloudWatch Logs Insights.

## 2. Campos

Comuns: `@timestamp`, `level`, `stream`, `logger`, `thread`, `service`, `env`, `instance`, `message`, e do contexto (MDC) `requestId`, `tenantId`, `actorId`, `sessionId`, `clientIp`, `userAgent`, `route`, `process` (jobs).

- **Técnico, por requisição** (`logger=http.request`): `http.method`, `http.route` (padrão, sem ids), `http.status`, `durationMs`, `slow=true` acima de 2 s.
- **Negócio**: `eventType`, `eventId`, `occurredAt`, `creditorId`, `portfolioId`, `debtorId`, `caseId`, `referenceType`, `referenceId`, `channel`, `amount`, `durationMs`, `attr.*`.
- **Acesso**: `eventType`, `success`, `actorType`, `principal` (mascarado), `detail.*`.

Dados pessoais são mascarados automaticamente na mensagem; pares chave-valor devem conter apenas ids e valores não pessoais. O CNPJ alfanumérico é reconhecido pelo detector único `shared.domain.DocumentPatterns` (forma pontuada sempre; sem pontuação, só com o dígito verificador conferido), o mesmo usado no texto enviado à IA, nos templates e no mascaramento para exibição (issue #41, decisão 1776).

## 3. Catálogo de eventos de negócio

Definido em `shared/logging/business/BusinessEventTypes`. Os nomes são contrato com painéis e consultas — não renomear. Ao criar um tipo, adicione-o à tabela abaixo.

| Domínio | Eventos |
| --- | --- |
| Estrutura | `creditor.created`, `portfolio.created` (`regime`), `portfolio.status_changed`, `portfolio.regime_changed` (`from`, `to` — consumo × empresarial, cobrança B2B §6), `policy.published` |
| Ingestão | `import.started`, `import.completed`, `import.failed`, `import.cancelled`, `import.batch_blocked`, `import.file_request_sent`, `import.format_confirmed`, `import.totals_matched`, `import.totals_mismatch`, `import.alerts_detected`, `import.outliers_reviewed`, `import.review_committed`, `import.review_approved`, `import.review_rejected`, `pdf_import.received`, `pdf_import.map_proposed`, `pdf_import.map_reused`, `pdf_import.map_edited`, `pdf_import.map_approved`, `pdf_import.imported`, `pdf_import.discarded`, `pdf_import.mapping_failed` |
| Dívida | `debtor.consolidated`, `debtor.insolvency_registered`, `debtor.insolvency_converted`, `debtor.insolvency_ended`, `company.verification_recorded`, `company.qualification_legal_basis_changed`, `company.registry_requalification_completed`, `company.registry_alert_opened`, `company.registry_alert_closed` (§3.2), `contact.received_new`, `contact.first_attempt` (§3.2b), `title.status_changed`, `collateral.registered`, `collateral.status_changed`, `collateral.appraised`, `obligation_party.registered`, `title.prescription_interrupted`, `title.prescription_approaching`, `title.amount_adjustment_requested`, `title.amount_adjusted`, `title.amount_adjustment_rejected`, `title.amount_divergence_detected`, `title.amount_divergence_resolved` |
| Operação | `case.opened`, `case.assigned`, `queue.distributed`, `case.status_changed`, `case.eligibility_changed`, `case.closed`, `interaction.recorded`, `interaction.follow_up`, `contact.effective`, `callback.scheduled`, `callback.kept`, `callback.missed`, `promise.registered`, `promise.kept`, `promise.broken`, `dispute.opened`, `dispute.repeat_flagged`, `dispute.return_awaited`, `dispute.return_overdue`, `dispute.return_closed`, `dispute.resolved` |
| Negociação | `negotiation.simulated`, `proposal.created`, `proposal.approval_requested`, `proposal.handoff_requested`, `proposal.approved`, `proposal.rejected`, `proposal.accepted`, `proposal.expired`, `term_template.published`, `term_template.retired`, `agreement.formalized`, `agreement.settled`, `agreement.broken`, `agreement.renegotiated`, `agreement.cancelled`, `agreement.break_suspended`, `agreement.break_suspension_ended`, `installment.overdue`, `installment.paid` |
| Pagamentos | `payment_instruction.created`, `payment.informed`, `payment.confirmed`, `payment.rejected`, `payment.reconciled`, `payment.reallocated`, `payment.divergence`, `payment.reversed` |
| Prestação de contas (settlement) | `commission.accrued`, `commission.reversed`, `commission.rules_published`, `settlement.receipt_pending_rules`, `settlement.calculated`, `settlement.adjusted`, `settlement.closed`, `settlement.exported`, `settlement.sent`, `settlement.acknowledged`, `settlement.contested`, `settlement.transfer_recorded` |
| Remuneração variável (incentive) | `attribution.recorded`, `commission.forecast`, `commission.entry_posted`, `commission.entry_cleared`, `commission.entry_reversed`, `commission.period_closed`, `commission.statement_disputed`, `commission.statement_adjusted`, `commission.statement_approved`, `commission.statement_exported`, `commission.plan_published`, `quality.evaluated`, `tier.round_proposed`, `tier.round_published`, `tier.round_expired` |
| Comunicação | `message.sent`, `message.delivered`, `message.read`, `message.failed`, `message.replied`, `message.received`, `message.blocked`, `conversation.started`, `conversation.handoff`, `conversation.closed`, `template.published` |
| Campanhas | `campaign.activated`, `campaign.paused`, `campaign.finished`, `campaign.step_executed`, `campaign.step_skipped`, `campaign.replied`, `campaign.cadence_exhausted`, `experiment.variant_assigned` |
| Compliance | `contact.opt_out`, `contact.restricted`, `contact.restriction_revoked`, `contact.denied`, `data_subject_request.opened`, `data_subject_request.completed`, `retention.run_completed`, `creditor_erasure_notice.opened`, `creditor_erasure_notice.notified`, `erased_subject.return_refused`, `erased_subject.return_reviewed`, `vulnerability.registered`, `vulnerability.retired`, `vulnerability.capacity_changed`, `vulnerability.suggested`, `vulnerability.suggestion_resolved` (§3.1a) |
| Reclamações (complaint) | `complaint.registered`, `complaint.assigned`, `complaint.answered`, `complaint.closed`, `complaint.overdue`, `complaint.evidence_scanned` (§3.15) |
| Mensagens do credor (creditorrequest) | `creditor_request.message_sent`, `creditor_request.message_answered`, `creditor_request.document_quarantined`, `creditor_request.document_released`, `creditor_request.document_infected`, `creditor_request.document_attached`, `creditor_request.daily_limit` (§3.17); instruções do Portal 3: `creditor_request.opened`, `creditor_request.immediate_action_applied`, `creditor_request.acknowledged`, `creditor_request.completed`, `creditor_request.declined`, `creditor_request.triaged`, `creditor_request.resumed` (§3.18) |
| Jurídico (legal) | `legal.matter_referred`, `legal.stage_changed`, `legal.matter_assigned`, `legal.viability_assessed`, `legal.authorization_requested`, `legal.authorization_decided`, `legal.measure_registered`, `legal.measure_status_changed`, `legal.lawsuit_filed`, `legal.movement_recorded`, `legal.recovery_recorded`, `legal.deadline_created`, `legal.deadline_approaching`, `legal.deadline_met`, `legal.deadline_missed`, `legal.hearing_scheduled`, `legal.hearing_held`, `legal.expense_recorded`, `legal.expense_cancelled`, `legal.expense_reimbursed`, `legal.agreement_linked`, `legal.agreement_broken`, `legal.titles_settled`, `legal.prescription_alert`, `legal.matter_closed` |
| Telefonia (telephony) | `call.dialed`, `call.blocked`, `call.completed`, `call.abandoned`, `call.tabulated`, `call.recording_stored`, `dialer.campaign_activated`, `dialer.campaign_paused`, `dialer.campaign_finished`, `agent.presence_changed` |
| Assistente de IA (assistant) | `assistant.replied`, `assistant.handoff` (publicado pelo communication na transferência), `assistant.handoff_triggered`, `assistant.draft_proposed`, `assistant.approval_requested`, `assistant.guardrail_blocked`, `assistant.reply_blocked`, `assistant.turn_failed`, `assistant.policy_retired`, `assistant.portfolio_disabled`, `assistant.review_recorded`, `assistant.pix_issued`, `assistant.pix_denied`, `assistant.pix_suggested`, `assistant.pix_delivery`, `assistant.pix_paid`; `policy.published` com `policyKind = assistant` |
| Portal de autonegociação (portal) | `portal.accessed`, `portal.simulated`, `portal.agreement_formalized`, `portal.pix_issued`, `portal.payment_confirmed`, `portal.service_requested`, `portal.dispute_registered`, `portal.representative_declared`, `portal.configuration_changed` (§3.10) |
| Portal do credor (identity) | `creditor_portal.toggled`, `creditor_portal.user_invited`, `creditor_portal.user_activated`, `creditor_portal.user_revoked`, `creditor_portal.login`, `creditor_portal.reconciliation_exported` (settlement) (§3.16) |
| Chat de suporte (helpdesk) | `helpdesk.question_answered`, `helpdesk.question_unanswered`, `helpdesk.feedback_recorded`, `helpdesk.ticket_drafted`, `helpdesk.ticket_opened`, `helpdesk.ticket_cancelled` (§3.12) |
| Score (scoring) | `score.calculated`, `score.batch_completed`, `score.training_completed`, `score.model_promoted`, `score.model_rejected`, `score.drift_detected`, `score.cohort_measured`, `score.reviewed` |
| Minhas pendências (pendingwork) | `pending_work.observed` (§3.11) |
| API pública (publicapi) | `public_api.token_created`, `public_api.token_revoked`, `public_api.token_rotated`, `public_api.token_paused`, `public_api.token_resumed`, `public_api.statement_closed`, `public_api.records_processed` (§3.13) |
| Faturamento da plataforma às assessorias (publicapi) | `platform_billing.policy_defined`, `platform_billing.statement_closed` (§3.14) |

### 3.1 Atributos dos eventos de compliance

| Evento | Quando | Atributos |
| --- | --- | --- |
| `contact.opt_out` / `contact.restricted` | restrição de contato criada (opt-out ou demais tipos) | `type`, `source`, `temporary`, `contactSpecific`, `fromInteraction` (falecimento informado no atendimento); `channel` |
| `contact.restriction_revoked` | restrição revogada | `type`, `activeDays` |
| `contact.denied` | `ContactGate.authorizeAndRecord` negou um contato | `origin`, `reasons` (lista separada por vírgula); `channel` |
| `data_subject_request.opened` / `.completed` | solicitação de titular aberta / encerrada (concluída ou recusada) | `type`, `dueDays`; no encerramento `outcome`, `rejectionCause`, `withinDeadline`, `durationMs`; na conclusão a partir da resposta sugerida, `fromDraft=true` e `draftEdited` (o texto foi alterado) — conformidade.md §8.3 |
| `retention.run_completed` | execução de retenção concluída (simulada ou efetiva) | `category`, `trigger`, `dryRun`, `candidates`, `eligible`, `processed`, `retained`, `failed` |
| `erased_subject.return_refused` / `.return_reviewed` | titular eliminado a pedido que a carga ou o cadastro tentou trazer de volta, recusado (conformidade.md §10.3) / tentativas revisadas: recusa mantida ou retorno liberado (§10.5) | na recusa, `creditor_id` (na carga), referência `import_batch`; `source` (`IMPORT`, `DEBTOR_FORM`, `CO_OBLIGOR_FORM`), `subjects`, `lines`; na revisão, `outcome` (`KEPT`, `RELEASED`) e `returns`. Nunca o pedido, o documento nem o índice |
| `creditor_erasure_notice.opened` / `.notified` | aviso ao credor da anonimização aberto (no portão da eliminação) / registrado como enviado (conformidade.md §9) | `creditor_id`; `origin` (`DATA_SUBJECT_REQUEST`, `RETENTION`), `titles`; no registro, `channel`, `durationMs` (da anonimização ao aviso) e `batch` (tamanho da remessa, só no registro em lote; também na auditoria). Sem devedor, referência de título ou texto |

### 3.1a Atributos dos eventos do marcador de vulnerabilidade (compliance)

O marcador pode ser dado sensível (saúde, LGPD art. 11): **os eventos não levam o devedor** (`debtor_id` nulo) **nem a
categoria** (decisão 1061). Referência opaca `vulnerability_marker` ou `vulnerability_suggestion`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `vulnerability.registered` | marcador registrado (manual ou confirmando a sugestão do assistente) | `source`, `legalBasis`, `withCapacity`, `fromSuggestion` |
| `vulnerability.retired` | marcador retirado ou apagado | `reason`, `erased` (revogação do consentimento ou pedido do titular), `activeDays` |
| `vulnerability.capacity_changed` | capacidade de pagamento declarada alterada | `withCapacity` |
| `vulnerability.suggested` | sugestão criada pelo gatilho `VULNERABILITY` do assistente | `origin`; `creditor_id` da conversa |
| `vulnerability.suggestion_resolved` | sugestão confirmada ou dispensada | `outcome` (`CONFIRMED`/`DISMISSED`), `origin`, `hoursPending` |

Log de acesso: `SENSITIVE_DATA_VIEWED` (`resource=debtor`, `view=data_subject_response_draft`, `requestId`, `requestType`, `recipients`) a cada resposta sugerida montada para o titular (conformidade.md §8.3) — só quando a pessoa pede ("Montar resposta sugerida"), nunca ao abrir a solicitação; log técnico WARN `Fonte de compartilhamento indisponível` (`source`, `error` — classe da exceção —, `rootCause` — classe da causa mais específica, `NestedExceptionUtils.getMostSpecificCause` — e `sqlState` — da primeira `SQLException` da cadeia, ex.: `57014` tempo esgotado, `42P01` tabela ausente; nulo fora do banco) quando uma fonte de `shared.privacy` falha. A mensagem da exceção não vai ao log (pode trazer parâmetros da consulta). Auditoria `retention_policy.reset_to_default` ("Usar o padrão" na retenção: prazo efetivo antes e depois e a origem), sem evento de negócio nem métrica nova.

Log de acesso: `SENSITIVE_DATA_VIEWED` (`resource=vulnerability_marker`, `view` = `debtor` ou `list`, `debtorIds` = os
devedores com categoria sensível exibidos) quando saúde é exibida a quem tem `VULNERABILITY_SENSITIVE_VIEW`. Na trilha
de auditoria a categoria sensível aparece como `SENSITIVE`.

Log de acesso: `SENSITIVE_DATA_VIEWED` (`resource=restricted_queue_cases`, `queueId`) uma vez por consulta à lista de
casos filtrada por fila restrita (critério de situação da empresa; collection.md §3.1, SEG-20261209-14), sem a lista de
devedores. A mudança de fila pela situação é registrada como qualquer roteamento (histórico de atribuição
em modo `ROUTING`, auditoria `collection_case.assigned` e `CaseAssignmentChanged`), sem o resumo e sem o gatilho
(SEG-20261209-21).

### 3.2 Atributos dos eventos de garantias, partes e prescrição (debt)

Nenhum evento leva placa, RENAVAM, chassi, matrícula, documento ou nome: apenas ids, enums e datas.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `collateral.registered` | garantia cadastrada (manual ou carga) | `type`, `assetKind`, `originContractId`, `source` (`MANUAL`/`IMPORT`) |
| `collateral.status_changed` | mudança de situação validada | `type`, `from`, `to`; `amount` = valor recuperável estimado |
| `collateral.appraised` | avaliação registrada | `type`, `appraisalSource`, `appraisalDate`, `estimatedValue`; `amount` = valor da avaliação |
| `obligation_party.registered` | coobrigado incluído no contrato | `role`, `originContractId`, `principalDebtorId`, `personType`, `source`; `debtorId` = coobrigado |
| `title.prescription_interrupted` | interrupção registrada (manual ou módulo legal) | `type`, `origin` (`MANUAL`/`LEGAL`), `hasEvidence`, `executionEstimatedDate`, `collectionEstimatedDate`, `extended` (alguma data estimada foi adiada); `amount` = saldo em aberto |
| `title.amount_adjustment_requested` | correção manual do valor aguardando aprovação (acima do limite, sozinha ou somada às reduções recentes do título, ou aumento) | `adjustmentId`, `reason`, `approvalMode`, `direction` (decrease/increase), `principalChanged`, `withDispute`, `withEvidence`, `cumulativeLimit` (a redução caberia sozinha, mas não somada às aplicadas sem segunda pessoa no título na janela); `amount` = variação do saldo |
| `title.amount_adjusted` | correção aplicada (no registro ou na aprovação) | os mesmos + `components` (lista), `hoursPending` (só com aprovação) |
| `title.amount_adjustment_rejected` | correção recusada por quem aprova | os mesmos + `hoursPending` |
| `title.amount_divergence_detected` | carga com principal diferente do corrigido manualmente (correção mantida) | `divergenceId`, `occurrences`, `importBatchId`; `amount` = informado − corrigido |
| `title.amount_divergence_resolved` | divergência decidida (`KEPT_MANUAL`, `ACCEPTED_CREDITOR`) ou encerrada pela carga (`RESOLVED_BY_CREDITOR`) | `divergenceId`, `decision`, `daysOpen`, `occurrences` |
| `debtor.insolvency_registered` | recuperação judicial, extrajudicial ou falência registrada para o devedor PJ (cobrança B2B §7) | `kind`, `daysSinceFiled`; `debtorId`; sem número do processo nem texto livre |
| `debtor.insolvency_converted` | recuperação judicial convolada em falência | `from`, `to`, `daysInRecovery` |
| `debtor.insolvency_ended` | processo encerrado (a cobrança volta a ser avaliada) | `kind`, `activeDays` |
| `company.verification_recorded` | verificação da empresa devedora registrada (qualificação do devedor PJ: manual na F1; consulta sob demanda à base do CNPJ na F2.2) | `kind`, `source`, `result`, `origin` (`MANUAL`/`AUTOMATIC`), `summary` (resumo depois do registro); `debtorId`; sem a observação nem o CNPJ |
| `company.registry_alert_opened` | alerta da Receita aberto para revisão humana (F2.2b) | `kind` (`REGISTRATION`/`INSOLVENCY`), `situation`, `branchOnly`; `debtorId`; nenhum CNPJ |
| `company.registry_alert_closed` | alerta da Receita encerrado | `kind`, `reason` (`DISMISSED`, `INSOLVENCY_REGISTERED`, `NO_ACTIVE_TITLES`, `SITUATION_CHANGED`, `MONTH_DISCARDED`), `daysOpen`; `debtorId`; sem o motivo digitado |
| `company.registry_requalification_completed` | execução do job da carteira pela base do CNPJ numa assessoria (F2.2; uma por execução, não por devedor) | `referenceMonth`, `trigger` (`portfolio_loaded`/`legal_basis_registered`/`daily`), `completed`, `candidates`, `recorded`, `notFound`, `alreadyVerified`, `skipped`, `notActive`, `naturalPerson`, `personalDataErased`; nenhum devedor nem CNPJ |
| `company.qualification_legal_basis_changed` | base legal da qualificação de empresas registrada ou retirada | `action` (`registered`/`cleared`), `legalBasis`; sem a referência da avaliação |
| `title.prescription_approaching` | varredura diária: data estimada entrou na janela da regra (uma vez por data) | `claim` (`EXECUTION`/`COLLECTION`), `instrumentType`, `executiveTitle`, `estimatedDate`, `daysRemaining`, `ruleValidated`, `titleStatus`; `amount` = saldo em aberto |

Auditoria da carga do credor (H07 parte 2b, `V0314`): `debt_title.settled_by_import` (a redução de principal da carga zerou o saldo: `status` antes e depois, `settledByImportBatchId`, `importBatchId`), `debt_title.suspended_by_creditor_report` (o credor informou o título como pago ou cancelado; entrada única da transição, no lugar do `debt_title.suspended`: `status` antes e depois, `suspensionReasonCode`, `suspensionImportBatchId` e, quando a carga informa o motivo do cancelamento, `reportedCancellationReasonCode` — decisões 1870 e 1872; ator sistema — decisão 1632) e, quando o título sai da situação, a mudança de `settledByImportBatchId` ou de `suspensionImportBatchId` (no lançamento do razão que o reabre ou tira da suspensão, `TitleLedger.Posting`, ou na transição manual). Só ids e enums.

Estorno do desconto (02/12/2026, `V0318`, decisão 1690): auditoria `debt_title.discount_reversed` (`entryType = DISCOUNT_REVERSAL`, `referenceType = agreement_payment`, `referenceId` = pagamento do acordo, status e saldo antes e depois, valor por componente); o `title.status_changed` causado por ele leva `trigger = DISCOUNT_REVERSAL`. Só ids, enums e valores.

Auditoria da correção de valor (decisão 810): `title_amount.requested`, `adjusted`, `applied`, `rejected`, `cancelled`, `divergence_detected`, `divergence_resolved`; do limite da assessoria: `title_amount.settings_updated` (redução ou manutenção do limite, que vale na hora; `discardedProposal` quando descarta uma proposta de aumento em aberto), `title_amount.settings_proposed` (aumento proposto, que **não** muda o limite vigente: antes e depois de `proposedThreshold`, mais `approvalThreshold` vigente), `title_amount.settings_confirmed` (outra pessoa confirmou: antes e depois de `approvalThreshold`, `proposedBy`) e `title_amount.settings_proposal_expired` (job diário `debt.amount_threshold_proposal_expiry`, ator sistema: proposta vencida sem confirmação descartada; antes e depois de `proposedThreshold`, mais `approvalThreshold` vigente, `proposedBy` e `proposedAt`). `title_amount.requested` leva `cumulativeLimit` (limite acumulado por título).

Auditoria da verificação automática pela base do CNPJ (qualificação F2.2; debt.md §17.1): `company_verification.recorded` também na consulta sob demanda (com `origin`, `sourceSnapshot`, `specialStatus`, `legalNature`, `naturalPerson` e `meta.trigger=on_demand`), `company_verification.registry_checked` (consulta sob demanda que não achou o CNPJ: `outcome=NOT_FOUND`, `referenceMonth`; nada é gravado), `company_verification.natural_person_erased` (a Receita confirmou pessoa natural e as verificações manuais de endereço, telefone, presença e reputação foram apagadas: `verifications`, `sourceSnapshot`), `company_verification.retention_purged` (retenção das automáticas repetidas, decisão 1846: `verifications`, `keepFrom`) e `company_verification.requalification_run` (uma por execução do job, com as mesmas contagens do evento `company.registry_requalification_completed`). Log técnico INFO `Verificação automática da carteira pela base do CNPJ` (`referenceMonth`, `trigger`, `completed`, `candidates`, `recorded`, `notFound`) e ERROR `Falha ao agendar a verificação automática pela base do CNPJ` (`tenantId`, `job=debt.company_registry_daily`, também em `debt.jobs.failures`). Log de acesso `SENSITIVE_DATA_VIEWED` (`resource=company_qualification`, `resourceId`, `action=registry_check`) em toda consulta sob demanda, inclusive a já feita no mês, e (`resource=company_registry_alerts`, `returned`) ao abrir a lista de alertas. Auditoria dos alertas da Receita (F2.2b): `company_registry_alert.opened` (tipo, situação e data, `branchOnly`, mês), `company_registry_alert.closed` (motivo de sistema) e `company_registry_alert.dismissed` (tipo, situação, `hasNote`; sem o motivo digitado), `company_registry_alert.note_retention_purged` (por alerta, só `retentionMonths`: o motivo da dispensa apagado 12 meses depois, decisão 1902; ator sistema; falha: log técnico ERROR `Falha na retenção do motivo da dispensa dos alertas da Receita` com `tenantId` e `job=debt.company_registry_alert_note_retention`, e `debt.jobs.failures{job=debt.company_registry_alert_note_retention}`). Falha da varredura diária dos alertas: log técnico ERROR `Falha na varredura dos alertas da Receita` (`tenantId`, `job=debt.company_registry_alert_sweep`) e `debt.jobs.failures{job=debt.company_registry_alert_sweep}`. Estado guardado da qualificação (F2.3c-1; debt.md §17.3): auditoria `company_qualification.state_changed` (`resourceType=debtor`; de/para do resumo, de `registrationResult` e de `insolvencyActive`, meta `trigger` — `MANUAL_VERIFICATION`, `AUTOMATIC_VERIFICATION`, `INSOLVENCY_CHANGED` ou `REGISTRY_RECONCILIATION`; ator sistema na conferência diária) a cada mudança de resumo, situação ou insolvência; `company_verification.anonymized` leva `verifications`, `alerts` e `qualificationState` (estado e histórico apagados). Falha da conferência diária: log técnico ERROR `Falha na conferência do estado guardado da qualificação` (`tenantId`, `job=debt.company_qualification_reconcile`) e `debt.jobs.failures{job=debt.company_qualification_reconcile}`. Nenhum CNPJ em auditoria, evento, log ou métrica.

### 3.2b Atributos dos eventos de contato recebido na carga (debt)

Sem valor de contato nem documento: só ids, tipos e datas ([desenho/contatos-recebidos.md](desenho/contatos-recebidos.md) §5).

| Evento | Quando | Atributos |
| --- | --- | --- |
| `contact.received_new` | devedor que já existia recebeu contato novo numa carga (um por devedor e linha que trouxe contato novo) | `debtorId`; `referenceType = import_batch`, `referenceId` = carga; quantidade por tipo: `phone`, `email`, `address` |
| `contact.first_attempt` | primeira tentativa por um contato (qualquer contato, novo ou antigo — base da comparação novo × antigo da inteligência de contato) | `debtorId`; `referenceType = debtor_contact`, `referenceId` = contato; `channel` (do uso: `PHONE`, `WHATSAPP`, `EMAIL`, `SMS`…); `contactType`, `receivedAfterRegistration`, `effective` |

Auditoria: `debtor_contact.created` ganha `receivedAfterRegistration`; alteração do prazo da janela →
`contact_novelty_settings.updated` (antes e depois de `windowDays`, `customizedBefore`). O reenvio (mesmo contato numa
carga posterior) só atualiza `last_received_at`/`last_import_batch_id` e conta na métrica `debt.contacts.received{kind=resent}`.

### 3.2a Atributos dos eventos de ingestão

Referência `import_batch`/id do lote, `creditorId`, `portfolioId`; nenhum dado de devedor. Ator: sistema (o processamento é assíncrono); quem enviou o lote vai em `requestedBy`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `import.started` | leitura prévia concluída, antes da primeira gravação | `source` (`CSV`/`XLSX`/`API`), `mode` (`IMPORT`/`VALIDATE_ONLY`), `layoutCode`, `layoutVersion`, `totalRows`, `fileSize`, `forced`, `reprocess`, `ignoredColumns`, `requestedBy` |
| `import.completed` | lote concluído (`COMPLETED`, `COMPLETED_WITH_ERRORS` ou `VALIDATED`) | `source`, `mode`, `status`, `layoutCode`, `totalRows`, `rowsRead`, `rowsValid`, `rowsWithError`, `errors`, `warnings`, `debtorsCreated`, `debtorsUpdated`, `titlesCreated`, `titlesUpdated`, `titlesUnchanged`, `titlesSkipped`, `titlesSuspended`, `errorRate` (%), `requestedBy`; `amount` = principal das linhas válidas; `durationMs` |
| `import.failed` | arquivo inválido, carteira sem aceitar cargas, falha técnica persistente ou arquivo sem linhas | os de `import.completed` + `failureCode` |
| `import.cancelled` | cancelado na fila (`phase=queued`) ou em processamento | os de `import.completed` |
| `import.file_request_sent` | pedido de novo arquivo ao credor registrado para lote bloqueado (importacao.md §8.2) | `creditor_id`, `portfolio_id`; `channel`, `durationMs` (do bloqueio ao pedido) |
| `import.batch_blocked` | lote bloqueado por titular anonimizado (importacao.md §8.2) | `creditor_id`, `portfolio_id`; `effect` (`CANCELLED_NOW`, `STOP_REQUESTED`, `ALREADY_FINISHED`, `FOUND_IN_LOAD` — achado na própria carga), `lines`. Sem devedor nem referência de título. O lote cancelado na fila pelo bloqueio (`CANCELLED_NOW`) só aparece aqui; o que estava em processamento também gera `import.cancelled` no encerramento |

Conferência da importação (`docs/tecnico/desenho/importacao.md`): referência `import_review`/id da conferência (exceto o `import.totals_mismatch` da API, com `import_batch`), `creditorId`, `portfolioId`; ator = usuário (análise: sistema). Nenhum dado de devedor — só contagens, valores agregados e nomes de coluna.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `import.format_confirmed` | usuário confirma/decide a leitura das colunas monetárias | `batchId`, `decisions` (coluna → opção), `statuses` (coluna → `NOT_NEEDED`/`DETECTED`/`INFERRED`/`AMBIGUOUS`/`MIXED`), `decisionRequired`, `textValues`, `newPreview`, `requestedBy` |
| `import.totals_matched` / `import.totals_mismatch` | conferência de totais (`origin` = `REVIEW` ou `API`) | `batchId`, `measures`, `mismatched`, `scaleExponent` (n da razão 10ⁿ, ou nulo), `alternativeMatch`, `attempt`, `requestedBy`; `amount` = principal calculado |
| `import.alerts_detected` | análise de valores concluída | `batchId`, `alerts`, `stored`, `truncated`, `byType`, `reference` (referência → linhas), `rowsAnalyzed` |
| `import.outliers_reviewed` | efetivação pedida (resumo da revisão) | `batchId`, `alerts`, `byType` (tipo → situação → quantidade), `rowsExcluded`, `requestedBy` |
| `import.review_committed` | efetivação pedida | `batchId`, `rows`, `rowsToImport`, `rowsWithError`, `rowsExcluded`, `newTitles`, `existingTitles`, `approvalRequired`, `previews`, `totalsChecks`, `totalsMismatches`, `forced`, `requestedBy`; `amount` = principal a importar |
| `import.review_approved` / `import.review_rejected` | decisão da segunda pessoa | `batchId`, `requestedBy`, `approvedBy`/`rejectedBy`, `waitMinutes` |

Importação PDF inteligente (`docs/tecnico/desenho/importacao-pdf.md` §9; referência `pdf_import`; nenhum atributo leva valor do devedor):

| Evento | Quando | Atributos |
| --- | --- | --- |
| `pdf_import.received` | PDF aceito e guardado | `channel` (`SCREEN`/`PUBLIC_API`), `pages`, `textLayer`, `fileSize` |
| `pdf_import.map_proposed` / `pdf_import.map_reused` | mapa aplicado pela IA (ou leitura visual) / mapa salvo do credor aplicado sem IA | `origin` (`AI`, `VISUAL`, `TEMPLATE`), `revision`, `pages`, `textLayer`, `records`, `debtors`, `totalsMatch`, `blocking`, `templateId`, `aiCalls`, `inputTokens`, `outputTokens`, `aiCost`, `aiCurrency`, `model`; `amount` = principal extraído; `durationMs` |
| `pdf_import.map_edited` | usuário aplicou um mapa editado | `revision`, `records`, `totalsMatch`, `mapProblems` |
| `pdf_import.map_approved` | "Concordo, importar" | `origin`, `revision`, `userEdits` (revisões do usuário), `templateId`, `totalsMatch`, `totalsJustified` |
| `pdf_import.imported` | lote canônico gerado e conferência aberta | `reviewId`, `records`, `excluded`, `debtors`, `balanceTotal`, `pages`, `origin`, `aiCost`, `aiCurrency`, `inputTokens`, `outputTokens`; `amount` = principal a importar; `durationMs` = do recebimento à aprovação |
| `pdf_import.discarded` | importação descartada | `previousStatus`, `origin`, `revision` |
| `pdf_import.mapping_failed` | sem mapa (IA desligada, indisponível, proposta inválida) ou sem leitura (PDF sem texto e sem IA) | `code`, `pages`, `textLayer`; `durationMs` |

### 3.3 Atributos dos eventos de remuneração variável

Remuneração individual **nunca** aparece em log (técnico ou de negócio): os eventos levam ids e faixas (`*Band`: `0`, `0-100`, `100-500`, `500-1000`, `1000-3000`, `3000-10000`, `10000+`). Totais agregados (`amount` de `commission.period_closed` e `commission.statement_exported`) só são preenchidos com 3 ou mais extratos; abaixo disso, apenas a faixa.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `attribution.recorded` | atribuição do acordo registrada (§3) | `origin`, `delayBucket`, `renegotiation`, `incrementalAmount`, `individualCredits`, `teamPool`, `influencerSource`, `planId`, `concessionLevel`, `envelopeUsage`; `amount` = valor do acordo |
| `commission.forecast` | comissão prevista do acordo (informativa) | `origin`, `forecastBand`, `delayBucket` |
| `commission.entry_posted` | crédito lançado no razão por pagamento confirmado | `agreementId`, `paymentId`, `beneficiaryType`, `beneficiaryId`, `role`, `origin`, `creditWeight`, `renegotiationFactor`, `creditNote`, `delayBucket`, `clearsOn`; `amount` = parte do pagamento (base, não comissão) |
| `commission.entry_cleared` | lançamento liberado da carência (ou dispensado) | `kind`, `status`, `beneficiaryType`, `beneficiaryId`, `origin`, `period` |
| `commission.entry_reversed` | compensação por estorno | `agreementId`, `paymentId`, `reversalId`, `reversesEntryId`, `beneficiaryType`, `beneficiaryId`, `origin`, `effect` (`WITHIN_GRACE`, `OPEN_PERIOD`, `CLAWBACK`, `WAIVED`), `status`; `amount` = base estornada |
| `commission.period_closed` | período fechado e extratos gerados | `period`, `trigger` (`SCHEDULED`/`MANUAL`), `statements`, `creditedRecovery`, `totalBand`, `costPerRecovered` (≥ 3 extratos) |
| `commission.statement_disputed` | contestação aberta pelo negociador | `disputeId`, `period`, `target` (`LINE`/`ENTRY`/`AGREEMENT`), `component` |
| `commission.statement_adjusted` | ajuste aplicado (direto ou após segunda aprovação) | `adjustmentId`, `fromDispute`, `direction` (`CREDIT`/`DEBIT`), `amountBand`, `dualApproval`, `period` |
| `commission.statement_approved` | aprovação financeira | `period`, `outcome`, `planCode`, `planVersion`, `payableBand`, `adjusted` |
| `commission.statement_exported` | exportação para a folha | `period`, `format`, `statements`, `totalBand` |
| `commission.plan_published` | versão de plano publicada (elasticidade antes/depois) | `code`, `version`, `effectiveFrom`, `tierMode`, `hasGoal`, `hasPool`, `hasFixedPerAgreement`, `graceBusinessDays`, `clawbackEnabled`, `creditModel` |
| `quality.evaluated` | monitoria registrada | `userId`, `formId`, `score`, `criticalFailure`, `referenceType` |
| `tier.round_proposed` | rodada da classificação de desempenho apurada (rotina ou "Apurar agora") | `origin`, `people`, `missingSample`, `windowDays` (só contagens; nunca nota, quartil ou nível por pessoa) |
| `tier.round_published` | rodada publicada: os níveis passam a valer | `people`, `cleared` (voltaram ao padrão), `adjusted`, `tierA`…`tierD` (contagens por nível) |
| `tier.round_expired` | rodada sem publicação no prazo; vale a anterior | — (só a referência da rodada) |

### 3.3 Atributos dos eventos de negociação (parte 1)

Ids e códigos apenas — nunca nome, documento ou contato do devedor, nem a observação livre da justificativa.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `policy.published` (`policyKind = collection`) | versão de política de cobrança publicada | `version`, `effectiveFrom`, `overrides`, `ladderLevels`, `maxInstallments`, `interestMode`, `hasCorrection` |
| `negotiation.simulated` | simulação registrada (humano ou assistente) | `actorType`, `profileCode`, `policyVersion`, `override`, `requestedLevel`, `grantedLevel`, `levelCapped`, `escalationReason`, `titles`, `excludedTitles`, `offers`, `validOffers`, `daysOverdue`, `bestOfferAmount`; `amount` = dívida atualizada; `channel` |

### 3.4 Atributos dos eventos de propostas e acordos (negotiation parte 2)

Todos levam `creditorId`, `portfolioId`, `debtorId`, `caseId`, `referenceType`/`referenceId` (`negotiation_proposal` ou `negotiation_agreement`) e `channel`. Nunca levam observação da justificativa, observação da decisão, motivo livre de cancelamento, IP ou agente do aceite. `actorType` permite comparar humanos e assistente.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `proposal.created` | proposta registrada | `actorType`, `profileCode`, `policyVersion`, `concessionLevel`, `installments`, `outcome` (WITHIN_AUTHORITY/REQUIRES_APPROVAL), `status`, `envelopeUsage`, `discountAmount`, `daysOverdue`, `renegotiation`, `fromHandoff`, `copilot`; `amount` = valor do acordo proposto |
| `proposal.approval_requested` | humano acima da alçada → fila de aprovação | `actorType`, `profileCode`, `concessionLevel`, `reasons` (códigos de alçada) |
| `proposal.handoff_requested` | assistente acima da alçada → transferência para humano | `actorType`, `concessionLevel`, `reasons` |
| `proposal.approved` / `proposal.rejected` | decisão do aprovador | `actorType` (do proponente), `approverProfile`, `concessionLevel`, `installments`, `envelopeUsage`; `durationMs` = espera na fila |
| `proposal.accepted` | aceite do devedor registrado (termo gerado) | `actorType`, `concessionLevel`, `installments`, `approved`; `channel` = canal do aceite |
| `term_template.published` | versão do modelo do termo de acordo publicada pelo credor (quatro olhos, revisão jurídica) | `version`, `effectiveFrom`, `debtorDocument` (`MASKED`/`FULL`); credor no envelope; sem texto do modelo |
| `term_template.retired` | versão do modelo do termo aposentada | `version`, `effectiveTo` |
| `proposal.expired` | validade vencida (job diário) | `previousStatus`, `actorType`, `concessionLevel` |
| `agreement.formalized` | acordo criado | `actorType` (de quem formalizou), `origin`, `concessionLevel`, `envelopeUsage`, `installments`, `policyVersion`, `daysOverdue`, `renegotiationNumber`, `totalAmount`, `discountAmount`, `incrementalAmount`, `replacedAgreementId`; `amount` = valor do acordo |
| `agreement.settled` / `agreement.broken` / `agreement.cancelled` / `agreement.renegotiated` | encerramento | mesmos atributos + `previousStatus`, `paidAmount`, `daysSinceFormalization` (safra), `replacedByAgreementId`; `amount` = valor pago |
| `agreement.break_suspended` | regra de quebra atingida com pagamento externo do acordo em revisão: quebra suspensa (job diário; decisões 540–549) | `suspensionId`, `pendingPayments`, `suspendedUntil`, `maxDays`, `overdueInstallments`, `triggerInstallmentNumber`, `daysOverdue` (da parcela que dispara), `oldestPendingHours` (espera do pendente mais antigo), `remainingAmount`, `origin`, `actorType`; `amount` = total em revisão |
| `agreement.break_suspension_ended` | fim da suspensão (na revisão, no job diário ou pelo prazo) | `suspensionId`, `reason` (APPROVED, REJECTED, DEADLINE, AGREEMENT_ENDED), `durationDays`, `suspendedUntil`, `graceUntil` (recusa), `stillPendingPayments`, `agreementStatus`, `origin`; `amount` = total em revisão no início. Insumos: tempo de revisão × prazo, taxa de recusa que leva à quebra, quantos acordos a suspensão salvou (APPROVED seguido de quitação) |
| `installment.overdue` | parcela vencida sem pagamento integral (job diário) | `installmentNumber`, `installments`, `dueDate`, `origin`, `actorType`, `previousStatus`; `amount` = saldo da parcela |
| `installment.paid` | parcela paga integralmente | idem; `amount` = valor da parcela |

Consulta a extrato, razão, prévia ou simulação de **outra pessoa** gera `COMPENSATION_DATA_VIEWED` no log de acesso; exportação gera `DATA_EXPORTED` e download `FILE_DOWNLOADED`.

### 3.3 Atributos dos eventos da operação (collection)

Todos levam `creditorId`, `portfolioId`, `debtorId`, `caseId` e os atributos `daysOverdue`, `overdueBand` (`0-30`, `31-90`,
`91-180`, `181-360`, `361+`) e `valueBand` do saldo em aberto (`0-500`, `500-1k`, `1k-5k`, `5k-20k`, `20k+`). Observações,
descrições e pareceres nunca entram no log (ficam criptografados no banco).

| Evento | Quando | Atributos |
| --- | --- | --- |
| `case.opened` | caso aberto por carga ou mudança de título | `trigger`, `openTitles`, `eligible`, `ineligibleReasons`, `queueId`; `amount` = saldo em aberto |
| `case.assigned` | responsável humano ou equipe mudou | `mode` (NEXT_CASE, DISTRIBUTION, MANUAL, REDISTRIBUTION, RELEASE, INTERACTION, TAKE_OVER, ASSISTANT_HANDOFF…), `ownerType`, `assigneeId`, `previousAssigneeId`, `teamId`, `queueId`, `eligible`, `potentialBand` (HIGH, MEDIUM ou LOW, só em fila por nível de desempenho; o caso da vez de desenvolvimento sai como HIGH, porque no "Próximo caso" a marca DEVELOPMENT revelaria o nível C/D de quem recebeu — a marca fica só no histórico de atribuição; o nível da pessoa não vai ao log); `amount` = saldo elegível atribuído |
| `queue.distributed` | rodada de distribuição em lote de uma fila (botão "Distribuir" ou distribuição automática) | `reference` = fila; `creditorId` da fila; `strategy`, `trigger` (MANUAL, AUTOMATIC), `considered`, `assigned`, `unassigned`, `members`; em fila por nível, quantidades agregadas `bandHIGH`, `bandMEDIUM`, `bandLOW`, `bandDEVELOPMENT` e `tierA`…`tierD` (nunca o nível de uma pessoa); `durationMs` |
| `case.status_changed` | mudança de status (exceto encerramento) | `from`, `to`, `trigger`, `assigneeId` |
| `case.eligibility_changed` | caso passou a elegível ou inelegível | `eligible`, `reasons`, `previousReasons`, `trigger`; `amount` = saldo elegível |
| `case.closed` | encerramento | `reason`, `from`, `trigger`, `durationDays`, `interactions`, `effectiveContacts`, `assigneeId`; `durationMs` desde a abertura |
| `interaction.follow_up` | ação automática da tabulação executada (`collection.md` §4.1) | `action` (OPEN_DISPUTE, REPORT_DECEASED, INVALIDATE_CONTACT), `outcome` (DONE, ALREADY_IN_EFFECT, NO_TITLES), `outcomeCode`, `source`, `operatorId`, `referenceType`, `referenceId`; `channel`; referência = interação |
| `interaction.recorded` | interação registrada | `direction`, `outcomeCode` (tabulação), `effectiveContact`, `promise`, `callback`, `followUp`, `source`, `actorType`, `operatorId`, `caseStatus`, `interactionNumber`; `channel`; `durationMs` quando informada |
| `contact.effective` | interação com contato efetivo (CPC) | `direction`, `outcomeCode`, `operatorId`, `attemptsUntilContact`, `firstEffectiveContact`; `channel`; `amount` = saldo elegível; `durationMs` |
| `callback.scheduled` | retorno agendado | `assigneeId`, `leadHours`, `dueHour` (hora local), `originInteractionId` |
| `callback.kept` | retorno cumprido até a tolerância | `assigneeId`, `completedBy`, `minutesFromDue`; `durationMs` após o horário |
| `callback.missed` | retorno atrasado (tolerância vencida) | `assigneeId`, `minutesLate` |
| `promise.registered` | promessa registrada | `promiseValueBand`, `daysToDue`, `coverage` (prometido ÷ saldo), `operatorId`; `channel`; `amount` = prometido |
| `promise.kept` / `promise.broken` | promessa cumprida / quebrada | `paidAmount`, `promiseValueBand`, `daysFromDue`, `partial`, `operatorId`; `amount` = prometido; `durationMs` desde o registro |
| `dispute.opened` | contestação aberta | `type`, `origin`, `blocksCollection`, `titles`, `responseDays`, `internalDays`, `deadlineSource`, `trigger` (manual ou tabulation), `productRequest` (RETURN, EXCHANGE, REPAIR, DISCOUNT; só no tipo produto), `repeat` (reincidente; só no tipo produto); `amount` = valor contestado |
| `dispute.repeat_flagged` | contestação de produto reincidente (mesmo credor, mesma raiz do CNPJ, improcedente em 90 dias; decisão 1854) | `previousDispute` (id da anterior), `origin`, `windowDays`; referência `dispute`. Sem documento, nome ou nota fiscal |
| `dispute.return_awaited` | contestação de produto passou a aguardar a devolução, ou teve o prazo prorrogado (decisão 1860) | `type`, `origin`, `days` (dias até o prazo), `extension`; referência `dispute` |
| `dispute.return_overdue` | prazo da devolução vencido sem confirmação; só sinaliza (decisão 1862) | `type`, `origin`; referência `dispute` |
| `dispute.return_closed` | pessoa da assessoria registrou se o produto foi devolvido (decisão 1861); `fromCreditorReport` diz se foi pela confirmação da informação do credor (fase C1) | `type`, `origin`, `received`, `afterDueDate`, `fromCreditorReport`; referência `dispute` |
| `dispute.return_reported_by_creditor` | pessoa do credor informou no portal se recebeu o produto devolvido; sem efeito até a assessoria confirmar (decisões 1876–1877). Sem a observação e sem devedor | `type`, `origin`, `outcome` (`RECEIVED`/`NOT_RECEIVED`), `afterDueDate`; referência `dispute` |
| `dispute.return_reported_by_creditor_confirmed` | assessoria confirmou a informação do credor e encerrou a espera | `type`, `origin`, `outcome`, `afterDueDate`, `durationMs` (da informação à confirmação); referência `dispute` |
| `dispute.return_reported_by_creditor_declined` | assessoria não confirmou a informação do credor (motivo só na auditoria) | `type`, `origin`, `outcome`, `durationMs`; referência `dispute` |
| `dispute.resolved` | contestação resolvida ou retirada | `type`, `origin`, `status`, `outcome`, `durationDays`, `withinDeadline`, `withinInternalDeadline`, `assigned`, `creditorRequests`, `adjustmentAction`, `evidences`; `amount`; `durationMs` |

Eventos do fluxo das contestações (negocio/contestacoes.md): todos levam credor, carteira, devedor, caso, `reference` =
`dispute`, `type` e `origin`; nunca texto do pedido, da resposta ou do parecer, nem e-mail de destinatário.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `dispute.assigned` | responsável mudou | `mode` (MANUAL, TAKE, AUTOMATIC, REDISTRIBUTION, RELEASE), `hadAssignee`, `assigned`, `status` |
| `dispute.creditor_request_sent` | pedido ao credor aceito pelo SMTP | `sequence`, `recipients`, `titles`, `evidences`, `requestedDays`, `templateVersion` |
| `dispute.creditor_request_failed` | pedido com falha definitiva de envio | `sequence`, `errorCode` |
| `dispute.creditor_request_overdue` | prazo pedido ao credor vencido sem resposta | `sequence`, `daysLate` |
| `dispute.creditor_responded` | resposta do credor (tela, API ou e-mail confirmado) | `position`, `source` (MANUAL, PUBLIC_API, EMAIL, CREDITOR_PORTAL), `documents`, `withRequest`, `withinRequestedDeadline`, `responseHours`, `commercialOutcome` (REFUSED, RETURN_ACCEPTED, EXCHANGE_OR_REPAIR, DISCOUNT, CANCELLATION ou vazio; decisão 1853) |
| `dispute.creditor_mail_received` | e-mail do credor recebido no endereço de resposta de um pedido | `outcome` (ACCEPTED, QUARANTINED), `quarantineReason`, `sequence`, `attachments`, `attachmentsRejected`, `withinRequestedDeadline`, `responseHours` (do envio do pedido ao e-mail) |
| `dispute.creditor_mail_confirmed` | analista confirmou a posição do credor a partir do e-mail | `position`, `released` (passou pela quarentena), `evidences`, `hoursToConfirmation` (duração = recebimento → confirmação) |
| `dispute.creditor_mail_dismissed` | e-mail do credor descartado com motivo | `from` (PENDING_CONFIRMATION, QUARANTINED), `quarantineReason` |
| `dispute.creditor_mail_released` | gestão liberou da quarentena para o analista | `quarantineReason`, `minutesInQuarantine` |
| `dispute.creditor_document_scanned` | documento do credor (API ou anexo de e-mail) verificado na quarentena | `verdict` (CLEAN, NOT_SCANNED, INFECTED), `engine` (clamav, disabled), `attempts`, `minutesInQuarantine` |
| `dispute.debtor_notified` | resposta ao devedor enviada, registrada ou bloqueada | `channel`, `outcome` (queued, registered, blocked), `disputeOutcome`, `reasons` (só se bloqueada: motivos do porteiro), `hoursAfterResolution` |
| `dispute.adjustment_suggested` | resolução com ajuste sugerido | `action`, `outcome`; `amount` = saldo dos títulos na resolução |
| `dispute.adjustment_closed` | ajuste feito (detectado) ou dispensado | `action`, `status` (DONE, DISMISSED), `trigger` (detected, dismissed), `daysAfterResolution` |

Log de acesso da busca rápida (Ctrl+K, `POST /collection/quick-search`): `PERSONAL_DATA_SEARCHED` (`resource=debtor`,
`purpose=QUICK_SEARCH`, `criteria` `DOCUMENT`/`PHONE` e, junto, `TITLE_CODE`/`NAME` quando aplicados, `returned`,
`resourceIds` dos devedores devolvidos) a cada busca por CPF/CNPJ ou telefone completo, inclusive sem resultado; o termo
nunca é gravado. Busca por nome ou código do título não vai ao log de acesso.

Log de acesso: `INBOUND_MAIL_REJECTED` (e-mail do credor retido por autenticação SPF/DKIM/DMARC, vírus ou remetente fora do cadastro: e-mail, pedido, motivo, domínio do remetente e veredictos, sem conteúdo nem endereço completo), `FILE_DOWNLOADED` do original (`resource=dispute_mail_reply`, SHA-256), `MALWARE_DETECTED` (documento externo infectado: recurso, credor, SHA-256 e assinatura, sem o conteúdo), `RATE_LIMITED` com `scope=document_upload`, `FILE_DOWNLOADED` da evidência da correção de valor (`resource=title_amount_adjustment`).

O porteiro de contato (compliance) passa a registrar `category` (`COLLECTION`, `TRANSACTIONAL` e, desde a decisão 1081,
`RESPONSE` — resposta a quem procurou e aguarda retorno — e, desde a decisão 1083, `AUTHENTICATION` — código de acesso
ao portal) em `contact.denied` e na
métrica `compliance.contact_gate.decisions{operation,outcome,category}`.

### 3.4 Atributos dos eventos de comunicação

Nunca conteúdo de mensagem, contato, nome ou resumo de transferência (ficam criptografados no banco). Todos levam
`creditorId`, `portfolioId`, `debtorId`, `caseId` (quando identificados), `channel` e, nos de mensagem,
`referenceType=message` com `conversationId`, `direction`, `actorType` (autor: USER, ASSISTANT, CAMPAIGN, SYSTEM,
DEBTOR), `ownerType` (dono da conversa) e, com template, `templateCode`, `templateVersion`, `purpose`;
`campaignExecutionId` quando houver.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `message.blocked` | porteiro negou (verificação prévia ou no envio) | `stage` (`precheck`/`send`), `reasons` |
| `message.sent` | provedor aceitou | `provider`, `attempts`; `durationMs` do enfileiramento ao aceite |
| `message.delivered` / `message.read` | status do provedor | `durationMs` desde o envio |
| `message.failed` | recusa do provedor, conta indisponível, janela encerrada ou tentativas esgotadas | `failureCode`, `attempts` |
| `message.replied` / `message.received` | mensagem do devedor (com / sem envio anterior na conversa) | `contentType`, `identified`, `optOut` |
| `conversation.started` | conversa nova (envio sem conversa aberta do contato ou mensagem do devedor sem conversa aberta) | `referenceType=conversation`, `initiatorType` (`USER` = contato ativo do operador pela estação ou caixa de entrada, `ASSISTANT`, `CAMPAIGN`, `SYSTEM`, `DEBTOR` = receptivo), `ownerType`, `identified`; caso e carteira quando vinculados |
| `conversation.handoff` / `assistant.handoff` | mudança de dono (o segundo quando o assistente transfere para humanos) | `kind`, `reason`, `from`, `to`, `fromUserId`, `toUserId`, `requiredProfile`, `referenceType`, `awaitingReply`; `durationMs` com o dono anterior |
| `conversation.closed` | conversa encerrada | `from`, `messages`, `identified`; `durationMs` desde a abertura |
| `conversation.sla_breached` | conversa aberta cruzou o limite de primeira resposta sem resposta (varredura; uma vez por espera) | `referenceType=conversation`, `owner` (ASSISTANT/QUEUE/USER/NONE), `ownerUserId`, `requiredProfile`, `breachMinutes`; `durationMs` = limite vigente |
| `template.published` | versão de template publicada | `code`, `templateVersion`, `purpose`, `variables`, `replacedVersion` |

### 3.5 Atributos dos eventos do jurídico (legal)

Todos levam `creditorId`, `portfolioId`, `debtorId`, `caseId` (caso de cobrança) e referência `legal_matter` (ou o registro indicado). Nunca levam número de documento, nome, parecer, teor de andamento ou participantes; o número CNJ fica só na auditoria. `matterId` aparece como atributo quando a referência é outro registro.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `legal.matter_referred` | indicação (regra, alerta de prescrição, régua extrajudicial esgotada ou manual — `origin` `RULE`, `PRESCRIPTION_ALERT`, `CADENCE_EXHAUSTED`, `MANUAL`) | `origin`, `ruleId`, `titles`, `excludedTitles`, `flags`, `prescribedExcluded`; `amount` = dívida |
| `legal.stage_changed` | toda transição de fase | `from`, `to`, `route`, `responsibleType`, `lawFirmId`, `cause` (`manual`, `measure`, `lawsuit`, `movement`, `capture`, `agreement`), `collectionHold`; `amount` = dívida |
| `legal.matter_assigned` | responsável alterado | `responsibleType`, `previousType`, `responsibleUserId`, `lawFirmId`, `stage` |
| `legal.viability_assessed` | análise registrada | `viable`, `economicallyViable`, `route`, `routes`, `debtAmount`, `collectibleDebt`, `collateralValue`, `expectedCosts`, `netBenefit`, `costBenefitRatio`, `successProbability`, `flags`, `checklistMissing`; `amount` = valor recuperável estimado |
| `legal.authorization_requested` / `legal.authorization_decided` | solicitação / decisão do credor | `routes`, `stage`, `cause`; na decisão `decision`, `channel`, `requestedBudget`, `hasEvidence`, `supplementary`, `daysToDecision`; `amount` = orçamento |
| `legal.measure_registered` / `legal.measure_status_changed` | medida extrajudicial registrada / mudou de situação | `type`, `titles`, `collateralType`, `provider`, `stage`; na mudança `from`, `to`, `prescriptionInterruptions`, `daysSinceSubmission`; `amount` = valor da medida |
| `legal.lawsuit_filed` | processo cadastrado | `route`, `courtCode`, `segment`, `defendants`, `creditorPole`, `responsibleType`, `lawFirmId`, `daysSinceReferral`; `amount` = valor da causa |
| `legal.movement_recorded` | andamento manual ou capturado | `lawsuitId`, `type`, `source`, `provider`, `route`, `courtCode`, `prescriptionInterruptions`, `stage`; `amount` |
| `legal.recovery_recorded` | levantamento de valores (valor liberado judicialmente) | `route`, `recoveredTotal` (total liberado judicialmente no caso), `stage`; `amount` = valor levantado |
| `legal.deadline_created` / `_approaching` / `_met` / `_missed` | ciclo do prazo | `kind`, `countingMode`, `termDays`, `calendarDays`, `source`, `level`, `businessDaysRemaining`, `dueDate`, `onTime`, `correctedFromMissed`, `daysBeforeDue`, `responsibleUserId`, `lawFirmId` |
| `legal.hearing_scheduled` / `legal.hearing_held` | audiência agendada / realizada | `type`, `mode`, `daysAhead`, `outcome`, `rescheduleCount` |
| `legal.expense_recorded` / `_cancelled` / `_reimbursed` | custas e despesas | `type`, `advancedBy`, `reimbursable`, `overBudget`, `hasReceipt`, `expensesTotal`, `authorizedBudget`, `daysToReimburse`; `amount` |
| `legal.agreement_linked` / `legal.agreement_broken` | acordo do negotiation vinculado / acordo judicial quebrado ou cancelado | `agreementId`, `judicial`, `status`, `resumedStage`, `cause`; `amount` = valor do acordo |
| `legal.titles_settled` | todos os títulos do caso jurídico saíram de cobrança | `stage`, `titleStatuses`, `removalDeadlines` |
| `legal.prescription_alert` | alerta de prescrição do debt para título de caso jurídico aberto | `titleId`, `claim`, `estimatedDate`, `daysRemaining`, `ruleValidated`, `stage` |
| `legal.matter_closed` | `CLOSED` ou `RETURNED_TO_CREDITOR` | `stage`, `from`, `closureReason`, `route`, `durationDays`, `debtAmount`, `expensesTotal`, `recoveredAmount`, `responsibleType`, `lawFirmId`, `deadlinesCancelled`, `removalDeadlines`; `amount` = valor liberado judicialmente (`recoveredAmount`, soma dos levantamentos); `durationMs` |

Log de acesso: `USER_DIRECTORY_QUERIED` (`resource=legal_assignee`, `purpose` `MATTER_RESPONSIBLE`/`DEADLINE_RESPONSIBLE`/`FIRM_MEMBER`, `matterId` quando o campo é do caso, `returned`) a cada busca de usuários atribuíveis (decisão 686); o texto buscado nunca é gravado. O mesmo tipo registra as listas de atribuíveis dos outros módulos (decisão 1092): `resource=collection_assignee` (`purpose` `CASE_WORKER`/`CASE_REDISTRIBUTION_SOURCE`/`CASE_REDISTRIBUTION_TARGET`/`DISPUTE_POOL_MEMBER`/`DISPUTE_REDISTRIBUTION_SOURCE`/`DISPUTE_REDISTRIBUTION_TARGET`, `caseId` ou `creditorId` quando houver, `returned`), `resource=conversation_assignee` (`conversationId`, `withCase`, `returned`), `resource=data_subject_request_assignee` (`returned`), `resource=telephony_agent_candidate` (`returned`), `resource=incentive_assignee` (`purpose` `EVALUATION`/`GOAL`, `returned`) e `resource=authority_assignment` (`creditorId` ou `ALL`, `returned`).

### 3.6 Atributos dos eventos de campanhas

Referência `campaign` (eventos da campanha) ou `campaign_enrollment` (eventos de inscrição, com `creditorId`,
`portfolioId`, `debtorId`, `caseId` e os atributos `campaignId`, `campaignCode`, `variant`, `control`). Nunca nome,
documento, contato, valores de variáveis ou conteúdo de mensagem.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `campaign.activated` | campanha ativada ou reativada | `scope=campaign`, `campaignCode`, `purpose`, `cadenceVersion`, `priority`, `exclusivityGroup`, `segmentId`, `resumed` |
| `campaign.paused` | campanha pausada (`scope=campaign`, `reason=MANUAL`) ou inscrição pausada (`scope=enrollment`) | `reason` (`PAYMENT_CONFIRMED`, `AGREEMENT_FORMALIZED`, `DISPUTE_OPENED`, `CONTACT_RESTRICTED`, `CASE_SUSPENDED`, `CASE_LEGAL`, `MANUAL`), `trigger`, `stepsExecuted`, `lastStepCode` |
| `campaign.finished` | campanha encerrada | `campaignCode`, `endedEnrollments`; `durationMs` desde a ativação |
| `campaign.step_executed` | etapa executada | `cadenceVersion`, `stepCode`, `iteration`, `actionType`, `messageId`, `taskId`; `channel`; `durationMs` da execução |
| `campaign.step_skipped` | etapa pulada | `cadenceVersion`, `stepCode`, `iteration`, `actionType`, `reason` (`CASE_INELIGIBLE`, `CONDITION_NOT_MET`, `CONTACT_DENIED`, `NO_CONTACT`, `OFFER_UNAVAILABLE`, `NO_ACTIVE_AGREEMENT`, `NO_OPEN_INSTALLMENT`, `PORTAL_UNAVAILABLE`, `NOT_APPLICABLE`), `reasonDetail` (códigos: motivos do porteiro, critérios não atendidos); `channel` |
| `campaign.replied` | primeira resposta do devedor numa inscrição ativa | `transition` (RB07: `STOP`, `GOTO_STEP`, `HAND_TO_ASSISTANT`, `MOVE_TO_QUEUE`, `CONTINUE`), `lastStepCode`, `stepsExecuted`; `channel`; `durationMs` desde a última etapa |
| `campaign.cadence_exhausted` | régua percorrida sem resultado (insumo do jurídico) | `purpose`, `cadenceVersion`, `stepsExecuted`, `stepsSkipped`, `messagesSent`; `durationMs` desde a inscrição |
| `experiment.variant_assigned` | braço do teste A/B atribuído ao devedor (uma vez) | `experimentId`, `arm`, `control`, `bucket` |
### 3.7 Atributos dos eventos de pagamentos (payment)

Ids, enums e valores apenas — nunca documento, nome, observação, descrição de extrato ou chave Pix. Referência `payment` (ou `payment_instruction`/`payment_divergence`), `creditorId`, `debtorId` e, quando alocado, `portfolioId`/`caseId`. Atributos comuns `source` (`PROVIDER`/`EXTERNAL`) e `method`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `payment_instruction.created` | instrução criada | `type`, `targetKind`, `agreementId`, `installmentNumber`, `dueDate`, `expiresInMinutes`; `channel`; `amount` |
| `payment.informed` | pagamento externo registrado, ou criado por linha de extrato que cita uma instrução (`source=PROVIDER`, sempre em revisão) | `origin`, `reviewRequired`, `reviewReason` (`AMOUNT`, `DESTINATION_CUMULATIVE`, `INFORMER_CUMULATIVE`, `CREDITOR_CUMULATIVE` — soma dos tokens da integração do credor, `STATEMENT_LINE`, `CREDITOR_PORTAL` — informado pela pessoa do credor no portal; ausente se confirmado sem revisão), `channel` (`CREDITOR_PORTAL`, `INTEGRATION` — token da API pública do credor; ausente nos demais), `targetKind`, `hasEvidence`, `informedBy`, `daysSincePayment`; `amount` |
| `payment.confirmed` | confirmado (provedor, extrato, baixo risco ou aprovação) | `trigger` (`provider`, `auto_low_risk`, `review`; `statement` só em pagamentos anteriores à decisão 1450), `reviewMode`, `allocations`, `allocatedAmount`, `unallocatedAmount`, `leftoverReason`, `targetKind`, `agreementId`, `instructionType`, `delayMinutes`; `channel` da instrução; `amount`; `durationMs` do pagamento à confirmação |
| `payment.rejected` | informado recusado na revisão | `origin`, `reviewedBy`; `durationMs` na fila |
| `payment.reconciled` | conciliado | `mode` (`PROVIDER_API`, `STATEMENT`, `MANUAL`), `statementImportId`, `daysFromPayment` |
| `payment.reallocated` | sobra/não aplicado realocado ou devolvido | `fromKind`, `fromAgreementId`, `toKind`, `toAgreementId`; `amount` |
| `payment.divergence` | divergência aberta ou resolvida | `type`, `source`, `status`, `paymentId`, `expectedAmount`, `resolution`, `resolvedBy`; `durationMs` até a resolução |
| `payment.reversed` | estorno | `reason`, `reversalSource`, `previousStatus`, `allocations`, `daysSinceConfirmation`; `amount` |

Auditoria (H07 parte 2b): `payment.approved` na decisão de aprovação, antes do `payment.confirmed` (`decision`, `channel` e, no canal `INTEGRATION`, `tokenState` — `ACTIVE`, `PAUSED`, `REVOKED`, `EXPIRED` ou `NOT_FOUND`, estado do token reconsultado no momento —, `tokenRevokedAtDecision` (verdadeiro em todo estado diferente de `ACTIVE`; decisão 1631) e `inactiveTokenConfirmed`, a confirmação explícita de quem aprovou); nunca o nome nem o prefixo do token. A lista "Baixas informadas pelo credor" é somente leitura: sem evento de negócio nem auditoria (como as demais listas), só a métrica `payment.creditor_reported.queries`/`debt.creditor_reported.queries` (§5).

### 3.7a Retenção da cobrança após estorno (debt, H07 parte 3)

| Evento | Atributos (sem dado pessoal) |
| --- | --- |
| `reversal_hold.placed` | credor, devedor (id), referência `reversal_hold`, `reversalReason`, `placedByType` (`USER`/`SYSTEM`), `titles`, `withAgreement` |
| `reversal_hold.released` | credor, devedor (id), referência, `releaseReason`, `ageHours`, `reversalReason` (nunca a justificativa) |
| `reversal_hold.ended` | credor, referência, `reason` (`DEBTOR_ANONYMIZED`) |

Auditoria: `reversal_hold.placed`, `reversal_hold.released` (estado anterior/novo, pagamento, estorno, tamanho da
justificativa) e `reversal_hold.ended`. Porteiro: o motivo `PAYMENT_REVERSAL_HOLD` entra em `contact.denied` e em
`compliance.contact_gate.denials`.

### 3.7 Atributos dos eventos da telefonia

Referência `call` (ou `dialer_campaign`/`telephony_agent`), canal `PHONE`, `creditorId`, `portfolioId`, `debtorId` e
`caseId` quando identificados, e `direction`, `origin` (`CLICK_TO_CALL`, `DIALER`, `INBOUND`), `operatorId`,
`campaignId`, `provider` (`SANDBOX`, `ALVARIA`, `TARIFANDO`), `accountId` e `fallback` (discada pela conta de
contingência) — base da comparação de efetividade entre plataformas. Nunca número (nem mascarado), nome, ramal ou credenciais. Ver `docs/tecnico/desenho/telefonia.md`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `call.dialed` | provedor aceitou a discagem (tentativa registrada no compliance) | `attemptNumber`, `recording` |
| `call.blocked` | porteiro negou (verificação prévia do clique para ligar ou imediatamente antes de discar) | `stage` (`precheck`/`dial`), `reasons`, `deferrable` (há próximo instante permitido), `attemptNumber` |
| `call.completed` | chamada que chegou ao provedor encerrada | `status`, `result` (`ANSWERED`, `NO_ANSWER`, `BUSY`, `VOICEMAIL`, `FAILED`, `CANCELLED`, `ABANDONED`), `attemptNumber`, `amd`, `abandoned`, `hangupSide`, `ringSeconds`, `talkSeconds`, `failureCode`, `recording`; `durationMs` = conversação |
| `call.abandoned` | atendida por pessoa sem operador livre (discador) | `attemptNumber`, `amd` |
| `call.tabulated` | tabulação do operador (`mode=operator`) ou automática por prazo (`mode=deadline`) | `tabulationCode`, `result`, `origin`, `effectiveContact`, `promise`, `callback`, `wrapUpSeconds`; `durationMs` = pós-atendimento |
| `call.recording_stored` | gravação copiada para o armazenamento próprio | `recordingId`, `durationSeconds`, `announced`, `sizeBytes` |
| `dialer.campaign_activated` / `_paused` / `_finished` | ciclo da campanha de discagem | `campaignCode`, `mode`, `maxDialRatio`, `maxAbandonRate`, `maxAttempts`, `queueId`; na ativação `resumed`; no encerramento `excludedEntries` e `durationMs` desde a ativação |
| `agent.presence_changed` | mudança de presença do operador | `userId`, `from`, `to`, `fromReason`, `reason` (motivo da pausa), `productivePause`, `campaignId`, `trigger` (`operator`, `call`, `tabulation`, `supervisor`, `timeout`, `configuration`); `durationMs` no estado anterior |

### 3.8 Atributos dos eventos da prestação de contas (settlement)

Comissão da assessoria junto ao credor (não é remuneração de pessoa): os eventos levam valores. Referência `settlement_receipt` (recebimento) ou `settlement_statement` (demonstrativo); `creditorId`, `portfolioId` e `debtorId` (id) quando houver. Nunca nome, documento ou contato do devedor. Ver `docs/tecnico/desenho/prestacao-de-contas.md`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `commission.accrued` | recebimento apurado no razão de comissão | `entryId`, `allocationId`, `agreementId`, `contractId`, `commission`, `fixedFee`, `agencyHonorarium`, `creditorHonorarium`, `rate`, `ruleCode`, `ruleVersion`, `paymentType`, `daysPastDue`, `receivedBy`, `renegotiation`, `method`, `paidOn`; `amount` = valor recuperado |
| `commission.reversed` | estorno/realocação compensado no razão | `entryId`, `allocationId`, `agreementId`, `contractId`, `commission`, `fixedFee`, `agencyHonorarium`, `reason`, `reversesEntryId`, `ruleVersion`, `finalReversal`; `amount` = valor estornado (negativo) |
| `commission.rules_published` | versão de regras publicada (elasticidade antes/depois) | `contractId`, `ruleVersion`, `effectiveFrom`, `defaultRate`, `specificRules`, `fixedFeePerAgreement`, `honorariumOwnership`, `honorariumAgencyShare`, `reconciliationRequired` |
| `settlement.receipt_pending_rules` | recebimento sem contrato ou regra vigente (aguarda publicação) | `reason` (`NO_CONTRACT`/`NO_RULES`), `paidOn`, `contractId`; `amount` |
| `settlement.calculated` | demonstrativo calculado (ou recalculado) | `sequenceNumber`, `periodStart`, `periodEnd`, `recovered`, `commission`, `pendingReconciliation`, `pendingRules`, `openDivergences`, `receipts`; `amount` = líquido a repassar |
| `settlement.adjusted` | ajuste aplicado (direto ou após segunda aprovação) | `adjustmentId`, `category`, `dualApproval`, `relatedStatementId` + identificação do demonstrativo; `amount` = efeito do ajuste |
| `settlement.closed` | demonstrativo aprovado (fechado e imutável) | `recovered`, `reversed`, `commission`, `fixedFees`, `agencyHonorarium`, `expenses`, `adjustments`, `receipts`, `effectiveRate` (comissão + fixos ÷ recuperado, %), `negotiated`, `forecastCommission`, `pendingReconciliation`, `openDivergences`, `daysAfterPeriod`; `amount` = líquido a repassar |
| `settlement.exported` | arquivo do demonstrativo gerado | `format`, `rows`, `sequenceNumber` |
| `settlement.sent` | demonstrativo enviado ao credor | `channel`, `exports`, `hoursAfterApproval` |
| `settlement.acknowledged` / `settlement.contested` | resposta do credor registrada (pela assessoria ou pela própria pessoa do credor no portal do credor) | `daysAfterSent`; aceite: `afterContestation`; contestação: `amount` = líquido; `origin` = `creditor_portal` quando a resposta veio do portal (sem o atributo: registrada pela assessoria) |
| `settlement.transfer_recorded` | repasse (ou recebimento do credor) registrado com comprovante | `statementId`, `direction`, `outstandingAfter`, `daysAfterApproval`; `amount` |

### 3.8 Atributos dos eventos do score (scoring)

Ids, faixas e valores apenas — nunca dado pessoal nem os valores das features. Score 0–1000 (probabilidade × 1000).

| Evento | Quando | Atributos |
| --- | --- | --- |
| `score.calculated` | score publicado (primeiro, mudança de faixa ou variação mínima) ou cálculo fora do lote (sob demanda, evento, revisão) | `creditorId`, `portfolioId`, `debtorId`, `caseId`, referência `case_score`; `score`, `band`, `previousBand`, `bandChanged`, `published`, `trigger` (`BATCH`, `ON_DEMAND`, `EVENT`, `REVIEW`), `modelKind`, `modelVersion`, `outcomeDays`, `caseStatus`, `daysOverdue`; `amount` = saldo em aberto |
| `score.batch_completed` | escoragem em lote concluída | referência `scoring_run`; `referenceDate`, `trigger`, `snapshot`, `scored`, `skipped`, `published`, `bandChanges`, `failures`, `modelKind`, `modelVersion`, `challenger`; `durationMs` |
| `score.training_completed` | treino encerrado | `outcome` (`challenger`, `failed_validation`, `insufficient_data`, `error`), `trigger`, `observations`, `distinctCases`, `distinctPositiveCases`, `modelVersion`, `status`, `validationAuc`, `trainingRows`, `validationRows`, `reasons`; `durationMs` |
| `score.model_promoted` / `score.model_rejected` | decisão manual sobre o desafiante | referência `scoring_model`; `modelVersion`, `kind`, `previousChampionVersion`, `validationAuc`, `decisionId`, `hasRealized` |
| `score.drift_detected` | monitoramento com atenção/alerta | referência `scoring_monitoring`; `status`, `modelVersion`, `modelKind`, `referenceDate`, `scorePsi`, `alerts`, `kinds` (`score_psi:score`, `feature_psi:<feature>`, `realized_auc:<data>`) |
| `score.cohort_measured` | recuperado × esperado de uma safra apurado | referência `scoring_run`; `referenceDate`, `outcomeDays`, `cohorts`, `cases`, `expectedAmount`, `realizedAmount`, `ratio`; `amount` = realizado |
| `score.reviewed` | revisão do score (LGPD art. 20) | `creditorId`, `portfolioId`, `debtorId`, `caseId`, referência `score_review`; `origin`, `previousBand`, `band`, `bandChanged`, `modelChanged` |

### 3.9 Atributos dos eventos do assistente de IA (assistant)

Eventos de turno levam `creditorId`, `portfolioId`, `debtorId`, `caseId`, `channel`, referência `assistant_turn`/id do turno e os atributos comuns `conversationId`, `mode`, `policyId`, `policyVersion`, `promptVersion` (`código@versão`), `episode`, `turn`. Nunca levam texto do devedor, resposta, nome, documento ou contato; o conteúdo fica cifrado na trilha (`assistant.assistant_turn`). `amount` = total da proposta corrente, quando houver.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `assistant.replied` | resposta enviada ao devedor (passou pelos guardrails e pelo porteiro) | `intent`, `toolCalls`, `modelCalls`, `identity`, `inputTokens` (prompt inteiro, com e sem cache), `outputTokens`, `cacheReadTokens`, `cacheWriteTokens`, `modelTier` (maior nível de modelo do turno: `STANDARD`/`ADVANCED`; ausente sem chamada ao modelo), `advancedModelCalls`, `cost`, `costCurrency`, `proposalId`, `agreementId`; `durationMs` = turno |
| `assistant.handoff_triggered` | o turno decidiu transferir (o communication registra `assistant.handoff` na mudança de dono) | os de `assistant.replied` + `reason` (motivo de `HandoffReason`), `source` (`RULE`, `MODEL`, `GUARDRAIL`, `LIMIT`, `ENGINE`, `POLICY`, `FAILURE`), `requiredProfile` |
| `assistant.approval_requested` | aceite registrado; formalização por humano (modo com aprovação ou perfil sem `canFormalize`) | os de `assistant.handoff_triggered`; `proposalId` |
| `assistant.draft_proposed` | rascunho/sugestão para o operador (sombra/copiloto) | os de `assistant.replied` |
| `assistant.guardrail_blocked` | guardrail recusou a resposta | `codes` (lista), `action` (`FALLBACK_HANDOFF` no autônomo, `DRAFT_SUPPRESSED` no rascunho) |
| `assistant.reply_blocked` | porteiro de contato negou o envio | `reasons` (motivos do compliance) |
| `assistant.turn_failed` | falha técnica (provedor, tempo esgotado, turno interrompido) | `errorCode`; transferência registrada à parte |
| `policy.published` (`policyKind = assistant`) | versão de política do assistente publicada | `code`, `version`, `mode`, `channels`, `promptCode`, `promptVersion`, `customAuthority`, `maxTurns`, `reviewSampleRate`, `extraTriggers`, `pixInConversation`, `pixMaxAmount`, `modelRouting` (`BY_STAGE`/`ADVANCED_ONLY`) |
| `assistant.policy_retired` | versão aposentada | `code`, `version`, `mode` |
| `assistant.portfolio_disabled` | desligamento imediato da carteira | `previousMode`, `previousPolicyId` |
| `assistant.review_recorded` | avaliação humana de turno amostrado | `score`, `verdict`, `sampleReason`, `tags`, `policyId` |

Eventos do Pix na conversa (ADR-0009) levam referência `assistant_pix_request`/id do pedido, `creditorId`, `portfolioId`, `debtorId`, `caseId`, `channel` e os atributos comuns `conversationId`, `turnId`, `mode`, `policyId`, `decision`, `agreementId`, `installmentNumber`, `installmentKind` (`SINGLE`, `DOWN_PAYMENT`, `INSTALLMENT`); `amount` = saldo da parcela (valor do Pix). Nunca o "copia e cola", txid, chave ou texto do devedor.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `assistant.pix_issued` | Pix gerado e liberado para envio (turno respondeu ao devedor) | `reusedInstruction`, `expiresInMinutes` |
| `assistant.pix_denied` | critério do servidor recusou | `reason` (`PIX_DISABLED`, `MODE_NOT_ALLOWED`, `IDENTITY_NOT_VERIFIED`, `NO_FORMALIZED_AGREEMENT`, `OTHER_PARTY`, `INSTALLMENT_NOT_OPEN`, `NOT_FORMALIZED_BY_HUMAN`, `CONVERSATION_RISK`, `OPEN_DISPUTE`, `NO_EXPLICIT_REQUEST`, `AMOUNT_ABOVE_LIMIT`, `DAILY_LIMIT_REACHED`, `PAYMENT_UNAVAILABLE`), `failedCriteria` (lista) |
| `assistant.pix_suggested` | sombra/copiloto: critérios atendidos, sugestão ao operador | — |
| `assistant.pix_delivery` | entrega concluída, recusada ou cancelada com o turno | `outcome` (`DELIVERED`, `NOT_DELIVERED`, `CANCELLED`), `code` (`CONTACT_DENIED`, `CONVERSATION_LEFT_ASSISTANT`, `INSTRUCTION_FAILED`, `INSTRUCTION_EXPIRED`, `INVALID_PIX_CODE`, `STATIC_PIX_CODE`, `AMOUNT_MISMATCH`, `ALREADY_PAID`, `TURN_<resultado>`…), `instructionId`; `durationMs` = pedido → entrega |
| `assistant.pix_paid` | Pix gerado pelo assistente pago (evento `PaymentInstructionStatusChanged`) | `paidWithin24h`, `delivered`, `minutesToPay`; `durationMs` = pedido → pagamento |

### 3.10 Atributos dos eventos do portal de autonegociação (portal)

Sem documento, contato, nome ou IP: só ids, canal `PORTAL`, valores e códigos. Funil por sessão: `portal.accessed` → `portal.simulated` → `portal.agreement_formalized` → `portal.pix_issued` → `portal.payment_confirmed`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `portal.accessed` | sessão aberta (código ou link, e conhecimento quando exigido) | `method` (`OTP`/`LINK`), `knowledgeChallenge`; referência `portal_session` |
| `portal.simulated` | ofertas ou simulação do devedor (registrada no negotiation) | `offers`, `grantedLevel`, `plans`, `daysOverdue`; `amount` = dívida atualizada; referência `negotiation_simulation` |
| `portal.agreement_formalized` | acordo fechado no portal | `installments`, `concessionLevel`, `discountAmount`, `origin` (`PORTAL_SELF_SERVICE`), `method`; `durationMs` = desde a abertura da sessão; `amount` = total |
| `portal.pix_issued` | Pix da parcela emitido ou reaproveitado (2ª via) | `installmentNumber`, `reused`; `amount` |
| `portal.payment_confirmed` | primeiro pagamento confirmado de acordo fechado no portal | `installments`, `method`; `durationMs` = desde a formalização; `amount` |
| `portal.service_requested` | pedido de atendimento humano | `reason` (`TALK_TO_AGENT`, `DISPUTE`, `CANNOT_AFFORD`, `OTHER`, `COMPANY_ACCEPTANCE` = aceite de empresa sem representante confirmado), `preferredChannel`, `withNote` |
| `portal.representative_declared` | empresa informou quem está negociando (cobrança B2B) | `confirmed` (só isso: nunca o CPF, o nome ou o motivo); referência `portal_session` |
| `portal.dispute_registered` | contestação do portal registrada no collection (job `portal.dispute_intake`) | `outcome` (`OPENED`, `ALREADY_OPEN`, `NO_CASE`, `NO_TITLES`), `disputeType`, `opened`, `secondsToRegister`, `productRequest` (só no motivo produto); referência `portal_service_request` |
| `portal.configuration_changed` | configuração do portal criada/alterada | `operation`, `enabled`, `portfolios`, `knowledgeChallenge`, `privacyNoticeVersion`, `noticeChanged` |

Log de acesso (segurança): `INTEGRATION_ENDPOINT_CHANGED` (`action` `created`/`changed`, `pixAccountId`, hosts atual e anterior, `webhookAuth`, `active`) a cada criação ou troca de endereços de conta Pix; `MFA_RESET` traz `targetIsAdmin`; `ACCESS_DENIED` traz `reason` `target_outranks_actor`/`role_outranks_actor` (com `operation` e `missingPermissions`), `reserved_role_code`, `admin_role_reduction_requires_admin`, `admin_mfa_reset_requires_other_admin`. Eventos gravados com IP de cliente inválido trazem `clientIpInvalid=true` e `client_ip` nulo.

Log de acesso: `PORTAL_CODE_REQUESTED` (inclusive para documento inexistente, com `match` só no log), `PORTAL_LOGIN_SUCCESS`, `PORTAL_LOGIN_FAILURE` (`reason`: `wrong_code`, `wrong_knowledge`, `no_match`, `challenge_closed`, `unknown_link`, `link_unusable`…), `PORTAL_LOCKED` (`key` `DOCUMENT`/`IP`, `until`), `PORTAL_LINK_ISSUED` (`linkId`, `channel`, `delivered`, `origin` `OPERATOR`/`CAMPAIGN`, `reference`; nunca a URL), `PORTAL_LOGOUT`, `PORTAL_SESSION_REVOKED` (`reason`: `management`, `debtor_anonymized`, `session_limit`, `browser_replaced` — nova entrada no mesmo navegador —, `refresh_reuse`), `PORTAL_PRIVACY_ACKNOWLEDGED`; documento sempre mascarado. Retomada pelo cookie ao recarregar a página (decisão 1683): `PORTAL_SESSION_RESUMED` (`portal`); recusa de sessão identificada → `SESSION_EXPIRED` do devedor (`reason`: `portal_mismatch`, `idle`, `absolute`); cookie desconhecido → `SESSION_EXPIRED` anônimo (`reason` `refresh_unknown`, `portal`); reuso → `TOKEN_REUSE_DETECTED` + `PORTAL_SESSION_REVOKED`; `Origin` ausente → `ACCESS_DENIED` (`reason` `portal_refresh_without_origin`); `Origin` estranho é recusado antes pelo filtro de CORS da cadeia de segurança (403, sem chegar ao controller) — o `portal_refresh_untrusted_origin` fica como segunda camada; cookie ausente só conta na métrica (é o primeiro acesso de todo devedor: a entrada sempre tenta retomar, porque o JavaScript não vê o cookie `HttpOnly`, então um 401 em `/api/portal/v1/sites/{slug}/session/refresh` por primeira visita é o caminho normal e entra no `HTTPCode_Target_4XX_Count` do ALB). Nunca o valor do cookie nem o hash.

### 3.15 Atributos dos eventos de reclamações (complaint)

Ids de credor, devedor e caso, canal (`PROCON`, `CONSUMIDOR_GOV`, `BACEN`, `CREDITOR_OMBUDSMAN`, `RECLAME_AQUI`, `OTHER`) e
`subject` em todos. **Nunca** o resumo, a resposta ou o protocolo externo. Referência `complaint`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `complaint.registered` | reclamação registrada | `deadlineSource` (`INFORMED`, `CHANNEL_RULE`, `DEFAULT`), `responseDays`, `withCase`, `withDebtor`, `hoursToRegister` (recebimento → registro) |
| `complaint.assigned` | responsável definido, trocado ou retirado | `mode` (`manual`, `take`), `unassigned` |
| `complaint.answered` | resposta ao canal registrada | `onTime`, `daysToAnswer`, `daysLate` |
| `complaint.closed` | encerrada | `outcome` (`RESOLVED`, `NOT_ACCEPTED`, `UNFOUNDED`, `CLOSED_BY_CHANNEL`), `onTime`, `daysOpen` |
| `complaint.overdue` | prazo vencido sem resposta (job, uma vez por prazo) | `daysLate`, `assigned` |
| `complaint.evidence_scanned` | evidência verificada (quarentena) | `verdict`, `engine`, `attempts`, `minutesInQuarantine` |

Log de acesso: `SENSITIVE_DATA_VIEWED` (`resource=complaint`, `field=summary,response`) ao abrir o detalhe;
`FILE_DOWNLOADED` (`resource=complaint_evidence`); `MALWARE_DETECTED` (`resource=complaint_evidence`, `sha256`,
`signature`).

### 3.11 Envelhecimento das pendências (pendingwork)

`pending_work.observed`: **primeira** consulta do dia em que um tipo de pendência aparece para o usuário (`GET /api/v1/me/pending-work`, tela inicial ou indicador da barra superior). Único por usuário, tipo e dia (tabela `pendingwork.daily_observation`, retenção 30 dias). Ator = o usuário; sem credor, devedor ou valor. Insumo de gestão: quais pendências envelhecem, para quem e com que frequência ficam vencidas. Desenho em `tecnico/desenho/pendencias.md`.

| Atributo | Conteúdo |
| --- | --- |
| `itemType` | código estável da pendência (ex.: `payment.external_review`, `legal.deadlines_due`) |
| `source` | módulo dono (`payment`, `negotiation`, `ingestion`, `settlement`, `incentive`, `compliance`, `collection`, `communication`, `legal`, `assistant`, `scoring`) |
| `total`, `overdue`, `dueToday`, `severity` | contagens e destaque (`OVERDUE`, `DUE_TODAY`, `NORMAL`) no momento da observação |
| `oldestAgeHours`, `ageBand` | idade do item mais antigo e faixa (`<1d`, `1-3d`, `3-7d`, `7-30d`, `30d+`) |
| `nextDueDate` | prazo mais próximo, quando a pendência tem prazo |

Consulta sugerida: `filter eventType = "pending_work.observed" | stats count(*), avg(attr.oldestAgeHours), sum(attr.overdue > 0) by attr.itemType, attr.ageBand`.

### 3.12 Atributos dos eventos do chat de suporte (helpdesk)

Nunca o texto da pergunta, da resposta ou do chamado, nome, documento ou contato: só ids, códigos de catálogo, contagens e consumo. Referência `helpdesk_message` (perguntas e avaliações) ou `support_ticket` (chamados); ator = o usuário interno.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `helpdesk.question_answered` / `helpdesk.question_unanswered` | resposta gravada (`ANSWERED` × `UNANSWERED`, `OUT_OF_SCOPE` ou `FAILED`) | `conversationId`, `turn`, `outcome`, `topic` (`HOW_TO`, `DATA_LOOKUP`, `BUSINESS_RULE`, `ACCESS`, `SYSTEM_ERROR`, `OUT_OF_SCOPE`, `OTHER`), `screen` (chave da tela do manual), `module`, `ticketDrafted`, `toolCalls`, `modelCalls`, `inputTokens`, `outputTokens`, `cost`, `costCurrency`, `model`, `promptVersion`, `knowledgeVersion` (versão do JSON do manual + `.` + 8 hex dos valores de configuração usados nas frases, ex.: `759cd01a428772b3.1a2b3c4d`), `errorCode`; `durationMs` |
| `helpdesk.feedback_recorded` | avaliação 👍/👎 (inclusive troca) | `conversationId`, `rating` (`UP`/`DOWN`), `reason` (catálogo), `screen`, `topic`, `outcome` |
| `helpdesk.ticket_drafted` | IA preparou o chamado | `conversationId`, `screen` |
| `helpdesk.ticket_opened` | issue aberta (ou duplicado de uma aberta) | `conversationId`, `screen`, `duplicate`, `duplicateOf`, `attempts`, `recovered` (encontrada pelo marcador), `minutesToConfirm`, `issueNumber` |
| `helpdesk.ticket_cancelled` | pessoa decidiu não enviar | `conversationId`, `screen` |

Log de acesso: `SUPPORT_DATA_QUERIED` (`via=helpdesk`, `tool`, `outcome` `ok`/`not_found`, `results`, `resourceIds` — até 20 —, `conversationId`, `screen`) a cada consulta de dados do chat; `ACCESS_DENIED` com `via=helpdesk`, `tool` e `permission` quando a ferramenta exige permissão que a pessoa não tem; `SUPPORT_TICKET_OPENED` (`repository`, `issueNumber`, `ticketId`) na abertura da issue.

### 3.13 API pública de integração (publicapi)

Nunca o segredo do token (só o prefixo `gck_…` e o id), nem dados de devedor. Referência `integration_token`, `service_contract`, `usage_statement` ou `import_batch`; ator = usuário (gestão) ou sistema (fechamento automático, atribuição assíncrona).

| Evento | Quando | Atributos |
| --- | --- | --- |
| `public_api.token_created` | token criado | `scopes`, `rateLimitPerMinute`, `ipRestricted`, `expires`; `creditorId` |
| `public_api.token_revoked` | token revogado (pela assessoria ou, com `byPlatform=true`, pela equipe da plataforma) | `previousState`, `ageDays`, `byPlatform` |
| `public_api.token_paused` | token pausado pela equipe da plataforma (bloqueio reversível de consumo) | `byPlatform`, `scheduledResume`, `scheduledHours`; `creditorId` — sem o motivo (texto livre, fica na auditoria e no log de acesso) |
| `public_api.token_resumed` | pausa encerrada pela plataforma ou pela retomada agendada | `byPlatform`, `trigger` (`MANUAL`, `SCHEDULED`), `pausedHours`; `creditorId` |
| `public_api.token_rotated` | novo segredo | `graceMinutes`, `rotationCount` |
| `contract.integration_pricing_defined` | nova versão das condições de cobrança das integrações no contrato do credor (módulo organization; vale do próximo ciclo) | `version`, `usageClosingDay`, `includedRequests`, `includedMbIn`, `includedMbOut`, `includedRecords`; `amount` = mensalidade; referência `service_contract` |
| `public_api.statement_closed` | extrato de um ciclo de consumo gravado (automático ou manual) | `periodStart`, `periodEnd`, `closingDay`, `revision`, `requests`, `billableRequests` (2xx/3xx), `clientErrors`, `throttled`, `serverErrors`, `billableMbIn`, `billableMbOut` (MB inteiros de 1.048.576 bytes, por token), `records`, `contractNumber`, `pricingVersion`; `amount` = total |
| `public_api.records_processed` | fim de lote de importação enviado por token | `tokenId`, `titlesCreated`, `titlesUpdated`, `debtorsAffected`, `records`; `portfolioId` |

Log de acesso: `PUBLIC_API_REQUEST` uma linha por requisição autenticada (`actorType=INTEGRATION`, `actorId` = token, `principal` = prefixo; `detail.tokenPrefix`, `detail.creditorId`, `detail.method`, `detail.status`, `detail.bytesIn`, `detail.bytesOut`, `detail.latencyMs`, `detail.records`; `route`, `clientIp`, `requestId`, `userAgent` do contexto; `success` = status < 400); `INTEGRATION_TOKEN_REJECTED` (`detail.reason`: `missing`, `malformed`, `unknown`, `secret_mismatch`, `revoked`, `expired`, `paused`, `ip_not_allowed`, `tenant_inactive`, `creditor_inactive`); `INTEGRATION_TOKEN_CREATED`/`ROTATED`/`REVOKED` (`tokenId`, `prefix`); `INTEGRATION_TOKEN_RESUMED` com `trigger=SCHEDULED` (ator de sistema) na retomada agendada; `PERMISSION_CHANGED` (`resource=integration_token`) na edição de limite e IPs; `ACCESS_DENIED` (`reason=scope_outranks_actor`) na tentativa de conceder escopo fora do perfil; `DATA_EXPORTED` nas exportações de consumo e extrato.

Consumo para faturamento: tabela `publicapi.usage_hourly` (soma por credor, token, hora, método e rota, gravada em lote a cada minuto; bytes totais e bytes das requisições cobráveis) — não é log, é insumo do extrato. Tráfego recusado: `publicapi.usage_rejected_hourly` (soma por credor, token, hora, **motivo** e método das recusas na autenticação de um token cujo segredo confere; gravada no mesmo lote) — insumo das telas de tráfego da plataforma, nunca do extrato (decisões 761–762).

### 3.14 Faturamento da plataforma às assessorias (publicapi)

Cobrança da plataforma à assessoria pelo consumo de todos os tokens dela (docs/negocio/api-publica.md §9). Eventos gravados **no tenant da assessoria cobrada** (o `tenantId` do evento é a assessoria), sem dado pessoal; ator = sistema (`system:publicapi.platform_billing` quando a equipe da plataforma age pela troca de tenant, ou `system:publicapi.platform_statement_closing` no fechamento automático). Referência `platform_billing_policy` ou `platform_statement`.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `platform_billing.policy_defined` | versão da política da plataforma registrada (a 1ª vale no ciclo em andamento; as demais, do próximo ciclo) | `policyVersion`, `closingDay`, `tiered`, `tiers`, `includedRequests`, `includedMbIn`, `includedMbOut`, `includedRecords`, `startDate`; `amount` = mensalidade |
| `platform_billing.statement_closed` | extrato da plataforma de um ciclo gravado | `periodStart`, `periodEnd`, `closingDay`, `revision`, `trigger` (`SCHEDULED`, `MANUAL`, `REVISION`), `cycleKind`, `cycleDays`, `referenceCycleDays`, `policyVersion`, `requests`, `billableRequests`, `clientErrors`, `throttled`, `serverErrors`, `billableMbIn`, `billableMbOut`, `records`, `creditors`, `tokens`; `amount` = total |

Auditoria: `platform_billing.policy_created`, `platform_billing.policy_version_added`, `platform_billing.policy_term_changed`, `platform_statement.closed`, `platform_statement.reclosed` — na trilha da assessoria (entidade da política ou do extrato, `requestedByPlatformUserId`) e, quando a ação é da equipe da plataforma, também na trilha da plataforma (entidade `tenant` = assessoria, `targetTenantId`). Log de acesso (tenant da plataforma): `PLATFORM_TENANT_DATA_VIEWED` em toda consulta da plataforma a dados de uma assessoria (`resource` = `platform_billing_overview`, `platform_billing_position`, `platform_statement_preview`, `platform_statement_list` ou `platform_statement`; `targetTenantId`, `resourceId`; no consolidado, `tenants`), `DATA_EXPORTED` (`resource=platform_statement`, `targetTenantId`, `usageHash`) e `ACCESS_DENIED` (`reason=platform_tenant_required`) quando a permissão aparece fora do tenant da plataforma. Na assessoria, `DATA_EXPORTED` na exportação do próprio extrato.

**Controle dos tokens pela plataforma** (api-publica.md §9.3, decisão 771). Auditoria na trilha da assessoria: `integration_token.paused` (motivo, `resumeAt`, `byPlatform`, `requestedByPlatformUserId`), `integration_token.resumed` (motivo, `trigger` `MANUAL`/`SCHEDULED`), `integration_token.revoked` (com `byPlatform`); na trilha da plataforma (entidade `tenant`): `platform_api_token.paused`, `.resumed`, `.revoked`, `.paused_all`, `.resumed_all` (motivo, `tokenId`/`prefix`/`creditorId` ou `affected`/`skipped`). Log de acesso da plataforma: `INTEGRATION_TOKEN_PAUSED`, `INTEGRATION_TOKEN_RESUMED`, `INTEGRATION_TOKEN_REVOKED` com quem fez (ator), `detail.reason`, `targetTenantId`, `tokenId`, `prefix`, `creditorId`, `byPlatform=true`, `resumeAt` (em massa: `bulk=true`, `affected`); `PLATFORM_TENANT_DATA_VIEWED` com `resource=platform_api_tokens` na lista. Eventos de negócio `public_api.token_paused`/`token_resumed`/`token_revoked` (§3.13) no tenant da assessoria. Aviso: evento de integração `PlatformTokensControlled` → e-mail `mail.sent{type=security_alert}` aos usuários com `PUBLIC_API_TOKEN_MANAGE`.

**Cadastro das assessorias pela plataforma** (decisões 1800–1803). Auditoria na trilha da plataforma (entidade `tenant` = assessoria, `targetTenantId`, motivo): `tenant.created`, `tenant.registration_corrected` (antes e depois de `legalName`, `tradeName`, `cnpj` e `slug`, só os alterados) e `tenant.status_changed`; na trilha da assessoria (ator de sistema `organization.platform_tenant_admin`, `requestedByPlatformUserId`, motivo): `tenant.registration_corrected_by_platform` e `tenant.status_changed_by_platform`. A própria assessoria: `tenant.settings_updated`. Log de acesso da plataforma: `PLATFORM_TENANT_DATA_VIEWED` (`resource=tenant_registration`, `targetTenantId`) ao abrir o formulário e `ACCESS_DENIED` (`reason=platform_tenant_required`) com `TENANT_MANAGE` fora do tenant da plataforma. Log técnico `Cadastro da assessoria corrigido pela plataforma` só com `targetTenantId` e os campos alterados. Sem evento de negócio (decisão 1802). Aviso: evento de integração `TenantRegistrationCorrected` → e-mail `mail.sent{type=security_alert}` aos usuários com `ORG_SETTINGS_MANAGE` (e aos que aguardam a ativação, quando o identificador muda).

Consulta útil (tentativas de uso com token pausado por assessoria):

```
fields @timestamp, tenantId, actorId, principal
| filter eventType = 'INTEGRATION_TOKEN_REJECTED' and detail.reason = 'paused'
| stats count(*) as tentativas by tenantId, principal
| sort tentativas desc
```

### 3.16 Portal do credor (identity — ADR 0011)

Sem nome, e-mail ou IP da pessoa do credor: só o credor, o perfil e contagens.

| Evento | Quando | Atributos |
| --- | --- | --- |
| `creditor_portal.toggled` | portal do credor liberado ou desativado para um credor | `enabled` |
| `creditor_portal.user_invited` | pessoa do credor convidada, ou acesso refeito | `role`, `reinvite` |
| `creditor_portal.user_activated` | convite usado: senha e autenticador cadastrados | `role`, `hoursSinceInvite` |
| `creditor_portal.user_revoked` | acesso revogado pela assessoria | `role` |
| `creditor_portal.login` | sessão aberta (depois do MFA) | `role` |
| `creditor_portal.reconciliation_exported` | arquivo de baixas gerado pela pessoa do credor (settlement, 02/12/2026; decisão 1686) | `from`, `to`, `days`, `rows`, `bytes`, `layoutVersion`, `origin` (`creditor_portal`); nunca referência de título, nome ou documento. O mesmo download grava `DATA_EXPORTED` no log de acesso (`origin`, `resource=reconciliation_file`, `from`, `to`, `rows`, `sha256`) |

Auditoria: `creditor_portal.enabled`, `creditor_portal.disabled` (`sessionsRevoked`), `creditor_user.invited`,
`creditor_user.invite_refused` (`reason=internal_user_email`), `creditor_user.invitation_issued`,
`creditor_user.invitation_resent`, `creditor_user.activated`, `creditor_user.access_reset`, `creditor_user.role_changed`,
`creditor_user.revoked`, `creditor_user.password_changed`, `creditor_user.password_reset_issued`; marca própria do credor
(portal-credor.md §3h): `creditor_portal.site_changed` (entidade `creditor_portal_site`, credor; antes e depois de
`slug`, `primaryColor`, `accentColor` e `logoSha256`; no envio do logotipo, `contentType` e `size`),
`creditor_portal.logo_removed` (`logoSha256` anterior), `creditor_portal.site_copied_from_debtor`
(`copiedFrom=debtor_portal`, antes e depois). No portal do devedor, `portal.logo_changed` passa a gravar o `logoSha256`
anterior (SEG-20261202-07).

Log de acesso com `actorType=CREDITOR` (os tipos são os do login interno; `detail.portal=creditor` nos anônimos):
`LOGIN_SUCCESS`, `LOGIN_FAILURE`, `LOGIN_BLOCKED`, `MFA_CHALLENGE`, `MFA_SUCCESS` (com `detail.stepUp=true` na nova
verificação de uma ação, e `detail.purpose`), `MFA_FAILURE`, `MFA_ENROLLED` (ativação), `TOKEN_REFRESHED`,
`TOKEN_REUSE_DETECTED`, `SESSION_EXPIRED`, `SESSION_REVOKED`, `LOGOUT`, `PASSWORD_CHANGED`, `PASSWORD_RESET_REQUESTED`,
`PASSWORD_RESET_COMPLETED`, `RATE_LIMITED` (`operation=creditor_login`, `creditor_site` na marca e no logotipo do
endereço do credor); `LOGIN_FAILURE` com `detail.reason=creditor_site_mismatch` quando a pessoa entra pelo endereço de
outro credor (ou por um que não resolve) — sem o endereço no log (RS-147, RS-157); `ACCESS_DENIED` com
`detail.reason=creditor_auth_without_origin`/`creditor_auth_untrusted_origin` (Origin obrigatório). A gestão pela
assessoria registra `MFA_RESET` e `SESSION_REVOKED` com `detail.creditorUserId`.

E-mails: `mail.sent{type=creditor_invitation|creditor_password_reset|creditor_lockout|security_alert}` (o
`creditor_lockout` é o aviso de bloqueio do login, com o endereço e a marca do credor da conta; a marca do credor não
entra em nenhum log, evento nem métrica — nem endereço, cores, assessoria ou credor). A marca pública e o logotipo não
têm métrica própria: as recusas por limite aparecem em `RATE_LIMITED` (`operation=creditor_site`).

**Prestação de contas no portal** (creditorportal → settlement, fatia 4): os eventos de negócio são os do settlement
(`settlement.acknowledged`, `settlement.contested`) com `origin=creditor_portal`. Auditoria
`settlement_statement.acknowledged`/`settlement_statement.contested` com `actor_type=CREDITOR` e `origin`, `termId` e
`termSha256` (o termo fica em `settlement.statement_creditor_term`). Log de acesso: `FILE_DOWNLOADED`
(`resource=statement_export`, `origin=creditor_portal`), `MFA_SUCCESS`/`MFA_FAILURE` com `detail.purpose=statement_acknowledge`
`SCOPE_DENIED` (`resource=settlement_statement` ou `statement_export`) quando a pessoa tenta um demonstrativo ou arquivo de outro credor (a resposta é 404) e `ACCESS_DENIED` (`resource=settlement_statement`, `actorType`) quando outro tipo de ator chama os casos de uso do credor.
Sem métrica nova: `settlement.statements.transitions{status}` conta as respostas dos dois caminhos.

**Contestações no portal** (creditorportal → collection, fatia 5): a resposta usa o evento `dispute.creditor_responded`
com `source=CREDITOR_PORTAL` e a auditoria `dispute.creditor_responded` (`actor_type=CREDITOR`, `source`, `requestId`,
`documents`); cada documento gera `dispute.document_quarantined` e segue a verificação (evento `dispute.creditor_document_scanned`).
Log de acesso: `FILE_DOWNLOADED` (`resource=dispute_evidence`, `origin=creditor_portal`), `SCOPE_DENIED`
(`resource=dispute`) para contestação de outro credor (a resposta é 404), `ACCESS_DENIED` (`resource=dispute`) para
outro tipo de ator e `RATE_LIMITED` (`scope=creditor_upload`, só na primeira recusa de cada janela de 1 minuto — a métrica conta todas; decisão 1563) no limite de envios. Métricas: `collection.disputes.creditor_responses{source=CREDITOR_PORTAL}` e `creditor_portal.document_uploads.rejected{operation}`.

**Pagamento informado no portal** (creditorportal → payment, fatia 6): evento `payment.informed` com
`reviewReason=CREDITOR_PORTAL` e `origin=CREDITOR_DIRECT` (sempre em revisão; `informedBy` = id da pessoa do credor);
`payment.rejected`/`payment.confirmed` na decisão. Auditoria `payment.informed` e `payment.creditor_portal_reported`
(`actor_type=CREDITOR`; `titles`, `targetKind`, `sessionId`, `mfaVerifiedAt`, `evidenceScanVerdict`, `evidenceScanEngine`).
Log de acesso: `MFA_SUCCESS`/`MFA_FAILURE` com `detail.purpose=payment_report`, `MALWARE_DETECTED`
(`resource=payment_evidence`, `origin=creditor_portal`, sem nome de arquivo), `ACCESS_DENIED` (`resource=payment`) para
outro tipo de ator e `RATE_LIMITED` (`scope=creditor_upload`, `operation=payment_report` ou `payment_title_search`).
Métricas: `payment.creditor_portal.evidence_scans{engine,verdict}` (`clean`, `not_scanned`, `infected`, `unavailable` — alarmes sugeridos: qualquer `infected`, e `unavailable` acima de 5 em 5 minutos) e
`payment.creditor_portal.reports{outcome}` (`reported`, `rejected_limit`, `rejected_duplicate`); o limite de envios
reaproveita `creditor_portal.document_uploads.rejected{operation}`. Nenhum número de título, valor, nome de arquivo ou
código vai para log técnico ou métrica.

**Início e "Minha atividade" no portal** (creditorportal → analytics, settlement, collection, payment e identity,
fatia 7): **nenhum evento de negócio novo** (só leituras). Log de acesso: `RATE_LIMITED` (`scope=creditor_read`,
`operation=overview|awaiting|activity`, `limit`) no limite de leituras por pessoa (30 por minuto no Início e na atividade,
60 no "Aguardando você"), só na primeira recusa de cada janela de 1 minuto por pessoa e operação (a métrica conta todas;
decisão 1563); `USER_DIRECTORY_QUERIED` (`detail.scope=creditor_team`, `origin=creditor_portal`) a cada
consulta da atividade do time; `ACCESS_DENIED` (`permission=CREDITOR_ACTIVITY_VIEW`) quando o perfil sem a permissão pede
o time, e (`resource=creditor_indicators` ou `creditor_activity`, `actorType`) quando outro tipo de ator chama as portas
do credor. A própria "Minha atividade" lê a auditoria (`actor_type=CREDITOR`) e o log de acesso das pessoas do credor
(`LOGIN_SUCCESS`, `LOGOUT`, `PASSWORD_CHANGED`, `MFA_ENROLLED` e `FILE_DOWNLOADED` e `DATA_EXPORTED` — este como `FILE_EXPORTED`, o arquivo de baixas, SEG-20261202-13 — com `origin=creditor_portal`) pela
lista branca de `identity.domain.service.CreditorActivityCatalog`. Log técnico: WARN "Início do portal do credor lento"
acima de 2 s, só com `durationMs`; WARN "Fonte do Início do portal do credor indisponível" com `source`
(`INDICATORS`, `TRANSFER`, `DISPUTES`, `STATEMENTS`, `PAYMENTS`) e a classe do erro, só para falha técnica (indisponível,
banco — inclusive o tempo limite de `app.creditor-portal.source-timeout`, padrão 2 s, por fonte — e transação; decisão
1558). Métricas
`creditor_portal.overview.duration{cache}`, `creditor_portal.reads.rejected{operation,reason}`,
`creditor_portal.activity.requests{scope}` e `creditor_portal.sources.unavailable{source}` (§5). Nenhuma tag de
assessoria, credor ou pessoa.

**Consulta de títulos (Portal 2, ADR 0017; decisões 1903–1933).** Sem evento de negócio novo: a busca e a ficha são
leituras. Log de acesso: `SENSITIVE_DATA_VIEWED` a cada nome do devedor mostrado (`origin=creditor_portal`,
`resource=debtor_name`, `resourceId` = título, `creditorId`; nunca o nome), `SCOPE_DENIED` na ficha ou no nome de título de outro
credor e `RATE_LIMITED` com `scope=creditor_quota` (`operation=debtor_name`, `limit`) quando a cota diária se esgota
(e `scope=creditor_read` no limite por minuto). O termo da busca vai no corpo do `POST` e nunca entra no log de acesso
(rota), no log técnico, em métrica ou evento. "Minha atividade" do time mostra a consulta do nome como
`DEBTOR_NAME_VIEWED` (referência `TITLE`). Log técnico: WARN "Fonte da consulta de títulos do portal do credor
indisponível" com `source` (`CASES`, `AGREEMENTS`, `PAYMENTS`, `MOVEMENTS`, `DISPUTES`) e a classe do erro; INFO/ERROR
da retenção das cotas (`creditorportal.usage-quota-retention`, só `tenantId` e `deleted`; a falha também conta em
`creditor_portal.jobs.failures{job}`); WARN "Consumo da cota do nome no portal do credor não devolvido" só com a
classe do erro (decisão 1924: o nome não chegou a ser mostrado e a devolução falhou; o pior caso é um uso a mais no
dia). Métricas `creditor_portal.title_reads{operation}`, `creditor_portal.quota.refused{quota}`,
`creditor_portal.quota.busy{quota}` (429 `creditor_portal.busy`, SEG-20261207-61) e as fontes em
`creditor_portal.title_sources.unavailable{source}` (§5; separadas das do Início desde a decisão 1923).

**Ficha "Devedor" (ADR 0020; decisões 2003–2020).** Sem evento de negócio novo: a ficha é leitura. Log de acesso:
`SENSITIVE_DATA_VIEWED` a cada abertura (`origin=creditor_portal`, `resource=debtor_analysis`, `resourceId` = título
âncora, `creditorId`; nunca o devedor, o nome ou o documento), `SCOPE_DENIED` na abertura de título de outro credor e
`RATE_LIMITED` com `scope=creditor_quota` (cota da pessoa) ou `creditor_quota_shared` (cota do credor), com
`operation=debtor_analysis` e `limit` (e `scope=creditor_read` no limite por minuto). "Minha atividade" do time mostra
`DEBTOR_ANALYSIS_VIEWED` (referência `TITLE`). Log técnico: WARN "Fonte da ficha do devedor no portal do credor
indisponível" com `source` (`TITLES`, `CASES`, `AGREEMENTS`, `PAYMENTS`, `REQUESTS`, `LEGAL`) e a classe do erro; WARN
"Consumo da cota da ficha do devedor no portal do credor não devolvido" só com a classe do erro. Métricas
`creditor_portal.title_reads{operation=debtor_analysis|debtor_titles|debtor_timeline}`,
`creditor_portal.quota.refused{quota=debtor_analysis|debtor_analysis_creditor}`,
`creditor_portal.quota.busy{quota=debtor_analysis}`, `creditor_portal.sources.unavailable{source=debtor_*}`,
`creditor_portal.debtor_timeline.duration`, `.slow` e `.budget_exhausted` (§5). Nenhuma tag de assessoria, credor,
pessoa ou devedor. Fonte que não roda porque o orçamento da página acabou (`ReadDeadline`, decisão 2022) sai com a
classe `TemporarilyUnavailableException` no WARN da fonte.

### 3.17 Mensagens do credor na contestação (creditorrequest, fase C2)

Credor, `context` (`dispute`) e a referência `dispute` em todos. **Nunca** o texto, o nome do arquivo, a pessoa do
credor, o usuário da assessoria nem o devedor (decisões 1885–1897 e 1901).

| Evento | Quando | Atributos |
| --- | --- | --- |
| `creditor_request.message_sent` | pessoa do credor enviou mensagem pelo portal | `direction` (`from_creditor`), `documents` (quantidade), `awaitingBefore` |
| `creditor_request.message_answered` | assessoria respondeu à mensagem | `direction` (`to_creditor`), `answeredPending`, `overdue` (respondida depois do "responde até"), `documents` (quantidade enviada ao credor) |
| `creditor_request.document_quarantined` | documento da mensagem gravado na quarentena | `contentType`, `size` |
| `creditor_request.document_released` / `creditor_request.document_infected` | varredura terminou (liberado, inclusive sem verificação, ou infectado) | `verdict`, `engine`, `attempts`, `minutesInQuarantine` |
| `creditor_request.document_attached` | analista juntou o documento como evidência | `contentType` |
| `creditor_request.daily_limit` | envio recusado por teto diário (gravado na mesma transação da recusa, que é confirmada; decisão 1898) | `limit` (`dispute_messages`, `dispute_documents`, `conversation_documents`, `creditor_messages`, `creditor_bytes`; na resposta da assessoria com documentos, `agency_dispute_documents`, `agency_conversation_documents`, `agency_user_documents`, `agency_user_bytes`; no Portal 3, `title_suspensions` e `case_suspensions`, decisão 1937) |

Log de acesso: `SENSITIVE_DATA_VIEWED` (`resource=creditor_request`, `fields=messages`, `disputeId`; `anonymizedDebtor=true` quando o devedor já foi anonimizado, decisão 2065) ao abrir a conversa na assessoria (quando
há mensagens); `FILE_DOWNLOADED` (`resource=creditor_request_document`, `origin=creditor_portal|internal`; no portal, `direction` `to_creditor` para o documento da assessoria e `from_creditor` para o do credor);
`MALWARE_DETECTED` (`sha256`, `signature`). Auditoria em [creditorrequest.md](desenho/creditorrequest.md) §7.
Envios simultâneos do mesmo credor que esperam a trava por mais de 3 s recebem 429 `creditor_request.busy` (`Retry-After: 3`), sem evento nem métrica próprios: a recusa é de capacidade, não de uso (SEG-20261205-77).

### 3.18 Instruções do credor (creditorrequest, Portal 3 — ADR 0018)

Credor, a referência `creditor_request` (o próprio pedido), `context` (`title`, `case`, `portfolio`, `creditor`) e
`theme` (tema encaminhado) em todos. **Nunca** o texto do credor, o título, o devedor, a pessoa do credor ou o usuário
da assessoria (decisões 1934–1949).

| Evento | Quando | Atributos |
| --- | --- | --- |
| `creditor_request.opened` | pessoa do credor abriu uma instrução (inclusive a suspensão na hora) | `location`, `effect` (`information`, `immediate`, `operational`, `rule`), `documents` |
| `creditor_request.immediate_action_applied` | suspensão na hora gravada no dono, na mesma transação do pedido | `target` (`title`, `case`), `reason` (motivo codificado) |
| `creditor_request.acknowledged` | "Ciente" da assessoria (suspensão na hora, informação, situação do devedor) | `effect`, `overdue` |
| `creditor_request.completed` / `creditor_request.declined` | assessoria concluiu ou recusou o pedido | `overdue` |
| `creditor_request.triaged` | reclassificação na triagem | `from`, `to` |
| `creditor_request.resumed` | assessoria retomou a cobrança suspensa pelo pedido (mensagem do sistema ao credor) | `target`, `reason` (motivo da retomada) |

Recusas da suspensão na hora por teto: `creditor_request.daily_limit` (§3.17) com `limit=title_suspensions` ou
`case_suspensions`. Log de acesso: `SENSITIVE_DATA_VIEWED` (`resource=creditor_request`) ao abrir a ficha do pedido na
assessoria; `FILE_DOWNLOADED` nos documentos. Auditoria em [creditorrequest.md](desenho/creditorrequest.md) §10.7.

## 4. Consultas úteis (CloudWatch Logs Insights)

```
# p95 de latência por rota (técnico)
filter logger = "http.request"
| stats pct(durationMs, 95) as p95, count(*) as req by `http.route`
| sort p95 desc

# erros por tenant (técnico)
filter level = "ERROR" | stats count(*) by tenantId, logger

# falhas do Amazon Bedrock por modelo e código da AWS (técnico — sem conteúdo da conversa)
filter provider = "bedrock" and level = "WARN"
| stats count(*) by model, tier, outcome, errorCode

# custo e nível de modelo dos turnos do assistente por credor (negócio)
filter eventType in ["assistant.replied", "assistant.handoff_triggered", "assistant.draft_proposed"]
| stats sum(`attr.cost`) as custo, sum(`attr.advancedModelCalls`) as avancadas, sum(`attr.modelCalls`) as chamadas by creditorId, `attr.modelTier`

# importação PDF: custo de IA, reaproveitamento de mapas e taxa de edição por credor (negócio)
filter eventType in ["pdf_import.map_proposed", "pdf_import.map_reused", "pdf_import.map_approved"]
| stats count(*) as eventos, sum(`attr.aiCost`) as custo_ia, sum(`attr.userEdits`) as edicoes by creditorId, eventType

# funil de negociação por credor (negócio)
filter eventType in ["proposal.created", "agreement.formalized", "payment.confirmed"]
| stats count(*) by creditorId, eventType

# valor recuperado por operador no dia (negócio)
filter eventType = "payment.confirmed"
| stats sum(amount) by actorId, bin(1d)

# resultados das chamadas do discador por campanha e dia (negócio)
# abandono = ABANDONED ÷ (ANSWERED + ABANDONED); ASR = (ANSWERED + VOICEMAIL + ABANDONED) ÷ total
filter eventType = "call.completed" and `attr.origin` = "DIALER"
| stats count(*) by `attr.campaignId`, `attr.result`, bin(1d)

# etapas puladas por motivo e campanha (negócio)
filter eventType = "campaign.step_skipped"
| stats count(*) by `attr.campaignCode`, `attr.reason`

# chat de suporte: perguntas sem resposta por tela e tema (negócio)
filter eventType = "helpdesk.question_unanswered"
| stats count(*) as semResposta by `attr.screen`, `attr.topic`, `attr.outcome` | sort semResposta desc

# chat de suporte: chamados abertos por tela e avaliação das respostas (negócio)
filter eventType in ["helpdesk.ticket_opened", "helpdesk.feedback_recorded"]
| stats count(*) by eventType, `attr.screen`, `attr.rating`

# consultas de painel lentas (técnico)
filter message = "Consulta de painel lenta"
| stats count(*), pct(durationMs, 95) by report, groupBy

# tours mais dispensados (técnico — adoção da interface)
filter event = "ui.onboarding.tour_recorded"
| stats count(*) by tourId, outcome | sort count(*) desc

# tentativas de login negadas por IP (acesso)
filter eventType in ["LOGIN_FAILURE", "LOGIN_BLOCKED"]
| stats count(*) as falhas by clientIp | sort falhas desc

# conexões ao operador interrompidas (técnico — alarme telephony-bridge-interrupted, §6.1); instance = quem retomou o job
# salva como gestor-cobranca-<env>/tecnico/conexoes-interrompidas
fields @timestamp, tenantId, callId, instance, process
| filter logger like /ProviderBridgeJob/ and level = "WARN" and ispresent(callId)
| sort @timestamp desc
| limit 100
```

## 5. Métricas (Micrometer → CloudWatch, namespace `GestorCobranca`)

| Métrica | Uso |
| --- | --- |
| `http.server.requests` (percentis, SLO 200 ms/500 ms/1 s/2 s) | latência e erros por rota |
| `publicapi.requests{method,route,status,outcome}` (timer com histograma), `publicapi.bytes{direction,route}`, `publicapi.records{route}` | API pública: latência, volume, bytes reais do corpo e registros por rota (sem credor/token nas tags) |
| `publicapi.auth{outcome}`, `publicapi.tokens.lifecycle{operation}` | aceites e recusas de token por motivo (alarme em `secret_mismatch` anômalo; `outcome=paused` = recusas por token pausado pela plataforma); criação, rotação, revogação, e as operações da plataforma `paused_by_platform`, `resumed_by_platform`, `revoked_by_platform`, `resumed_scheduled` |
| `publicapi.requests.rejected{reason}` | recusas na autenticação de tokens identificados (segredo correto), por motivo (`paused`, `revoked`, `expired`, `tenant_inactive`, `creditor_inactive`, `ip_not_allowed`) — tráfego recusado medido, sem tenant/token nas tags |
| `publicapi.tokens.resume.duration`, `publicapi.tokens.resume_failures` | job de registro das retomadas agendadas (a cada 5 min): duração e falhas por assessoria (alarme) |
| `identity.creditor_login_throttle.purged` | estado do limite por IP do login do credor apagado pela retenção de 24 h (decisão 1403) |
| `identity.creditor_sessions.expired` | sessões do portal do credor expiradas pelo job de limpeza (inatividade ou prazo absoluto) |
| `identity.platform_token_notices{action}` | e-mails de aviso enviados à assessoria pelo controle de tokens da plataforma (`paused`, `resumed`, `auto_resumed`, `revoked`) |
| `identity.tenant_registration_notices` | e-mails de aviso enviados à assessoria quando a plataforma corrige o cadastro dela (decisão 1802) |
| `publicapi.usage.pending_keys`, `publicapi.usage.flushed_rows{outcome}`, `publicapi.usage.flush.duration` | acumulação em memória e gravação em lote do consumo (alarme em `outcome=failed`) |
| `publicapi.statements.closed{trigger}`, `publicapi.statements.close_failures` | fechamento diário dos ciclos encerrados (alarme em falhas) |
| `publicapi.billing.position.duration` | tempo de cálculo da posição do ciclo de consumo em andamento (tela Posição do credor e `GET /public-api/v1/billing/position`) |
| `publicapi.platform_billing.closing.duration`, `publicapi.platform_billing.closing.tenants_processed`, `publicapi.platform_statements.closed{trigger}`, `publicapi.platform_statements.close_failures` | fechamento diário da cobrança da plataforma (02h40): duração da execução, assessorias processadas, extratos gravados por origem (`scheduled`, `manual`, `revision`) e falhas por assessoria (alarme) |
| `publicapi.platform_billing.position.duration`, `publicapi.platform_billing.overview.duration` | tempo de cálculo da posição de uma assessoria e do consolidado da plataforma (cresce com o número de assessorias: uma troca de tenant por assessoria) |
| `hikaricp.*`, `jvm.*`, `process.*` | saúde do pool e da JVM |
| `business.events{type}` | volume de fatos de negócio |
| `access.events{type,success}`, `access.log.write_failures` | segurança e integridade do log de acesso |
| `http.forwarded.invalid_client_ip` | proxy confiável informou IP de cliente que não é IP literal (evento gravado sem IP, `clientIpInvalid=true`); deve ser zero |
| `crypto.legacy_format_reads` | leituras de campos cifrados no formato anterior ao v2 (sem vínculo com a assessoria); tende a zero conforme os registros são regravados |
| `jobs.pending`, `jobs.dead`, `jobs.duration{type,outcome}`, `jobs.executed{type,outcome}`, `jobs.recovered`, `jobs.lease_renewed` | fila de trabalho; `outcome` = `success`, `retry`, `dead` ou `lease_lost` (outra instância reivindicou o job depois do lease expirado: a execução antiga é desfeita, decisão 852) |
| `jobs.dispatched{outcome}` | execução imediata depois do commit (`JobQueue#enqueueAndDispatch`, decisão 904): `claimed` (reivindicado e executado na hora), `missed` (já reivindicado pelo ciclo normal ou por outra instância, ou não estava pronto), `busy` (sem vaga no executor `app.jobs.dispatch-concurrency`; fica para o ciclo normal), `rejected` (instância ou contexto em desligamento; fica para o ciclo normal), `claim_error` (falha ao reivindicar, nada reivindicado; fica para o ciclo normal) e `finish_error` (o job rodou mas a baixa não foi gravada; continua `RUNNING` e volta pelo lease expirado, log técnico em `ERROR`) — alarme sugerido em `busy` sustentado (aumentar `JOBS_DISPATCH_CONCURRENCY`) e em qualquer `finish_error`. Os logs da execução imediata carregam o MDC de correlação (`requestId` etc.) da thread que confirmou a transação, mais `process=job:<tipo>` |
| `events.publications.incomplete`, `executor.*{name=events}` | eventos de integração (consumidores repetem conflitos de concorrência transitórios até 4 vezes) |
| `executor.*{name=mail}` | envio de e-mail (executor próprio, não ocupa as threads de eventos) |
| `executor.*{name=portal_code_dispatch}` | envio do código de acesso do portal fora da requisição (fila cheia = códigos não enviados) |
| `audit.sealed`, `audit.seal.failures` | selagem da auditoria |
| `storage.operation{operation,category,outcome}` | S3 |
| `mail.sent{type,outcome}` | e-mail |
| `integration.calls{provider,operation,outcome}` | provedores externos (convenção para os adaptadores) |
| `compliance.contact_gate.decisions{operation,outcome}`, `compliance.contact_gate.denials{operation,reason}` | porteiro de contato (consultas e autorizações, motivos de negação) |
| `compliance.dsr.overdue{type}` | solicitações de titulares que passaram do prazo (alarme) |
| `compliance.vulnerability.markers{action}`, `compliance.vulnerability.suggestions{outcome}`, `compliance.vulnerability.offer_blocks{code}`, `assistant.vulnerability_suggestions{outcome}` | marcadores `registered`/`retired`/`erased` (sem categoria), sugestões no compliance do assistente (`created`, `ignored_marked`, `ignored_pending`, `confirmed`, `dismissed`), condições bloqueadas pela salvaguarda (`vulnerability.payment_capacity_exceeded`, `vulnerability.automated_channel_blocked`) e o resultado da sugestão no assistente (`created`, `ignored`, `rejected`, `error` — alarme em `error`) |
| `complaint.registered{channel}`, `complaint.answered{channel,on_time}`, `complaint.closed{channel,outcome}`, `complaint.overdue{channel}` | reclamações por canal; `complaint.overdue` = prazos vencidos sem resposta (alarme sugerido: qualquer ocorrência no canal `BACEN` ou `PROCON`) |
| `complaint.evidence.scans{engine,verdict}`, `complaint.evidence.scan.duration{engine}` | verificação de malware das evidências de reclamação (`clean`, `not_scanned`, `infected`, `unavailable`) |
| `creditor_requests.messages{direction,context}` | mensagens das conversas com o credor (`from_creditor`/`to_creditor`; `context=dispute`); sem dimensão de assessoria, credor ou pessoa |
| `creditor_requests.documents{engine,verdict}`, `creditor_requests.documents.scan.duration{engine}`, `creditor_requests.documents.attached` | varredura dos documentos das mensagens e juntadas como evidência |
| `creditor_requests.daily_limit.rejected{limit}` | envios recusados por teto diário (429 `creditor_request.daily_limit`; decisão 1887; `title_suspensions` e `case_suspensions` no Portal 3, decisão 1937) |
| `creditor_requests.retention.erased` | pedidos e conversas encerrados apagados pela retenção (job `creditorrequest.retention`, categoria `CREDITOR_REQUESTS`); prazo e origem (`TENANT`/`SYSTEM_DEFAULT`) no log técnico INFO "Retenção das conversas e instruções do credor executada" (`tenantId`, `job`, `erased`, `failed`, `retentionDays`, `retentionSource`) |
| `creditor_request.jobs.failures{job}` | falha de um agendamento do módulo, por assessoria (hoje só `job=creditorrequest.retention`; alarme `creditor-request-jobs-failures`, §6.7); ver o log técnico ERROR "Falha na retenção das conversas e instruções do credor" (`tenantId`, `job` e, quando a falha é de um pedido, `requestId`; o pedido fica para a execução seguinte sem prender os demais) |
| `creditor_requests.opened{theme,effect}` | instruções do credor abertas (Portal 3); sem dimensão de assessoria, credor ou pessoa |
| `creditor_requests.closed{theme,outcome,overdue}` | instruções encerradas (`outcome`: `completed`, `declined`, `acknowledged`; encerramento pelo contexto ou pela anonimização não conta) |
| `creditor_requests.response_time{theme}` | tempo da abertura até a assessoria concluir, recusar ou marcar "Ciente" (timer) |
| `creditor_requests.immediate_actions{target}` | suspensões na hora pelo portal (`title`, `case`); alarme `creditor-immediate-suspensions` |
| `collection.disputes.portal_intake{outcome}`, `portal.dispute_intake{outcome}` | contestações do portal registradas no collection (`OPENED`, `ALREADY_OPEN`, `NO_CASE`, `NO_TITLES`); `NO_CASE` crescendo = portal com carteira sem caso ativo |
| `compliance.restrictions.expired`, `compliance.retention.runs{category,dryRun,outcome}`, `compliance.retention.debtors{outcome}` | fim de vigência de restrições e execuções de retenção |
| `collection.cases.opened{trigger}`, `collection.cases.closed{reason}`, `collection.cases.transitions{from,to}` | ciclo de vida dos casos |
| `collection.eligibility.evaluations{outcome,changed}`, `collection.eligibility.reasons{reason}` | elegibilidade (RB02) e motivos de inelegibilidade |
| `collection.assignments{mode,owner}`, `collection.distribution.cases{strategy,outcome}` | mudanças de dono e distribuição em lote (casos sem destino = `unassigned`) |
| `collection.distribution.runs{trigger,strategy}`, `collection.distribution.tiered{tier,band}` | rodadas de distribuição em lote (`MANUAL`, `AUTOMATIC`) e casos atribuídos na distribuição por nível, por nível de quem recebeu × faixa de potencial (agregado, sem pessoa) |
| `collection.next_case.tiered{band,development}` | "próximo caso" em fila por nível: faixa entregue e se foi vez de desenvolvimento |
| `collection.auto_distribution{outcome}` | distribuição automática por fila: `executed`, `failed` (a falha também conta em `collection.jobs.failures{job=collection.auto_distribution}`) |
| `collection.next_case{outcome}`, `collection.next_case.duration{outcome}` (p50/p95/p99) | "próximo caso": `own_callback`, `queue`, `empty`, `capacity` |
| `collection.interactions{channel,direction,effective,source}` | volume de interações e contatos efetivos |
| `collection.tabulation_follow_ups{action,outcome}` | ações automáticas das tabulações (contestação, falecimento, contato inválido) |
| `collection.callbacks{status}`, `collection.promises{status}`, `collection.disputes{status}` | retornos, promessas e contestações por situação |
| `collection.disputes.overdue{type}` | contestações com prazo de resposta vencido (alarme) |
| `collection.disputes.assignments{mode}` | mudanças de responsável das contestações |
| `collection.disputes.commercial_outcomes{outcome}`, `collection.disputes.repeat_flagged{origin}` | desfecho comercial informado pelo credor nas contestações de produto; contestações de produto marcadas como reincidentes (decisões 1853–1854) |
| `collection.disputes.product_returns{event}` | etapa "aguardando devolução": `awaited`, `extended`, `overdue`, `received`, `not_returned`, `cancelled` (desistência) (decisões 1860–1862 e 1866); `reported`, `report_confirmed`, `report_declined` (recebimento informado pelo credor, fase C1, decisões 1876–1877). A falha da tarefa diária conta em `collection.jobs.failures{job=collection.dispute_return_overdue}` (WARN técnico "Devolução aguardada com prazo vencido" a cada sinalização) |
| `collection.disputes.creditor_mails{purpose,outcome}`, `collection.disputes.creditor_mail.duration` (p50/p95/p99) | e-mails ao credor (pedido, lembrete, cobrança): `sent`, `transient` (será repetido), `exhausted` (tentativas esgotadas), `rejected` (falha definitiva); duração do envio SMTP |
| `collection.disputes.creditor_overdue{type}`, `collection.disputes.creditor_responses{source}` | pedidos ao credor vencidos; respostas do credor (tela, API, e-mail, portal do credor) |
| `collection.disputes.debtor_notices{channel,outcome}`, `collection.disputes.adjustments{action,status}` | respostas ao devedor; ajustes sugeridos, feitos e dispensados |
| `collection.disputes.mail_replies.received{outcome,reason}` | e-mails ao subdomínio de respostas: `accepted`, `quarantined` (motivo: `sender_not_registered`, `authentication_failed`, `virus`, `spam`, `rate_limited`, `too_large`, `too_many_attachments`, `route_expired`, `dispute_closed`, `malformed`), `unrouted` (`no_reply_address`, `unknown_token`), `duplicate` — `authentication_failed`/`virus` em alta pedem atenção (falsificação) |
| `collection.disputes.mail_replies.attachments{outcome}` | anexos dos e-mails aceitos: `accepted`, `rejected_type`, `rejected_size`, `rejected_limit`, `rejected_active_content` (PDF com conteúdo ativo ou que não abre, decisão 1441) |
| `collection.disputes.mail_replies.decisions{outcome}`, `collection.disputes.mail_replies.time_to_confirmation` | `confirmed`, `dismissed`, `released`; tempo do recebimento à confirmação (p50/p95) — fila de e-mails sem leitura |
| `integration.calls{provider=sqs\|s3,operation=inbound_mail,outcome}` | leitura da fila e do bucket do SES inbound; erros contínuos = fila parada (alarmes `…-inbound-mail-age` e `…-inbound-mail-dlq`, [email-entrada.md](operacao/email-entrada.md) §4) |
| `collection.disputes.document_scans{engine,outcome}`, `collection.disputes.document_scan.duration{engine}` | verificação de malware dos documentos do credor pela API: `clean`, `not_scanned`, `infected`, `unavailable` (daemon fora; job tenta de novo) — `infected` > 0 e `unavailable` contínuo pedem alarme |
| `publicapi.document_uploads.rejected{operation}` | envios com documentos recusados pelo limite próprio por token (429) |
| `creditor_portal.document_uploads.rejected{operation}` | envios do portal do credor recusados pelo limite por pessoa do credor (429; `operation=dispute_response`, `dispute_message` — mensagem do credor na contestação, fase C2 —, ou `dispute_return_report` — recebimento do produto informado, fase C1, que não envia documento; o nome da métrica é o do limitador compartilhado) |
| `creditor_portal.overview.duration{cache}` (p50/p95/p99) | tempo do Início do portal do credor (indicadores + repasse estimado); `cache=hit`/`miss` do cache curto dos indicadores (60 s, por assessoria, credor e período), `none` quando os indicadores estão fora do ar |
| `creditor_portal.reads.rejected{operation,reason}` | leituras do portal do credor recusadas (429): pelo limite por pessoa (`reason=rate_limited`; `operation=overview\|awaiting\|activity\|statement_movements\|statement_download\|reconciliation_export\|dispute_messages\|dispute_message_download\|title_search\|title_portfolios\|title_detail\|debtor_name`) ou, no arquivo de baixas, pelo portão de gerações simultâneas (`operation=reconciliation_export`, `reason=busy`: 2 por instância e 1 por pessoa) |
| `creditor_portal.reconciliation.exports{format,outcome}` | arquivos de baixas pedidos (`format=csv`; `outcome=generated\|too_large\|invalid\|denied\|timeout\|failed`; `timeout` = 503 `reconciliation.timeout` da duração máxima, que também conta no alarme de 5xx do ALB); `failed` ou `timeout` contínuos pedem atenção, `too_large` frequente sugere rever os tetos |
| `creditor_portal.reconciliation.duration{outcome}` (p50/p95/p99) | tempo da geração do arquivo de baixas (acima de 2 s, WARN com a duração) |
| `creditor_portal.reconciliation.rows` | linhas de movimento por arquivo gerado (distribuição) |
| `creditor_portal.activity.requests{scope}` | consultas de "Minha atividade" (`scope=own\|team`) |
| `creditor_portal.title_reads{operation}` | consulta de títulos do portal do credor (Portal 2): `title_search` (buscas), `title_detail` (fichas abertas) e `debtor_name` (nomes do devedor mostrados, dentro da cota); nunca o termo, o título ou o nome |
| `creditor_portal.quota.refused{quota}` | cota diária do portal do credor esgotada (429): `quota=debtor_name` (`app.creditor-portal.debtor-name-daily-limit`), `debtor_analysis` (aberturas da ficha "Devedor" por pessoa, `app.creditor-portal.debtor-analysis-daily-limit`, 50) e `debtor_analysis_creditor` (por credor, `…-creditor-daily-limit`, 300); a pessoa está no log de acesso (`RATE_LIMITED`, `scope=creditor_quota` ou `creditor_quota_shared`) |
| `creditor_portal.quota.busy{quota}` | linha da cota presa além do `lock_timeout` de 3 s (429 `creditor_portal.busy` com `Retry-After: 3`, sem ler o nome nem gastar a cota; SEG-20261207-61, decisão 1924; hoje só `quota=debtor_name`). Rara: rajada de consultas da mesma pessoa ou transação longa segurando a linha; sem alarme próprio (a rajada também aparece em `creditor-read-rate-limited`) |
| `creditor_portal.sources.unavailable{source}` | fonte do Início ou do "Aguardando você" fora do ar numa resposta por falha técnica, inclusive o tempo limite de 2 s por fonte (`indicators`, `transfer`, `disputes`, `statements`, `payments`); a seção fica indisponível e o restante responde — contínuo pede atenção. Fontes da ficha "Devedor" com o prefixo `debtor_` (`debtor_titles`, `debtor_cases`, `debtor_attendance`, `debtor_agreements`, `debtor_payments`, `debtor_requests`, `debtor_legal`, `debtor_references` — referências dos títulos citados na linha do tempo — e `debtor_portfolio_titles` — títulos da carteira para o filtro dos pedidos; decisão 2017), inclusive as que não rodaram por orçamento esgotado |
| `creditor_portal.debtor_timeline.duration` | tempo de cada página da linha do tempo da ficha "Devedor" (todas as fontes; `Timer`) |
| `creditor_portal.debtor_timeline.slow` | páginas da linha do tempo acima de 3 s (base do alarme de lentidão, decisão 2016) |
| `creditor_portal.debtor_timeline.budget_exhausted` | páginas em que o orçamento total (`app.creditor-portal.debtor-timeline-budget`, 4 s) acabou antes de todas as fontes; as restantes saem como indisponíveis e a página vem sem cursor (decisão 2008); cada consulta tem como tempo limite só o que resta do orçamento (decisão 2022) |
| `creditor_portal.title_sources.unavailable{source}` | fonte da consulta de títulos fora do ar numa busca ou ficha (`cases`, `agreements`, `payments`, `movements`, `disputes`; decisão 1923): a parte afetada aparece como "Indisponível agora" e o restante responde — alarme `creditor-title-sources-unavailable` |
| `creditor_portal.jobs.failures{job}` | falha de um agendamento do portal do credor, por assessoria (hoje só `job=creditorportal.usage-quota-retention`, a retenção das cotas diárias; alarme `creditor-portal-jobs-failures`, §6.7); repetida, ver o log técnico ERROR "Falha na retenção das cotas diárias do portal do credor" (`tenantId`, `job`) |
| `collection.disputes.evidence_link{outcome}` | downloads do link de evidências (`served`, `expired`, `exhausted`, `unknown`, `malformed`, `rate_limited`) — recusas em alta podem indicar varredura |
| `integration.calls{provider=smtp,operation=dispute_mail,outcome}` | chamadas ao SMTP dos e-mails de contestação |
| `collection.sync.cases{trigger}`, `collection.sync.duration{trigger}` | sincronização/reavaliação em lote (carga, roteamento, política, carteira e `company_qualification`, a releitura da situação da empresa quando o critério passa a valer ou deixa de valer — F2.3c-2) |
| `collection.events.consumed{type}`, `collection.jobs.failures{job}` | consumo de eventos (inclui `case_score`, do scoring, `debtor_insolvency`, `contact_novelty`, `company_qualification` e `company_qualification_availability`, do debt, e `negotiator_tier`/`negotiator_tier_invalid`, do incentive) e falhas dos agendamentos (alarme `collection-jobs-failures`, §6.7) |
| `ingestion.batches.received{source,mode}`, `ingestion.batches.finished{source,mode,status}`, `ingestion.batch.duration{source,mode,status}` | volume e duração dos lotes de importação |
| `ingestion.files.rejected{reason}` | envios recusados no recebimento (tamanho, tipo pelo conteúdo, duplicidade, chave de idempotência…) |
| `ingestion.rows{mode,outcome}`, `ingestion.titles{outcome}`, `ingestion.issues{severity}`, `ingestion.issues.stored` | linhas válidas/rejeitadas, títulos criados/atualizados/inalterados/não gravados/suspensos, ocorrências |
| `ingestion.slice.duration{mode,outcome}`, `ingestion.row.write.duration{outcome}`, `ingestion.rows.retried` | desempenho do processamento (fatia, gravação por linha) e conflitos entre cargas simultâneas |
| `ingestion.format.columns{status}`, `ingestion.format.text_numbers{source}` | colunas monetárias por situação do formato (proporção de `AMBIGUOUS`/`MIXED` por origem) e valores numéricos em texto (no XLSX, "números armazenados como texto") |
| `ingestion.totals.checks{origin,result,hint}` | conferências de totais (`REVIEW`/`API`); **taxa de divergência** = `result=mismatch` ÷ total; `hint=scale` indica erro de separador decimal |
| `ingestion.review.alerts{type}`, `ingestion.review.decisions{decision}` | alertas de valor por tipo e decisões (confirmados, excluídos, reabertos) |
| `ingestion.review.commits{approval}`, `ingestion.review.approvals{decision}`, `ingestion.review.analysis.duration{outcome}` | efetivações (com/sem aprovação), decisões da segunda pessoa e duração da análise de valores |
| `ingestion.rows{mode,outcome=excluded}` | linhas excluídas na conferência e puladas na importação |
| `ingestion.rows.rejected{reason=erasure_request}` | linhas recusadas porque o devedor ou um coobrigado é titular eliminado a pedido (decisão 1471): por bloco, só na importação, ou na criação do devedor (corrida com a eliminação); também contam em `ingestion.rows{outcome=rejected}` |
| `compliance.erased_subject.returns_refused{source}` | tentativas de retorno do titular eliminado a pedido registradas (uma por pedido reconhecido; `import`, `debtor_form`, `co_obligor_form`). Alarme `erased-subject-returns-refused`: mais de 10 em 1 hora, somadas as origens (decisão 1608); no painel operacional, no widget "Alarmes" e no gráfico "Compliance (alarmes)" (a mesma soma, em janelas de 1 hora) |
| `ingestion.rows.rejected{reason=subject_anonymized}` | linhas recusadas porque o título ou o contrato, no credor, é de titular anonimizado — por bloco, no `RowWriter` ou no debt (decisões 1470 e 1477); também contam em `ingestion.rows{outcome=rejected}` |
| `ingestion.pdf.received{channel,layer}`, `ingestion.pdf.pages{layer}`, `ingestion.pdf.rejected{reason}` | PDFs recebidos (com texto × imagem), distribuição de páginas e recusas (`pdf_import.password_protected`, `pdf_import.javascript`, `pdf_import.malformed`, `pdf_import.too_many_pages`…) |
| `ingestion.pdf.mapping{origin,outcome}`, `ingestion.pdf.mapping.duration{origin,outcome}` | mapas por origem (`AI`, `TEMPLATE`, `VISUAL`, `NONE`) e se os totais do documento conferiram; **taxa de reaproveitamento** = `origin=TEMPLATE` ÷ total; `outcome=discarded`: a IA respondeu, mas a importação saiu do mapeamento durante a chamada (descartada), e o resultado foi ignorado (decisão 869) |
| `ingestion.pdf.ai.tokens{purpose,type}`, `ingestion.pdf.ai.cost{purpose,currency}` | tokens e custo estimado (`purpose` = `map` ou `visual`); as chamadas também têm `ingestion.pdf.bedrock.*` (latência, tokens, custo e erros por modelo, do cliente do kernel) e `integration.calls{provider=bedrock}` |
| `ingestion.pdf.analysis.duration{outcome}` | tempo de leitura do texto + aplicação do mapa + verificações (por consulta da tela) |
| `ingestion.batches.blocked{effect}` | lotes bloqueados por titular anonimizado (`cancelled_now`, `stop_requested`, `already_finished`, `found_in_load`; importacao.md §8.2); auditorias `import_batch.blocked_subject_anonymized`, `import_batch.blocked_subject_found`, `import_batch.file_request_sent` e `import_review.closed_by_system` (contada na transação do consumidor: uma nova tentativa pode contar de novo). O reenvio recusado conta em `ingestion.files.rejected{reason=import.file_blocked_subject_anonymized}`; o job de uso único `ingestion.pending-erasure` conclui a remoção pendente e conta em `ingestion.files.deleted{reason=anonymization}`; falha esgotada vai para a fila de jobs mortos (alarme dos jobs). Pendência envelhecida (`ingestion.pending_file_erasure` com mais de um dia) ainda não tem métrica própria |
| `ingestion.subject.recheck{outcome}` | reconferências do titular anonimizado no encerramento do lote (`finish` e `fail`, decisão 1625; importacao.md §8.2): `found` quando achou linha ainda fora do registro de bloqueio do lote — a corrida do SEG-20261130-05 **ou** o consumidor do `DebtorAnonymized` ainda pendente (ou registro anterior com mais de 500 linhas, que só guarda 500) —, `none` quando não achou; lote não iniciado não conta. Contada depois do commit. O achado também conta em `ingestion.batches.blocked{effect=found_in_load}` (se foi o primeiro bloqueio do lote) e audita `import_batch.blocked_subject_found` com `detectedBy=finish_recheck` (`load_block` na recusa do bloco, `deferred_recheck` no job `ingestion.subject-recheck`, que reconfere o lote encerrado como falho sem ela — `import_batch.failed` com `subjectRecheck=deferred` e WARN técnico "Encerramento do lote com a reconferência falhou" só com `batchId` e o tipo do erro, emitido depois do encerramento de emergência; auditoria `import_batch.subject_rechecked` com `linesFound` a cada reconferência adiada, ache ou não; decisão 1626; job esgotado: alarme `ingestion-subject-recheck-dead`, §6.5); nunca chave HMAC nem identificador em log |
| `ingestion.batches.stalled{outcome}` | varredura `ingestion.stalled-batch-sweep` (decisão 1627; importacao.md §8.2): `failed` = lotes recebidos ou em processamento sem atualização há `app.ingestion.stalled-batch-after` e sem job de processamento ativo, encerrados como falhos (`import_batch.failed` com `failureCode=import.stalled` e o WARN do próprio encerramento); `error` = falha ao encerrar um lote (ERROR só com o tipo do erro; tenta de novo na varredura seguinte) — valor persistente pede olhar o lote. A falha permanente do job de processamento encerra o lote com `failureCode=import.processing_unavailable`. Valor acima de zero = algum job morreu sem encerrar o lote: olhar a fila de jobs mortos |
| `ingestion.subject.recheck.rearmed{outcome}` | varredura `ingestion.subject-recheck-rearm`, uma vez por dia e na subida da aplicação (decisão 1790; importacao.md §8.2): `rearmed` = lotes com a reconferência adiada pendente há mais de 1 h e sem job `ingestion.subject-recheck` ativo — o anterior esgotou as tentativas — que ganharam job novo (WARN "Reconferência adiada rearmada" com assessoria e lote); `error` = falha ao selecionar os lotes de uma assessoria ou ao rearmar um lote (ERROR só com o tipo do erro; tenta de novo na execução seguinte) — alarme `ingestion-subject-recheck-rearm-error` (§6.5). `rearmed` acima de zero = a causa do alarme `ingestion-subject-recheck-dead` ainda não foi corrigida ou acabou de ser |
| `ingestion.files.deleted{reason}`, `ingestion.files.erasure_pending` | arquivos de importação descartados — `reason=retention` pela política `IMPORT_FILES`, `reason=anonymization` pelo titular anonimizado (SEG-20261124-D01, decisões 1460–1461) — e remoções deixadas pendentes porque o lote ainda está aberto (job `ingestion.file-retention`; um por arquivo, ainda que compartilhado por vários lotes); auditoria `import_batch.file_deleted` (lote mais antigo, `batches`, `fileSha256`, motivo com o prazo) |
| `ingestion.pdf.map.edits`, `ingestion.pdf.approved{origin,totals}`, `ingestion.pdf.records`, `ingestion.pdf.time_to_approval{origin}`, `ingestion.pdf.discarded`, `ingestion.pdf.templates.saved`, `ingestion.pdf.retention.deleted`, `ingestion.pdf.records.decided{decision,bulk}`, `ingestion.pdf.records.skipped{decision}` | edições do mapa, aprovações (totais conferidos × justificados), títulos por importação, tempo até a aprovação, descartes, mapas salvos, arquivos apagados pela retenção e títulos decididos (individual × em massa) e deixados de fora pela regra (ex.: confiança baixa confirmada só um a um) |
| `incentive.facts.consumed{type}` | fatos consumidos pelo módulo incentive por tipo de evento (`expected_recovery`, `interaction`, `call`, `message`, `case_status`, `case_assignment`, `case_balance`, `callback`, `promise`, `attribution`, `agreement_status`, `installment_status`, `payment_confirmed`, `payment_reversed`) |
| `incentive.facts.ignored{type,reason}` | evento consumido sem efeito nos fatos (`unknown_status` = situação nova do produtor ainda não tratada; `incomplete` = sem tarefa/horário/promessa). Crescimento contínuo = contrato do produtor mudou |
| `incentive.facts.out_of_order{type}` | evento de retorno/promessa mais antigo que o último já aplicado ao mesmo compromisso (entrega fora de ordem, tratada sem perda: a situação só avança ou vale o evento mais recente) |
| `incentive.ledger.entries{kind,beneficiary}`, `incentive.ledger.transitions{status}` | lançamentos do razão e liberações/dispensas |
| `incentive.payments.awaiting_attribution` | pagamento recebido antes da atribuição do acordo (crescimento contínuo = produtor sem `AgreementAttributionRecorded`) |
| `incentive.period.close.duration{trigger}`, `incentive.statements.calculated{trigger}`, `incentive.statements.transitions{status}` | fechamento de período e ciclo dos extratos |
| `incentive.exports{format}`, `incentive.jobs.failures{job}` | exportações para a folha e falhas dos agendamentos (alarme `incentive-jobs-failures`, §6.7) |
| `incentive.tier.rounds{outcome}` | rodadas da classificação de desempenho: `proposed_scheduled`, `proposed_manual`, `published`, `expired` (sem nível, nota ou pessoa) |
| `negotiation.simulations{actorType,outcome}`, `negotiation.simulation.offers{actorType}`, `negotiation.simulation.duration{actorType}` | simulações (OFFERED × NO_VALID_OFFER), ofertas geradas e latência do motor |
| `negotiation.guard.decisions{actorType,outcome}`, `negotiation.guard.violations{rule}` | validações de condições (WITHIN_AUTHORITY, REQUIRES_APPROVAL, REJECTED) e regras violadas |
| `negotiation.concession.escalations{actorType,level,reason}` | pedidos de subida na escada de concessões |
| `negotiation.policy.transitions{status}`, `negotiation.authority.changes{operation}`, `negotiation.authority.profiles_seeded` | ciclo das políticas, mudanças de alçada e semeadura dos perfis padrão |
| `negotiation.calculation.index_pending{index}` | cálculo com competência de índice não publicada (crescimento contínuo = tabela de índices desatualizada) |
| `negotiation.proposals{actorType,status}` | propostas criadas por situação inicial (DRAFT, PENDING_APPROVAL, HANDED_OFF, REJECTED = recusada pela política) |
| `negotiation.proposal.decisions{decision}`, `negotiation.proposal.approval_wait{decision}` | aprovações/recusas e tempo de espera na fila (F16) |
| `negotiation.proposal.acceptances{channel}`, `negotiation.proposal.expirations`, `negotiation.handoffs` | aceites por canal, propostas expiradas e transferências do assistente |
| `negotiation.agreement.transitions{status,origin}`, `negotiation.formalization.duration`, `negotiation.term.render.duration` | ciclo dos acordos por origem (humano × assistente) e latência da formalização e do termo |
| `negotiation.term.previews{purpose}`, `negotiation.term.version.rejected` | prévias do termo (`PREVIEW`, `READING_LINK`; `TEMPLATE` na prévia do modelo em edição) e aceites recusados porque o termo mudou desde a leitura ou o link não foi enviado (crescimento = modelo publicado com propostas em andamento ou falha no envio do link) |
| `negotiation.term_template.transitions{status}` | ciclo do modelo do termo por credor (`DRAFT`, `PUBLISHED`, `RETIRED`, `DISCARDED`) |
| `negotiation.term_link.issued{origin}`, `negotiation.term_link.opens{outcome}` | links de leitura do termo emitidos (`ASSISTANT`, `AGENT`) e aberturas (`served`, `malformed`, `unknown`, `expired`, `revoked`, `exhausted`, `proposal_closed`, `term_changed`, `rate_limited`); `unknown`/`malformed`/`rate_limited` em alta = tentativa de adivinhar tokens |
| `negotiation.installments.overdue` | parcelas que entraram em atraso |
| `negotiation.agreement.break_evaluations{outcome}` | acordos que atingiram a regra de quebra no job: BREAK, BREAK_SUSPENSION_USED (pagamento em revisão, mas a parcela já teve suspensão encerrada por recusa/prazo), SUSPEND, HOLD_SUSPENDED, HOLD_GRACE (carência após recusa), DEFER_IN_TRANSIT (pagamento confirmado ainda em baixa) |
| `negotiation.agreement.break_suspensions{event,reason}`, `negotiation.agreement.break_suspension.days{reason}` | suspensões da quebra iniciadas (`STARTED`) e encerradas (`ENDED` por APPROVED, REJECTED, DEADLINE, AGREEMENT_ENDED) e duração em dias; DEADLINE crescente = fila de revisão parada (WARN técnico a cada fim pelo prazo) |
| `payment.instructions{type,outcome}` | instruções: `created`, `reused`, `registered`, `failed`, `expired`, `cancelled`, `provider_cancelled`, `provider_cancel_refused`, `provider_unavailable` — `failed` (registro encerrado: recusa do PSP, PSP fora depois das novas tentativas ou conta Pix inativa ou sem certificado) tem o alarme `payment-provider-failed` (§6.4) |
| `payment.payments{source,method,status}`, `payment.confirmation.latency{source}` (p50/p95/p99) | transições de pagamento e tempo do pagamento à confirmação |
| `payment.allocations{kind,origin,outcome}`, `payment.leftovers{reason}`, `payment.agreement.outcomes{outcome}` | alocações (`allocated`, `leftover`, `released`, `reversed`), sobras (`no_target`, `agreement_closed`, `title_unavailable`, `excess`) e resultado da baixa no negotiation (UNAPPLIED contínuo = fila de realocação crescendo) |
| `payment.review.decisions{decision}`, `payment.review.wait{decision}` | revisão por segunda pessoa e espera na fila |
| `payment.creditor_reported.queries{tab,channel,outcome}` | consultas da aba "Pagamentos informados pelo credor" da lista "Baixas informadas pelo credor" (H07 2b): `tab=payments`, `channel` (`INTEGRATION`, `CREDITOR_PORTAL`, `OPERATOR`, `ALL`), `outcome` (`ok`, `empty`) — nunca credor, token ou valor |
| `payment.anonymizations`, `payment.anonymization.evidences_removed` | anonimizações do titular consumidas pelo payment e comprovantes apagados (SEG-20261124-D01, decisão 1458) |
| `payment.external.review_decisions{decision}` | pagamento externo: `AUTO`, `AMOUNT`, `DESTINATION_CUMULATIVE`, `INFORMER_CUMULATIVE`, `CREDITOR_CUMULATIVE` (integração do credor, todos os tokens) (crescimento dos acumulados = possível fracionamento) |
| `payment.pix.endpoint_refused{reason}`, `payment.pix_account.endpoint_changes{action}` | chamada a PSP recusada (`host_not_allowed`, `internal_address`, `invalid` — alarme) e criação/troca de endereços de conta Pix (`created`, `changed`; alerta de segurança) |
| `payment.reversals{reason,source}` | estornos |
| `payment.webhook.requests{provider,outcome}` | `ACCEPTED`, `DUPLICATE`, `UNKNOWN_ROUTE`, `UNAUTHENTICATED` (alarme), `MALFORMED`, `TOO_LARGE`, `RATE_LIMITED` |
| `payment.webhook.events{outcome}`, `payment.pix.sync{outcome}` | itens do webhook (`scheduled`, `stale`, `invalid`) e confirmação por consulta (`confirmed`, `linked`, `duplicate_payment`, `unidentified`, `refund`, `unchanged`, `not_found`) |
| `payment.reconciliation.imports{format,status}`, `payment.reconciliation.lines{outcome}`, `payment.divergences{type,status}` | conciliação por extrato e fila de divergências (`outcome` inclui `PENDING_REVIEW`; `type` inclui `SELF_RECONCILIATION` — decisões 1450 e 1453) |
| `payment.reconciliation.lines_resumed` | linhas do extrato já gravadas numa tentativa anterior e puladas na retomada do processamento em lotes (decisão 868); crescer com frequência indica falhas no meio do processamento. A nova tentativa pedida na tela (`POST .../statements/{id}/retry`, auditoria `statement_import.retried`) não tem métrica própria: a importação retomada conta de novo em `payment.reconciliation.imports{status}` ao terminar. O cancelamento do processamento (`POST .../statements/{id}/cancel`, auditoria `statement_import.cancelled` com o motivo; decisão 912) conta em `payment.reconciliation.imports{status=CANCELLED}` depois do commit; o log técnico "Processamento do extrato cancelado" leva só `importId`, `previousStatus` e `lines` (o motivo fica só na auditoria) |
| `payment.ledger.postings{operation,outcome}` | lançamentos no razão de títulos avulsos (`payment`/`reversal`; `failed` = alarme) |
| `payment.events.consumed{type}`, `payment.jobs.failures{job}` | consumo de eventos e falhas (`pix_sync`, `expiration`, `webhook_receipts`; alarme `payment-jobs-failures`, §6.7) |
| `integration.calls{provider=pix_bacen|pix_sandbox,operation,outcome}` | chamadas à API Pix (`oauth_token`, `create_cob`, `create_cobv`, `cancel_charge`, `find_pix`, `configure_webhook`) |
| `integration.calls{provider=bedrock,operation=converse,outcome}`, `integration.calls.duration{provider=bedrock,operation=converse}` | chamadas do assistente ao Amazon Bedrock (`ok`, `timeout`, `transient`, `rejected`) |
| `negotiation.payments{outcome}`, `negotiation.payment.reversals{outcome}` | baixas (APPLIED, PARTIAL = excedente, UNAPPLIED = acordo encerrado, DUPLICATE, IGNORED) e estornos (REVERSED, UNKNOWN, DUPLICATE); UNAPPLIED/PARTIAL contínuos = realocação pendente no payment |
| `negotiation.ledger.postings{operation,outcome}` | lançamentos no razão do título (PAYMENT inclui a quitação do título; REVERSAL); `FAILED` = job em DEAD (alarme) |
| `negotiation.anonymized_records` | registros neutralizados na anonimização LGPD do devedor |
| `negotiation.jobs.failures{job}` | falhas dos agendamentos do módulo (alarme `negotiation-jobs-failures`, §6.7) |
| `debt.external_ids.anonymized{kind,origin}` | identificadores trocados por `anon:` + HMAC na anonimização (decisão 1476): `kind` (`title`, `contract`), `origin` (`erasure` na anonimização, `backfill` no job `debt.external-id-anonymization`); contada depois do commit, sem credor nem assessoria. Auditoria: `debtor.anonymized` com `titleIdsAnonymized` e `contractIdsAnonymized`; `debtor.external_ids_anonymized` no preenchimento (só quantidades). Jobs de uso único `debt.external-id-anonymization` e `ingestion.row-title-key-backfill` registram em log técnico só as quantidades por lote; se um deles for para `DEAD` (alarme genérico de jobs), as linhas antigas ficam fora da detecção até ser reenfileirado (decisão 1617) |
| `debt.creditor_reported.queries{tab,situation,outcome}` | consultas da aba "Pela carga do credor" (H07 2b): `tab=imports`, `situation` (`SETTLED_BY_IMPORT`, `REPORTED_PAID`, `REPORTED_CANCELLED`, `ALL`), `outcome` (`ok`, `empty`) |
| `debt.collateral.registered{type,source}`, `debt.collateral.transitions{type,to}`, `debt.collateral.appraisals{source}` | garantias cadastradas, mudanças de situação e avaliações |
| `debt.obligation_parties.registered{role,source}` | coobrigados incluídos |
| `debt.title_amount.adjustments{outcome,mode}` | correções de valor: `requested`, `applied`, `rejected`, `cancelled` por `WITHIN_LIMIT`/`DUAL_CONTROL` |
| `debt.title_amount.cumulative_limit` | reduções que caberiam sozinhas no limite, mas foram para aprovação pelo limite acumulado do título (janela `app.debt.amount-adjustment.cumulative-window`); crescimento contínuo indica fracionamento de reduções ou limite baixo para a operação |
| `debt.title_amount.threshold_proposals_expired` | propostas de aumento do limite descartadas por vencer sem confirmação (`proposal-validity`, padrão 15 dias) |
| `debt.title_amount.divergences{outcome}` | divergências com a carga: `detected`, `seen_again`, `KEPT_MANUAL`, `ACCEPTED_CREDITOR`, `RESOLVED_BY_CREDITOR` |
| `debt.prescription.interruptions{type,origin}` | interrupções de prescrição registradas |
| `debt.insolvency.changes{action,kind}` | processos de insolvência `registered`/`converted`/`ended` por tipo (sem devedor) |
| `debt.company_verification.recorded{kind,result,origin}` | verificações de empresa registradas por tipo, resultado e origem (`MANUAL`/`AUTOMATIC`; sem devedor) |
| `debt.company_registry.check{outcome}` | consultas sob demanda à base do CNPJ na ficha: `found`, `already_verified`, `not_found`, `limited` (limite por pessoa ou assessoria) |
| `debt.company_registry_alert{action,kind}` | alertas da Receita abertos (`action=opened`) e encerrados por motivo (`closed_dismissed`, `closed_insolvency_registered`, `closed_no_active_titles`, `closed_situation_changed`, `closed_month_discarded`), por tipo |
| `debt.company_qualification.state_changed{trigger,to}` | mudanças do estado guardado da qualificação PJ por gatilho (`MANUAL_VERIFICATION`, `AUTOMATIC_VERIFICATION`, `INSOLVENCY_CHANGED`, `REGISTRY_RECONCILIATION`) e resumo novo (`ALERT`, `VERIFIED`, `PARTIAL`, `NOT_VERIFIED`; sem devedor); `REGISTRY_RECONCILIATION` alto fora da troca de mês indica gatilho que não está recalculando na origem |
| `debt.company_registry.requalification{outcome}` | execuções do job da carteira pela base do CNPJ: `completed` (marca d'água avançou) ou `stopped` (base legal retirada ou base trocada de mês no meio) |
| `debt.prescription.recalculated{trigger}` | linhas de prescrição criadas/alteradas/removidas por recálculo (`IMPORT`, `CLASSIFICATION`, `INTERRUPTION`, `RULE_CHANGE`, `RECONCILIATION`); `RECONCILIATION` contínuo indica recálculo que não está acontecendo na origem |
| `debt.prescription.alerts{claim,instrumentType}` | alertas de prescrição próxima emitidos |
| `debt.prescription.scan.duration{phase}` | duração da varredura diária por fase (`reconcile`, `alert`) |
| `debt.jobs.failures{job}` | falhas dos agendamentos do módulo debt (alarme `debt-jobs-failures`, §6.7): `prescription_daily`, `debt.amount_threshold_proposal_expiry`, `debt.contact_novelty_sweep`, `debt.document_root_backfill` (raiz do CNPJ de cadastros anteriores; log INFO com a quantidade preenchida por assessoria), `debt.company_registry_daily`, `debt.company_registry_alert_sweep`, `debt.company_registry_alert_note_retention`, `debt.company_qualification_reconcile` (conferência diária do estado guardado da qualificação) |
| `debt.contacts.received{kind}` | contatos recebidos em carga: `new` (contato novo para devedor já existente, abre a janela de novidade), `resent` (reenvio de contato que o devedor já tinha) |
| `debt.contacts.usage_ignored{reason}` | uso de contato descartado pelo consumidor `debt.contact-usage`: `contact_mismatch` (o contato do evento não é do devedor do evento — investigar o produtor), `contact_not_found` (contato removido, ex.: anonimização) |
| `debt.contacts.novelty_sweep{outcome}` | varredura diária da novidade vencida (`app.debt.contact-novelty.sweep-cron`, 03:40): `published` (devedores com a novidade republicada), `failed` (assessorias com falha) |
| `legal.matters.referred{origin}`, `legal.matters.transitions{from,to}` | indicações e ciclo dos casos jurídicos |
| `legal.eligibility.evaluations{outcome}`, `legal.eligibility.reasons{reason}` | avaliações de elegibilidade (`eligible`, `ineligible`, `already_open`, `cooldown`, `case_status`, `no_rule`) e motivos |
| `legal.viability.assessments{viable,economicallyViable}`, `legal.authorizations{decision}` | triagem e decisões do credor |
| `legal.measures.transitions{type,to}`, `legal.lawsuits.filed{route}`, `legal.movements{type,source}` | medidas, ajuizamentos e andamentos |
| `legal.deadlines.created{kind,mode}`, `legal.deadlines.alerts{level}`, `legal.deadlines.met{onTime}`, `legal.deadlines.rescheduled{trigger}` | prazos |
| `legal.deadlines.missed{kind}` | prazos perdidos (alarme) |
| `legal.hearings{status}`, `legal.expenses.recorded{type,advancedBy,overBudget}`, `legal.expenses.blocked{reason}` | audiências e custas (bloqueios: `advancer_not_allowed`, `no_authorization`, `budget_exceeded`) |
| `legal.collection.holds{operation,outcome}` | retenção LEGAL no collection (`placed`, `already_legal`, `released`, `case_closed`, `not_legal`) |
| `legal.prescription.interruptions{type,outcome}` | interrupções enviadas ao debt (`registered`/`duplicate`) |
| `legal.providers.manual_requests{port,operation}`, `legal.providers.captured{provider}` | pedidos de operação automática com adaptador manual; andamentos capturados |
| `legal.access.law_firm_denied{resource}` | acessos negados a membros de escritório fora dos casos atribuídos |
| `legal.events.consumed{type}`, `legal.scan.duration{phase}`, `legal.jobs.failures{job}` | consumo de eventos (inclui `cadence_exhausted` e `cadence_exhausted_ignored` — régua de outra finalidade), duração da varredura diária e falhas (alarme `legal-jobs-failures`, §6.7) |
| `assistant.turns{mode,outcome}`, `assistant.turn.duration{mode,outcome}` (p50/p95/p99) | turnos por resultado (`REPLIED`, `DRAFTED`, `HANDED_OFF`, `APPROVAL_REQUESTED`, `SEND_BLOCKED`, `GUARDRAIL_BLOCKED`, `SKIPPED`, `FAILED`) e latência total do turno |
| `assistant.model.calls{provider,outcome}`, `assistant.model.latency{provider}` (p50/p95/p99) | chamadas ao modelo (`ok`, `MODEL_TIMEOUT`, `MODEL_UNAVAILABLE`, `MODEL_REJECTED`) — alarme em taxa de falha |
| `assistant.tokens{provider,direction}`, `assistant.cost{provider,currency}` | consumo de tokens (`input` sem cache, `output`, `cache_read`, `cache_write`) e custo estimado do modelo (base do custo por acordo) |
| `assistant.model.routing{tier,reason}` | nível de modelo escolhido para cada chamada (`STANDARD`/`ADVANCED`) e motivo (`POLICY` = política `ADVANCED_ONLY`, `INTENT` = negociar/aceitar/pagar, `STAGE` = etapa com ofertas/proposta/parcelas, `DEFAULT`); participação do avançado = `ADVANCED` ÷ total |
| `assistant.bedrock.calls{model,tier,outcome,error}`, `assistant.bedrock.latency{model,tier}` (p50/p95/p99) | chamadas ao Amazon Bedrock por modelo/perfil e nível: `outcome` = `ok`, `MODEL_TIMEOUT`, `MODEL_UNAVAILABLE`, `MODEL_REJECTED`; `error` = código da AWS (`ThrottlingException`, `ValidationException`, `AccessDeniedException`…), motivo de parada recusado (`model_context_window_exceeded`, `malformed_tool_use`…) ou `none`; latência total (inclusive a retentativa). Alarmes: `MODEL_REJECTED` > 0 (configuração/acesso ao modelo) e taxa de `MODEL_UNAVAILABLE`/`MODEL_TIMEOUT` |
| `assistant.bedrock.retries{model,reason}` | retentativa única (limite de taxa/5xx); crescente = cota insuficiente (Service Quotas) |
| `assistant.bedrock.tokens{model,tier,type}`, `assistant.bedrock.cost{model,tier,currency}` | tokens por modelo (`input`, `output`, `cache_read`, `cache_write`) e custo pela tabela configurada; acerto do cache = `cache_read` ÷ (`input` + `cache_read` + `cache_write`) |
| `assistant.bedrock.stop_reasons{model,reason}`, `assistant.bedrock.long_context{model}` | motivo de parada das respostas (`END_TURN`, `TOOL_USE`, `MAX_TOKENS`, `CONTENT_FILTERED`) e chamadas cobradas pela faixa de contexto longo (prompt acima do limiar configurado — Haiku 5.5: 100 mil tokens) |
| `assistant.tool.calls{tool,outcome}` | ferramentas pedidas pelo modelo (`OK`, `REJECTED` = validação do servidor recusou, `ERROR` = módulo dono recusou); `REJECTED` crescente = prompt/modelo tentando sair dos limites |
| `assistant.handoffs{reason,source}`, `assistant.guardrails{code}` | transferências por motivo e origem; guardrails acionados por código |
| `assistant.drafts{mode}`, `assistant.identity.checks{outcome}`, `debt.identity_checks{outcome}` | rascunhos gerados; confirmações de identidade (`MATCHED`, `NOT_MATCHED`, `UNAVAILABLE`) |
| `assistant.turns.scheduled{outcome}`, `assistant.turns.recovered` | agendamento dos turnos (`enqueued`, `deferred` fora do horário, `not_applicable`, `no_new_messages`, `skipped_conversation`, `turn_in_progress` — outro turno da conversa em andamento, job encerrado com retomada adiada —, `follow_up` — turno seguinte agendado pelas mensagens que chegaram durante o turno) e turnos interrompidos recuperados (alarme se contínuo) |
| `assistant.policy.transitions{status}`, `assistant.reviews{verdict}` | ciclo das políticas e avaliações humanas (`OUT_OF_POLICY` deve ser zero para avançar de fase) |
| `assistant.retention.purged`, `assistant.events.consumed{type}`, `assistant.jobs.failures{job}` | descarte do conteúdo da trilha, consumo de eventos e falhas dos agendamentos (alarme `assistant-jobs-failures`, §6.7) |
| `assistant.pix.issued{mode,reused}`, `assistant.pix.denied{reason}`, `assistant.pix.suggested{mode}` | Pix na conversa: gerados (instrução nova ou reutilizada), recusados por critério e sugeridos ao operador |
| `assistant.pix.deliveries{outcome,code}`, `assistant.pix.delivery.latency` (p50/p95/p99) | entrega do código (`DELIVERED`, `NOT_DELIVERED`, `CANCELLED`) e tempo pedido → entrega (registro no PSP); `NOT_DELIVERED` com `INVALID_PIX_CODE`/`STATIC_PIX_CODE`/`AMOUNT_MISMATCH` = alarme (PSP devolvendo código fora do padrão) |
| `assistant.pix.paid{within_24h}` | Pix do assistente pagos, dentro ou fora de 24 h do pedido (conversão: ÷ `assistant.pix.issued`) |
| `helpdesk.turns{provider,outcome}`, `helpdesk.turn.duration{outcome}` (p50/p95/p99) | perguntas ao chat de suporte por resultado (`ANSWERED`, `UNANSWERED`, `OUT_OF_SCOPE`, `FAILED`) e latência total (alarme sugerido: p95 > 20 s) |
| `helpdesk.model.calls{provider,outcome}`, `helpdesk.model.latency{provider}` | chamadas ao modelo do chat (`ok`, `MODEL_TIMEOUT`, `MODEL_UNAVAILABLE`, `MODEL_REJECTED`) — alarme em taxa de falha |
| `helpdesk.tokens{provider,direction}`, `helpdesk.cost{provider,currency}` | consumo e custo estimado do chat (direção `input`, `output`, `cache_read`, `cache_write`) |
| `helpdesk.bedrock.calls{model,tier,outcome,error}`, `helpdesk.bedrock.latency`, `helpdesk.bedrock.retries`, `helpdesk.bedrock.tokens`, `helpdesk.bedrock.cost`, `helpdesk.bedrock.stop_reasons`, `helpdesk.bedrock.long_context` | mesmas métricas do cliente Bedrock do kernel com o prefixo do chat (ver `assistant.bedrock.*`) |
| `helpdesk.tool.calls{tool,outcome}` | ferramentas pedidas pelo modelo (`OK`, `REJECTED` = argumento inválido, `DENIED` = sem permissão/escopo, `NOT_FOUND`, `ERROR`); `DENIED` crescente = modelo tentando sair do que foi oferecido |
| `helpdesk.limits.reached{limit}`, `helpdesk.unavailable` | perguntas recusadas por limite (`helpdesk.limit_rate`, `_daily`, `_conversation`) e por chat desligado |
| `helpdesk.questions{topic,outcome}`, `helpdesk.questions.unanswered{screen}` | negócio: perguntas por tema e resultado; perguntas sem resposta por tela (onde o manual ou a tela precisam melhorar) |
| `helpdesk.feedback{rating,screen}` | negócio: avaliações 👍/👎 por tela (satisfação = `UP` ÷ total) |
| `helpdesk.tickets{outcome}`, `helpdesk.tickets.opened{screen}` | chamados (`DRAFTED`, `OPENED`, `DUPLICATE`, `CANCELLED`, `FAILED`, `UNAVAILABLE`, `BLOCKED_PUBLIC_REPOSITORY`) e abertos por tela |
| `integration.calls{provider=github,operation,outcome}`, `integration.calls.duration{provider=github,operation}` | chamadas ao GitHub (`create_issue`, `find_issue`, `get_repository`; `ok`, `transient`, `rejected`, `timeout`) — alarme em `rejected` (token) |
| `helpdesk.retention.purged`, `helpdesk.jobs.failures{job}` | descarte do conteúdo das conversas e falhas da retenção (alarme `helpdesk-jobs-failures`, §6.7) |
| `settlement.receipts{kind,outcome}`, `settlement.ratings{kind,outcome}` | recebimentos registrados (`recorded`, `duplicate`) e apuração (`rated`, `pending_no_rules`, `pending_no_contract`, `pending_original_pending`); `pending_*` contínuo = contrato sem regras publicadas |
| `settlement.events.ignored{type,reason}` | eventos sem efeito (ex.: `agreement_payment_recorded`/`unapplied`, `legal_expense`/`reimbursed_after_statement` — possível reembolso em duplicidade, investigar) |
| `settlement.expenses{kind,effect}` | custas do jurídico materializadas (`CHARGE`/`CANCELLATION` × `DEDUCT`/`INFORMATIVE`) |
| `settlement.statements.transitions{status}`, `settlement.statement.calculate.duration`, `settlement.statement.receipts` | ciclo dos demonstrativos, duração e volume do cálculo |
| `settlement.movement.availability{basis}` | recebimentos que passaram a sair no arquivo de baixas do credor (`basis=NOT_REQUIRED\|RECONCILED\|CREDITOR_RECEIVED\|REVERSAL`); `RECONCILED` parado com conciliação acontecendo indica falha no consumo de `PaymentReconciled` |
| `settlement.movement.lines{outcome}` | linhas por título gravadas fora do esperado: `mismatch` (distribuição do acordo por título não soma o valor aplicado) e `components_unknown` (avulso sem a decomposição); `mismatch` diferente de zero pede atenção (alarme sugerido, decisão 1728) |
| `settlement.movement.unavailable{reason}` | recebimentos que não podem sair no arquivo de baixas: `no_payment` = carteira exige conciliação e o pagamento não é conhecido no payment (com WARN técnico só com `receiptId` e `creditorId`); diferente de zero pede correção manual (decisão 1726) |
| `settlement.position.duration{cache}`, `settlement.position.requests{cache}` | posição do repasse em tempo real (simulação do demonstrativo): tempo e leituras, `cache` = `hit` ou `miss` (cache de 60 s por credor com marca de alterações) |
| `settlement.adjustments{status}`, `settlement.exports{format}`, `settlement.transfers{direction,outcome}`, `settlement.rules.published` | ajustes (aplicados, pendentes de segunda aprovação, recusados), exportações, repasses (`registered`/`cancelled`) e publicações de regras |
| `communication.messages{channel,direction,sender,status}` | mudanças de status de mensagens (inclui `QUEUED` e `RECEIVED`) |
| `communication.messages.blocked{channel,sender,stage,reason}` | envios negados pelo porteiro, por motivo (`precheck`/`send`) |
| `communication.send.attempts{channel,provider,outcome}` | tentativas do job: `accepted`, `rejected`, `transient`, `blocked`, `account_unavailable`, `whatsapp_window_closed`. Recusa do destinatário pelo SMTP (5xx) é `rejected` com o código `SMTP_RECIPIENT_REJECTED` na mensagem (WARN técnico `recipient_rejected`, sem o endereço); a falha transitória do SMTP e do WhatsApp não leva a resposta do provedor; alarmes `messaging-provider-rejected` e `messaging-provider-transient` (§6.4) |
| `communication.send.latency{channel}`, `communication.delivery.latency{channel}` (p50/p95/p99) | enfileiramento → aceite; aceite → entrega |
| `communication.inbox.first_response{channel,responder}` (p50/p95/p99) | SLA de primeira resposta (operador ou assistente) |
| `communication.inbox.first_response.sla{channel,responder,outcome}` | primeiras respostas pela meta da assessoria: `OK`, `WARNING`, `BREACHED` (taxa de cumprimento do SLA) |
| `communication.inbox.sla.breaches{channel,owner}` | conversas que estouraram o limite sem resposta (varredura de 1 min, contagem única por espera; alarme `inbox-sla-breaches`) |
| `communication.realtime.subscribers` (gauge por instância), `communication.realtime.streams{outcome}` | conexões SSE abertas e ciclo (`opened`, `rejected_limit`, `expired`, `revoked`, `timeout`, `client_gone`, `completed`, `shutdown`) |
| `communication.realtime.signals{kind,outcome}`, `communication.realtime.listener.failures`, `communication.realtime.listener.malformed` | avisos repassados (`conversation`/`resync`; `delivered`/`no_subscriber`), falhas da escuta LISTEN/NOTIFY (alarme `inbox-realtime-listener`) e avisos inválidos |
| `communication.webhook.requests{provider,outcome}` | `ACCEPTED`, `DUPLICATE`, `UNKNOWN_ROUTE`, `INVALID_SIGNATURE` (alarme), `MALFORMED`, `TOO_LARGE`, `RATE_LIMITED`, `VERIFIED`, `VERIFY_REJECTED` |
| `communication.webhook.events{provider,type,outcome}` | mensagens/status do webhook: `applied`, `duplicate`, `stale` (replay), `unknown_message`, `ignored` |
| `communication.opt_out{channel}` | descadastros por palavra-chave |
| `communication.conversations.started{channel,initiator}` | conversas novas por canal e por quem iniciou (contato ativo × receptivo × automático) |
| `communication.handoffs{kind,from,to}` | mudanças de dono das conversas |
| `communication.interactions{direction,outcome}` | interações registradas no caso (`recorded`, `duplicate`, `skipped_*`) |
| `communication.drafts{mode,outcome}` | rascunhos do assistente: `proposed`, `sent`, `edited`, `discarded` |
| `communication.retention.purged`, `communication.events.consumed{type}`, `communication.jobs.failures{job}` | descarte de conteúdo, consumo de eventos e falhas (alarme `communication-jobs-failures`, §6.7; inclui `communication.send` com tentativas esgotadas) |
| `campaign.enrollments{outcome}` | inscrições: `enrolled`, `holdout`, `suppressed_concurrency`, `preempted`, `skipped_blocked`, `already_enrolled` |
| `campaign.enrollments.ended{reason}` | encerramentos por motivo (`cadence_exhausted`, `replied`, `left_segment`, `preempted`…) |
| `campaign.steps{action,channel,outcome}`, `campaign.step.duration{action}` (p50/p95/p99) | etapas executadas, puladas, com falha e adiadas; latência da execução |
| `campaign.steps.skipped{reason}`, `campaign.steps.failed{code}` | motivos de etapa pulada e códigos de falha (crescimento de `failed` = régua mal configurada) |
| `campaign.pauses{scope,reason}`, `campaign.resumes{trigger}` | pausas automáticas/manuais e retomadas |
| `campaign.replies{transition}`, `campaign.attributions{kind}`, `campaign.cadence.exhausted{purpose}` | respostas (RB07), resultados atribuídos e réguas esgotadas |
| `campaign.audience.refreshes{trigger,outcome}`, `campaign.segment.evaluation{operation}` (p50/p95/p99) | atualização do read model e tempo de avaliação de segmentos |
| `campaign.experiment.assignments{arm}` | atribuições de braço (controle × variante) |
| `campaign.events.consumed{type}`, `campaign.jobs.failures{job}` | consumo de eventos (inclui `contact_novelty`, do debt, e `case_creditor_hold`, da marca do credor no caso — Portal 3, decisão 1957) e falhas de agendamentos/etapas (alarme `campaign-jobs-failures`, §6.7) |
| `telephony.calls{direction,origin,result}` | chamadas encerradas que chegaram ao provedor, por resultado (base do ASR: atendidas ÷ discadas) |
| `telephony.dial.requests{origin,outcome}` | pedidos de discagem: `accepted`, `rejected`, `transient`, `blocked`, `exhausted` |
| `telephony.calls.blocked{origin,stage,reason}` | negações do porteiro por motivo (`precheck`/`dial`) |
| `telephony.dialer.live{mode,outcome}` | atendidas por pessoa no discador: `connected` × `abandoned` — **taxa de abandono** = (abandoned + bridge_failed) ÷ (connected + abandoned) (alarme acima de 3%); `bridge_failed` = conexão decidida que o provedor não fez depois do commit — já contada em `connected`, entra no numerador como abandono |
| `telephony.dialer.ticks{mode,reason}`, `telephony.dialer.placed{mode}` | ciclos do discador pelo motivo do ritmo (`progressive`, `warming_up`, `predictive`, `abandon_near_limit`, `abandon_limit`, `no_agents`, `lines_busy`, `outside_window`) e chamadas colocadas |
| `telephony.dialer.entries{outcome}` | itens da lista: `loaded`, `deferred`, `retry`, `completed`, `exhausted`, `excluded_<motivo>` (inclui `excluded_restricted_queue`), `no_account`, `restricted_queue_skipped` (carga não feita porque a fila passou a ser restrita; decisão 2075) |
| `telephony.call.ring_time{origin}`, `telephony.call.talk_time{origin}`, `telephony.call.wrap_up_time{origin}`, `telephony.call.distribution_time{origin}` (p50/p95/p99) | tempos de toque, conversação, pós-atendimento e do atendimento à conexão com o operador |
| `telephony.calls.short{origin}` | atendidas e encerradas pelo sistema em até 3 s (chamadas curtas, acompanhamento da Anatel) |
| `telephony.presence.transitions{to,reason}` | mudanças de presença por estado e motivo de pausa |
| `telephony.tabulations{mode}`, `telephony.interactions{outcome}` | tabulações (`operator`, `automatic`, `deadline`) e registros no caso (`recorded`, `duplicate`, `skipped_*`) |
| `telephony.recordings{outcome}`, `telephony.recording.access{purpose}` | gravações (`stored`, `failed`, `too_large`, `purged_retention`, `purged_anonymization`) e acessos por finalidade |
| `telephony.webhook.requests{provider,outcome}`, `telephony.webhook.events{provider,type,outcome}` | webhooks (`ACCEPTED`, `DUPLICATE`, `UNKNOWN_ROUTE`, `INVALID_SIGNATURE` — alarme —, `MALFORMED`, `TOO_LARGE`, `RATE_LIMITED`) e eventos (`applied`, `duplicate`, `stale`, `unknown_call`, `ignored`) |
| `telephony.reconciliation{kind}`, `telephony.events.consumed{type}`, `telephony.jobs.failures{job}` | conciliação (`agent_timeout`, `stale_call`), consumo de eventos e falhas de jobs/agendamentos (alarme `telephony-jobs-failures`, §6.7) |
| `telephony.provider.calls{provider,origin,result}`, `telephony.provider.talk_time{provider}` (p50/p95/p99) | multiprovedor: chamadas encerradas e conversação **por plataforma** (ASR por provedor = atendidas ÷ discadas); série separada para não mudar as dimensões de `telephony.calls` |
| `telephony.provider.dial{provider,origin,outcome}` | pedidos à plataforma: `accepted`, `rejected`, `transient` (ambíguo), `transient_not_processed` (não criou a chamada), `error` (falha inesperada do adaptador: o lote do discador fica recusado com `PROVIDER_ERROR`; no clique para ligar, nova tentativa) |
| `telephony.provider.fallbacks{from,to,origin}` | discagens desviadas para a conta de contingência (alarme sugerido: qualquer valor sustentado por 15 min = plataforma principal fora do ar) |
| `telephony.provider.commands{provider,operation,outcome}` | comandos à chamada em andamento, executados pelos jobs duráveis `telephony.bridge`/`telephony.hangup` (gravados na transação que decide o estado local e executados logo após o commit; `operation` = `bridge`, `hangup`; tags inalteradas, decisão 905): `success`, `rejected` (encerramento: a chamada já terminou no provedor — job concluído; conexão: desfeita), `transient` (encerramento: nova tentativa do job; conexão: desfeita), `skipped` (sem adaptador, sem ramal ou sem id do provedor ainda) e os novos `stale` (conexão: a chamada já não estava com aquele operador quando o job rodou) e `interrupted` (conexão: a marca `bridge_requested_at` mostra que uma execução anterior já pode ter pedido a conexão; não reenviada) — alarme sugerido em `transient` sustentado; qualquer `interrupted` dispara o alarme `telephony-bridge-interrupted` (soma de todos os provedores em 5 min, §6.1). Falha ao desfazer uma conexão que o provedor não fez leva o job `telephony.bridge` a `DEAD` (alarme `jobs.dead`) e conta em `telephony.jobs.failures{job=telephony.bridge}`. A latência e o volume dos jobs aparecem em `jobs.duration`/`jobs.executed{type=telephony.bridge|telephony.hangup}` e `jobs.dispatched`. O executor `executor.*{name=telephony_commands}` deixou de existir |
| `integration.calls{provider=alvaria,operation,outcome}`, `integration.calls.duration{provider=alvaria,operation}` | API da Alvaria CX (`oauth_token`, `originate`, `dial_batch`, `bridge`, `hangup`, `fetch_recording`, `delete_recording`; `success`, `rejected`, `transient`, `timeout`, `unreachable`) |
| `integration.calls{provider=twilio|plivo,operation,outcome}`, `integration.calls.duration{provider=twilio|plivo,operation}` | APIs da Twilio e da Plivo (`originate`, `dial`, `bridge`, `hangup`, `fetch_recording`, `fetch_recording_media` (Plivo), `delete_recording`, `verify_credentials`; mesmos resultados) — alarme sugerido em `rejected` sustentado (credencial revogada) |
| `telephony.webhook.instructions{provider,kind,instruction}` | respostas TwiML/Plivo XML: `kind` = `DIAL_DEBTOR`, `CALL_ANSWERED`, `CONNECT_OPERATOR`, `ANNOUNCE`, `ABANDON`, `END`; `instruction` = `DialDebtor`, `Hold`, `ConnectAgent`, `Announce`, `Hangup` |
| `telephony.softphone.tokens{provider,outcome}` | tokens do softphone de navegador (`issued`, `failed`); log técnico com ids, nunca o token |
| `portal.funnel{step}` | funil do portal por sessão: `ACCESS`, `SIMULATION`, `ACCEPTANCE`, `PIX_ISSUED`, `PAYMENT_CONFIRMED` (conversão = etapa ÷ anterior) |
| `portal.access.code_requests{channel,outcome}`, `portal.access.logins{method,outcome}` | pedidos de código (`SENT`, `DECOY` = documento sem cadastro, `NOT_DELIVERED`, `DAILY_CAP` = teto diário de códigos do documento atingido — 429 até a meia-noite, sem desafio, documento com ou sem cadastro, decisões 1083 e 1090; no log de acesso, `dailyCap=true` sem `challengeId`) e verificações (`SUCCESS`, `INVALID`, `KNOWLEDGE_REQUIRED`); alta de `INVALID`/`DECOY` = varredura; alarmes em `SENT`, `DAILY_CAP`, `DECOY`, `NOT_DELIVERED` e `INVALID` (§6.3) |
| `portal.access.locks{key,event}`, `portal.access.rate_limited{route}` | bloqueios progressivos aplicados/recusados por documento ou IP (alarmes `debtor-locks-applied` e `debtor-locks-refused`) e limite por IP (`route` `portal` no acesso e na marca, `refresh` na retomada da sessão — balde próprio) (alarme `debtor-rate-limited`, §6.3); recusa por bloqueio vigente no pedido de código ou na verificação: `key` = `ANY`; na confirmação do representante da empresa, `key` = `REP_DEBTOR`/`REP_IP` (aplicado) ou `REPRESENTATIVE` (recusado) |
| `portal.representative{outcome}` | confirmação de quem negocia pela empresa: `CONFIRMED`, `UNCONFIRMED`, `LOCKED` (alta de `UNCONFIRMED` concentrada = tentativa de adivinhar CPF) |
| `portal.access.links{channel,outcome}`, `portal.sessions{event}` | links emitidos e ciclo das sessões (`OPENED`, `REFRESHED`, `LOGOUT`, `REVOKED`, `EXPIRED`; retomada pelo cookie, decisão 1683: `RESUMED`, `RESUME_NO_COOKIE`, `RESUME_REFUSED`, `REVOKED_REUSE` — o `TOKEN_REUSE_DETECTED` do log de acesso dispara o alarme global `token-reuse` —, `REPLACED`) |
| `portal.debts.unavailable{reason}` | carteira exibida sem condição em "Minhas dívidas", por consulta: `AGREEMENT_ACTIVE`, `NO_POLICY`, `LEGAL_HOLD` (só a retenção jurídica), `NOT_ELIGIBLE` (qualquer outro motivo); mostra quanto do portal está travado no jurídico |
| `portal.offers.refused{reason}`, `portal.agreements.formalized{plan}`, `portal.pix{outcome}` | condições recusadas no servidor (`not_offered`, `guard_*`), acordos (`CASH`/`INSTALLMENTS`) e Pix (`ISSUED`, `REUSED`, `FAILED`) |
| `portal.service_requests{reason,outcome}`, `portal.job.failures{job}` | pedidos à fila humana (`CREATED`, `FORWARDED`, `UNDELIVERED` — alarme `debtor-service-requests-undelivered`, §6.3) e falhas de jobs (`portal.session_expiry`, `portal.retention`; alarme `debtor-job-failures`, §6.3) |
| `portal.retention.purged{kind}` | retenção dos dados de acesso (job `portal.retention`): `CHALLENGE` (desafios vencidos apagados, inclusive fictícios), `THROTTLE` (contadores do bloqueio sem uso apagados), `SESSION_CLIENT_DATA` (sessões encerradas com IP e agente apagados). Prazo e origem de cada categoria (`TENANT` = configurado pela assessoria na tela de Retenção; `SYSTEM_DEFAULT` = `app.portal.retention`) vão no log técnico INFO da execução, por assessoria, não em tag de métrica |
| `compliance.privacy_acknowledgments{channel,outcome}` | aviso de privacidade reconhecido com/sem base legal vigente do credor (`without_legal_basis` exige regularização) |
| `scoring.cases.scored{trigger,model,band}`, `scoring.cases.skipped{reason}` | casos escorados por gatilho, tipo de modelo e faixa; não escorados (`legal`, `closed`, `anonymized`, `error`) |
| `scoring.events.published{reason}` | `CaseScoreChanged` publicados (`first`, `band_change`, `delta`) |
| `scoring.batch.page.duration` (p50/p95/p99), `scoring.batch.page.cases`, `scoring.batch.duration{status}`, `scoring.batch.skipped{reason}` | desempenho da escoragem em lote; lote não iniciado (`legal_basis_missing`, `already_exists`) |
| `scoring.on_demand.duration{outcome}` (p50/p95/p99) | recálculo sob demanda |
| `scoring.training.runs{outcome}`, `scoring.training.duration{outcome}`, `scoring.models.decisions{decision}` | treinos (`challenger`, `failed_validation`, `insufficient_data`, `error`) e promoções/rejeições |
| `scoring.monitoring.psi{scope}`, `scoring.monitoring.alerts{level,kind}` | PSI do score e das features; alertas de deriva (alarme em `level=ALERT`) |
| `scoring.outcomes.resolved`, `scoring.cohorts.measured` | desfechos apurados e safras de recuperado × esperado publicadas |
| `scoring.facts.recorded{kind}`, `scoring.facts.ignored{type,reason}`, `scoring.events.consumed{type}` | fatos gravados; ignorados (`disabled` = sem base legal, `no_portfolio`, `duplicate`, `not_applicable`) |
| `scoring.contact_facts{kind,channel,contact}` | fatos da inteligência de contato gravados (`kind`: `ATTEMPT`, `RESPONSE`, `READ`; canal `PHONE`/`WHATSAPP`/`SMS`/`EMAIL`/`OTHER`; `contact`: `known` ou `none` — evento sem contato identificado) |
| `scoring.contact_facts.ignored{reason}` | eventos sem fato de contato: `no_legal_basis`, `duplicate`, `unknown_source` (interação sem origem ou de versão anterior), `mirrored` (interação de telefonia/comunicação, contada pelo evento próprio, ou do assistente, cuja conversa já entrou como resposta), `contact_mismatch` (contato de outro devedor; também WARN técnico com ids), `agreement_not_tracked` (acordo cujo primeiro evento visto não é a formalização: fica sem desfecho), `not_applicable` |
| `scoring.contact_profile.rebuild{trigger}` | perfis de contato recalculados por devedor (`event`, `retention`) |
| `scoring.contact_rate_base.refresh` (timer) | recálculo diário da base das taxas da inteligência de contato por assessoria (manutenção, processo `scoring.contact_rate_base`; log técnico INFO `Base das taxas da inteligência de contato recalculada` com `rows` e `durationMs`) |
| `scoring.retention.purged{what}`, `scoring.jobs.failures{job}` | retenção (`facts`, `snapshots`, `contact_facts`, `contact_outcomes` — esta última conta desfechos de acordo que ficaram sem identificação; log técnico INFO `Retenção da inteligência de contato executada` com prazo e origem, um por rodada que descartou algo; WARN `Teto de rodadas atingido…` quando a assessoria passa de 500 rodadas); prazo e origem `TENANT`/`SYSTEM_DEFAULT` no log técnico INFO `Retenção de fatos e snapshots do score executada`) e falhas de agendamento/execução interrompida (alarme `scoring-jobs-failures`, §6.7) |
| `analytics.query.duration{report,outcome}` (p50/p95/p99), `analytics.queries.slow{report}` | latência das consultas dos painéis e consultas acima de `app.analytics.slow-query-threshold` (2 s; WARN no log técnico com relatório e agrupamento) |
| `analytics.refresh.duration{dataset,outcome}`, `analytics.refresh.rows{dataset}`, `analytics.refresh.cycle.duration{trigger}`, `analytics.refresh.tenants{trigger,outcome}` | reconstrução dos snapshots dos painéis por conjunto e ciclo agendado (carimbo "dados até") |
| `analytics.refresh.failures{trigger}` | falha ao atualizar os painéis de uma assessoria (alarmes `analytics-refresh-failures` e `analytics-refresh-failures-total`, §6.7) |
| `analytics.exports{report,format}`, `analytics.export.rows{report}` | exportações de relatórios (cada uma também em `DATA_EXPORTED` no log de acesso) |
| (log de acesso) `SENSITIVE_DATA_VIEWED` `resource=analytics_company_qualification` | cada leitura do painel "Alertas da Receita" (e da exportação `company-alerts`), com `report`, período e quantidade de credores e carteiras filtrados — só contagens, nunca CNPJ, devedor ou situação; `report=company_alerts` nas métricas de consulta (indicadores.md §11) |
| `costing.refresh.duration{trigger,outcome}` (p50/p95), `costing.refresh.rows{trigger}` | apuração dos custos por assessoria (`trigger`: `scheduled` = job diário `costing.refresh`, `manual` = reapuração pedida na tela, `rules_upgrade` = job diário que refaz uma vez os 6 meses da tendência depois de uma regra de apuração nova (decisão 1328); `commission_statement` = job `costing.commission_refresh`, que reapura só a comissão variável quando os extratos de um período mudam (evento `CommissionStatementsChanged`, decisão 1363; `rows` conta só linhas de comissão; log técnico INFO `Comissão variável reapurada pelos extratos` com período, linhas e duração); `outcome`: `ok`/`error`); log técnico INFO `Custos da assessoria apurados` com período, linhas e duração (nenhum valor de custo nem de pessoa). Desde a fase 2 (margem-por-carteira.md §13), `rows` inclui as linhas do ajuste pela fatura de canal (base `INVOICE_ADJUSTMENT`) refeitas nos meses tocados; o ajuste refeito ao informar ou excluir fatura não gera métrica própria (fica na auditoria `costing.invoice_*`) |
| `costing.refresh.failures{trigger}` | falha ao apurar os custos de uma assessoria no job diário (alarme `costing-refresh-failures`, §6.7; log técnico ERROR `Falha ao apurar os custos da assessoria` com `tenantId`) |
| `costing.margin.query.duration{outcome}` (p50/p95/p99) | consulta do painel de margem por carteira |
| `costing.margin.trend.duration{outcome}` (p50/p95/p99) | tendência de 6 meses do painel de margem (`GET /costing/margin/trend`, pedido à parte da consulta principal) |
| `costing.exports{format}`, `costing.export.rows` | exportações do relatório de margem (cada uma também em `DATA_EXPORTED` no log de acesso, `resource=costing_margin`, com `basis` = `ESTIMATED` ou `RECONCILED` desde a fase 2) |
| `pendingwork.request.duration{outcome}` (p50/p95/p99), `pendingwork.request.sources` | consulta de "Minhas pendências": `complete` × `partial` (alguma fonte indisponível) e fontes consultadas por requisição (depende das permissões) |
| `pendingwork.source.duration{source,outcome}` (p50/p95/p99) | cada fonte: `ok`, `error`, `timeout` (acima de `app.pending-work.timeout`, também `statement_timeout`), `busy` (executor saturado) — alarme sugerido: `error`+`timeout` > 5% em 15 min |
| `executor.*{name=pending_work}` | fila e ocupação do executor das fontes (bulkhead de 4 threads por instância) |
| `pendingwork.observations{outcome}`, `pendingwork.retention.purged`, `pendingwork.jobs.failures{job}` | observações diárias (`recorded`, `already_recorded`, `failed`), retenção e falhas do agendamento (alarme `pendingwork-jobs-failures`, §6.7) |
| `sandbox.seed.step{step}`, `sandbox.seed.duration{outcome}` | somente no sandbox de demonstração: duração de cada etapa da carga de dados fictícios e da carga inteira (`completed`/`failed`); avisos e falha também em `/actuator/health/readiness` (`sandboxSeed`) e no log técnico (`docs/tecnico/operacao/sandbox.md`) |
| `ui.onboarding.tours{outcome}` | adoção do onboarding (tours concluídos × dispensados); o id do tour fica só no log técnico `ui.onboarding.tour_recorded` |
| `errors.unexpected{type}`, `errors.optimistic_lock`, `errors.data_integrity` | qualidade |

### 5.x Retenção da cobrança após estorno (H07 parte 3)

| Métrica | Tipo | Tags | Uso |
| --- | --- | --- | --- |
| `debt.reversal_hold.operations` | contador | `operation` (place, release, end), `outcome` (placed, skipped_anonymized, released, ended; recusas da liberação: refused_self — quem estornou ou informou, refused_state — já liberada ou encerrada, refused_version — mudou desde a leitura, refused_reason — motivo ausente ou inválido, refused_note — justificativa ausente ou longa, refused_confirmation — sem a confirmação, refused_other) | volume e recusas da liberação |
| `debt.reversal_hold.release_age` | timer | — | idade da retenção ao ser liberada |
| `payment.reversal_hold.placements` | contador | `outcome` (placed, skipped) | estornos de pagamento recebido pelo credor |
| `payment.reversal_hold.requests` | contador | `operation` (list, release), `outcome` (ok, empty) | uso da aba |
| `collection.eligibility.unknown_reason` | contador | — | valor desconhecido de motivo/canal lido no caso (troca de instâncias), registrado pelo `CaseRecorder` |

Pendência vencida: o item `debt.reversal_holds` de "Minhas pendências" conta como vencida a retenção com mais de
`app.debt.reversal-hold.overdue-after` (padrão 5 dias), exportada pelas métricas de envelhecimento do pendingwork
(§3.11); sem alarme novo na AWS (dependeria de aprovação).

### 5.y Base aberta do CNPJ (companyregistry; ADR 0014)

Só números e códigos fechados: nenhuma métrica ou log traz CNPJ, linha do arquivo ou mensagem do banco
([companyregistry.md](desenho/companyregistry.md) §9).

| Métrica | Tipo | Tags | Uso |
| --- | --- | --- | --- |
| `companyregistry.snapshot.age_days` | gauge (por instância) | — | dias desde o mês de referência da base ativa (−1 sem base); alarme `company-registry-stale` pelo máximo |
| `companyregistry.refresh.duration` | timer | `step` (download, staging, load, validation, activation) | duração de cada passo concluído |
| `companyregistry.refresh.failures` | contador | `step` (download, staging, load, validation, activation, `run` = falha fora dos passos, como credencial do loader recusada), `code` (`RefreshFailure` ou o critério da plausibilidade) | falha de passo, republicação na Receita (`staging`/`SOURCE_CHANGED`) e mês recusado (`step=validation`) |
| `companyregistry.download.bytes` | contador | — | bytes baixados da Receita |
| `companyregistry.lookup` | contador | `outcome` (found, not_found) | CNPJs consultados pelo `debt` |
| `companyregistry.source.refused` | contador | `reason` (invalid, host_not_allowed, internal_address) | chamada à Receita recusada pela guarda de saída (`securityAlert`) |
| `companyregistry.operation.requested` | contador | `action` (release, rollback, retry) | pedido da plataforma registrado pela tela "Base do CNPJ" (F2.3a, §7 do desenho) |
| `companyregistry.operation` | contador (alarme `company-registry-operation-error`, §6.6) | `action`, `outcome` (`OperationResult` em minúsculas: released, rolled_back, retry_armed, stale, expired, not_latest, table_reused, in_progress, no_previous, limit_exceeded; `error` = falha do banco, pedido continua pendente) | pedido aplicado ou recusado pelo executor do job |
| `identity.company_registry_operation_notices` | contador | `action` | e-mails de aviso do pedido aos outros administradores da plataforma (`PLATFORM_COMPANY_REGISTRY_MANAGE`) |

Logs técnicos (sem CNPJ): `companyregistry.refresh.step` (passo, mês, duração, contagens), `companyregistry.refresh.failed`
(passo, `code`, `SQLState`, classe da exceção, tentativa), `companyregistry.refresh.rejected` (critério, carregadas,
rejeitadas; `securityAlert`), `companyregistry.refresh.activated`, `companyregistry.refresh.source_changed`,
`companyregistry.refresh.staging_lost`, `companyregistry.refresh.run` (resultado de cada execução),
`companyregistry.loader.disabled` e `companyregistry.source.refused`. O `companyregistry.refresh.run` traz o `mode`
(`FULL` na janela da noite, `LIGHT` = só aplica o pedido da plataforma, sem consultar a Receita, fora dela). Pedidos da plataforma:
`companyregistry.operation.requested` (ação, `requestId`, mês; `securityAlert` em liberar e voltar),
`companyregistry.operation.applied` (ação, resultado, `requestId`, mês; `securityAlert` quando liberar ou voltar foi
aplicado), `companyregistry.operation.failed` (ação, `code`, `SQLState`) e, no `identity`,
`companyregistry.operation.unwitnessed` (WARN, `securityAlert`: pedido sem outro administrador para avisar;
SEG-20261207-23).

Auditoria e acesso da tela "Base do CNPJ" (tenant da plataforma): `company_registry.operation_requested` (entidade
`company_registry_operation` = id do pedido; motivo = justificativa; ação, `snapshotId`, mês, situação, versão
esperada, instante da nova verificação do MFA, validade). Log de acesso `PLATFORM_TENANT_DATA_VIEWED`
(`resource=company_registry`) ao abrir a tela; nova verificação do MFA: `MFA_SUCCESS`/`MFA_FAILURE` com
`stepUp=true`, `purpose` e `subject` (ação, mês e id da carga; `reason` = `mfa_not_enabled`, `invalid_code`,
`code_reused` ou `state_changed` — bloqueio ou segredo mudou entre a leitura e a trava) e `LOGIN_BLOCKED` no
bloqueio (sessões revogadas e e-mail `mail.sent{type=security_alert}`). Aviso: evento de integração
`CompanyRegistryOperationRequested` → e-mail `mail.sent{type=security_alert}` aos outros usuários com
`PLATFORM_COMPANY_REGISTRY_MANAGE`. Sem evento de negócio (operação de plataforma, sem dado de assessoria).

## 6. Alarmes com procedimento de resposta

Os alarmes do CloudWatch são criados pelo módulo `observability` do Terraform (`gestor-cobranca-<env>-<alarme>`; lista
completa em [ativacao-aws.md §8.1](operacao/ativacao-aws.md)) e notificam pelo mesmo tópico SNS de todos os alarmes
quando `enable_sns_notifications` está aprovado; sem SNS, ficam no console e no painel. As métricas da aplicação chegam
pelo registro Micrometer → CloudWatch (namespace `GestorCobranca`, dimensões `application`, `env` e as tags da métrica;
contadores com o sufixo `.count`, gauges com `.value`). Métrica com tags próprias (ex.: `provider`, `operation`,
`outcome`) é somada por uma consulta Metrics Insights no próprio alarme, filtrando as tags que interessam.

### 6.1 `telephony-bridge-interrupted` — conexão ao operador interrompida (decisões 906 e 917)

**Condição:** `telephony.provider.commands{operation=bridge,outcome=interrupted}` > 0 em 5 min, somando todos os
provedores (`SUM("telephony.provider.commands.count")` por Metrics Insights, filtrado por `application` e `env`). Sem
ocorrência não há dado e o alarme fica em OK; ele volta a OK sozinho no período seguinte sem ocorrência (a notificação
de ALARM já foi enviada). Aparece também no painel operacional.

**O que significa:** uma execução do job `telephony.bridge` gravou a marca `phone_call.bridge_requested_at` e não chegou
ao desfecho do pedido de conexão ao provedor. A execução seguinte encontra a marca, **não reenvia nem desfaz** —
reenviar derrubaria uma conversa que o provedor talvez já tenha conectado — registra `interrupted` e deixa a chamada
para os eventos do provedor e a conciliação. O sistema não sabe se o devedor foi conectado ao operador. Há duas origens:

* **queda da instância ou perda do lease** durante o pedido: o job volta pelo lease expirado e outra instância (ou a
  mesma, depois de reiniciar) o retoma;
* **exceção inesperada do adaptador** do provedor (nem falha transitória nem recusa, que desfazem a conexão): o job
  falha, o worker agenda nova tentativa e ela encontra a marca.

Se a interrupção acontecer na **última tentativa** do job (`maxAttempts = 3`), não há execução seguinte: o job vai direto
a `DEAD` sem registrar `interrupted` e quem avisa é o alarme `jobs-dead` (`telephony.bridge` em
`shared.processing_job`). O procedimento abaixo vale também para esse caso.

**O que fazer:**

1. **Identifique as chamadas.** No Logs Insights, a consulta salva `gestor-cobranca-<env>/tecnico/conexoes-interrompidas`
   (§4) lista `callId`, `tenantId`, horário e a instância que **retomou** o job e registrou a interrupção (não a que
   caiu). Os logs só têm ids; o id da chamada no provedor (`provider_call_id`) e a conta ficam no registro da chamada.
2. **Confira cada chamada no console do provedor** (Twilio/Plivo, pela conta da chamada), pelo horário:
   * **conectada e encerrada normalmente** → nada a fazer: os webhooks do provedor encerram a chamada no sistema e
     liberam o operador;
   * **ainda em andamento sem o operador** (devedor esperando na linha) → encerre a chamada no console do provedor; o
     webhook de fim encerra a chamada no sistema e libera o operador;
   * **encerrada no provedor, mas aberta no sistema** → os webhooks não chegaram: confira
     `telephony.webhook.requests{outcome}` (`INVALID_SIGNATURE`, `UNKNOWN_ROUTE`) e o alarme de 5xx do ALB. A conciliação
     encerra a chamada parada depois de `app.telephony.stale-call-after` (4 h); até lá o operador segue em chamada e a
     chamada conta no ritmo da campanha.
3. **Descubra a origem.** Procure no log técnico a execução **anterior** do job, antes do horário da interrupção
   (`process = "job:telephony.bridge"`; o log do worker cita o id do job, não o `callId`):
   * aviso do `JobWorker` "falhou na tentativa … nova tentativa" com a mensagem da exceção → falha inesperada do
     provedor ou do adaptador: analise a exceção e `integration.calls{provider,operation=bridge,outcome}`; repetida,
     abra correção no adaptador;
   * nenhum desfecho registrado → a instância caiu ou perdeu o lease: no mesmo horário, confira os alarmes
     `unhealthy-hosts`, `no-healthy-hosts`, `host-memory` e `bootstrap-failures`, o histórico de atividades do Auto
     Scaling Group (substituição, *instance refresh*, agendamento de homologação) e `jobs.recovered`. Ocorrências isoladas
     num *instance refresh* ou numa substituição são esperadas; repetidas sem queda de instância pedem análise do lease
     (`app.jobs.lease`, `jobs.lease_renewed`) e de `jobs.dispatched{outcome}`.
4. **Registre** a ocorrência (chamadas conferidas, resultado e origem) no acompanhamento da operação.

### 6.2 Portal do credor (fatia 8, decisão 1571)

Filtros do log de acesso (namespace `GestorCobranca/Logs`, dimensões só `env` e `eventType`):
`access.creditor_auth_failures` (`$.route = "/api/creditor/v1/*"`: a entrada em `/auth/*` e a nova verificação do MFA nas ações, como aceite e informe; `eventType` `LOGIN_FAILURE`, `MFA_FAILURE`,
`LOGIN_BLOCKED` ou `RATE_LIMITED`; a rota é o padrão do Spring no campo `route`) e `access.creditor_scope_denied`
(`SCOPE_DENIED` com `actorType = "CREDITOR"`). Nenhum alarme tem dimensão de assessoria, credor, pessoa, e-mail ou IP
(RS-93): quem, de onde e qual registro estão no log de acesso. No painel operacional, os sete ficam no widget "Alarmes" e
no gráfico "Portal do credor (alarmes)", montado das próprias consultas dos alarmes (as somas e a condição do Início
visíveis, as métricas de base ocultas; os filtros do log com o período de cada alarme).

| Alarme | Condição | O que fazer |
| --- | --- | --- |
| `creditor-home-sources-unavailable` | Falhas de fonte do Início (`creditor_portal.sources.unavailable`, soma das 5 fontes de `overview` e `awaiting`) acima de metade das aberturas do Início (`creditor_portal.overview.duration.count`, soma de `cache`), com mínimo de 3 aberturas, ou 3+ falhas, em 3 de 3 períodos de 5 min; uma fonte fora por 15 min dispara | Log técnico do `CreditorHomeService` (qual fonte, `TemporarilyUnavailableException`/`DataAccessException`); RDS (CPU, conexões) e o tempo limite das fontes (`app.creditor-portal.source-timeout`, 2 s) |
| `creditor-daily-limit` | `creditor_requests.daily_limit.rejected` (soma dos 7 tetos: `dispute_messages`, `dispute_documents`, `conversation_documents`, `creditor_messages`, `creditor_bytes` e, no Portal 3, `title_suspensions`, `case_suspensions`) ≥ 5 em 1 h | Envio automatizado ou em laço nas mensagens do credor: no log de negócio, `creditor_request.daily_limit` (credor, contestação e `limit`); repetido, falar com o credor pela assessoria e, se for abuso, revogar a pessoa (SEG-20261205-77) |
| `creditor-immediate-suspensions` | `creditor_requests.immediate_actions` (soma de `target=title` e `target=case`) ≥ `creditor_immediate_suspensions_threshold` (padrão 10) em 1 h; limiar fixo até haver histórico (decisão 1945) | Sessão tomada ou uso indevido espalhado entre pessoas e credores (cada pessoa já tem MFA e teto): no log de negócio, `creditor_request.immediate_action_applied` (credor, `target`, `reason`); na central "Pedidos dos credores", tema Suspender; se for indevido, revogar a pessoa pela ficha do credor e retomar com o motivo "Suspenso por engano" (SEG-20261205-68) |
| `creditor-read-rate-limited` | Metrics Insights: `SUM(creditor_portal.reads.rejected.count)` de todas as operações com `reason = 'rate_limited'` (Início, atividade, mensagens, demonstrativos e consulta de títulos — `title_search`, `title_portfolios`, `title_detail`, `debtor_name`; operação nova entra sozinha) > 50 em 5 min (decisão 1925) | Pela métrica (o log registra só a 1ª recusa da janela, decisão 1563): no log de acesso, `RATE_LIMITED` com `scope=creditor_read` mostra a pessoa e a operação; tela em laço (defeito) ou uso automatizado (revogar a pessoa pela ficha do credor). Busca de títulos automatizada é tentativa de enumerar títulos: conferir também os `SCOPE_DENIED` da pessoa |
| `creditor-upload-rate-limited` | Metrics Insights: `SUM(creditor_portal.document_uploads.rejected.count)` de todas as operações (`payment_report`, `payment_title_search`, `dispute_response`, `dispute_message`, `dispute_return_report` — esta sem documento; no Portal 3, `request_open`, `request_message`, `title_suspension`, `case_suspension`; operação nova entra sozinha) > 50 em 5 min (decisão 1925) | No log de acesso, `RATE_LIMITED` com `scope=creditor_upload` mostra a pessoa; tela em laço (defeito) ou envio automatizado (revogar a pessoa pela ficha do credor) |
| `creditor-title-sources-unavailable` | Falhas de fonte da consulta de títulos (`creditor_portal.title_sources.unavailable`, soma das 5 fontes) acima de metade das buscas e fichas (`creditor_portal.title_reads{operation=title_search\|title_detail}`), com mínimo de 3, ou 3+ falhas, em 3 de 3 períodos de 5 min (decisão 1923) | Log técnico do `CreditorTitlesService` ("Fonte da consulta de títulos do portal do credor indisponível", com `source` e a classe do erro); RDS (CPU, conexões) e o tempo limite das fontes (`app.creditor-portal.source-timeout`, 2 s) |
| `creditor-debtor-name-quota` | `creditor_portal.quota.refused{quota=debtor_name}` ≥ 1 em 1 h (decisão 1913) | Alguém esgotou a cota diária de nomes do devedor: no log de acesso, `RATE_LIMITED` com `scope=creditor_quota` mostra a pessoa, e os `SENSITIVE_DATA_VIEWED` (`resource=debtor_name`) do dia, os títulos; listagem de devedores → falar com o credor pela assessoria e, se for abuso, revogar a pessoa |
| `creditor-debtor-name-reads` | `creditor_portal.title_reads{operation=debtor_name}` acima da banda de anomalia (3 desvios, `creditor_debtor_name_anomaly_band`) em 2 de 3 períodos de 15 min | Consulta em massa espalhada entre pessoas (a cota é por pessoa, SEG-20261207-50): no log de acesso, `SENSITIVE_DATA_VIEWED` com `resource=debtor_name` por credor e pessoa — Logs Insights no grupo de acesso: ``filter eventType = 'SENSITIVE_DATA_VIEWED' and `detail.origin` = 'creditor_portal' and `detail.resource` = 'debtor_name' \| stats count(*) as nomes, count_distinct(actorId) as pessoas by tenantId, `detail.creditorId` \| sort nomes desc``; depois, por pessoa do credor em destaque (`by actorId`) |
| `creditor-debtor-timeline-slow` | `creditor_portal.debtor_timeline.slow` acima de 5% das páginas (`…duration.count`), com mínimo de 20 páginas, em 3 de 3 períodos de 5 min (equivale a p95 acima de 3 s; decisão 2016) | Log técnico do `CreditorDebtorAnalysisService` (fonte lenta ou indisponível); `budget_exhausted`; RDS (CPU, conexões, consultas lentas nos índices por devedor) |
| `creditor-debtor-sources-unavailable` | Soma das fontes `debtor_*` de `creditor_portal.sources.unavailable` > 5 em 5 min | WARN "Fonte da ficha do devedor no portal do credor indisponível" (`source`, classe do erro); RDS e o orçamento da linha do tempo |
| `creditor-debtor-analysis-quota` | `creditor_portal.quota.refused{quota=debtor_analysis\|debtor_analysis_creditor}` ≥ 1 em 1 h | Alguém esgotou a cota da ficha: no log de acesso, `RATE_LIMITED` com `operation=debtor_analysis` (`scope=creditor_quota` mostra a pessoa; `creditor_quota_shared`, o credor) e os `SENSITIVE_DATA_VIEWED` (`resource=debtor_analysis`) do dia; listagem de devedores → falar com o credor pela assessoria e, se for abuso, revogar a pessoa |
| `creditor-debtor-analysis-reads` | `creditor_portal.title_reads{operation=debtor_analysis}` acima da banda de anomalia (`creditor_debtor_analysis_anomaly_band`, 3 desvios) em 2 de 3 períodos de 15 min | Raspagem espalhada entre pessoas e credores: Logs Insights no grupo de acesso com `detail.resource` = 'debtor_analysis', por `tenantId`, `detail.creditorId` e `actorId` |
| `creditor-login-failure` | `LOGIN_FAILURE` ≥ 20 em 5 min | Tentativa de adivinhar senhas: `access.creditor_auth_failures` e o log de acesso por IP; o limite por IP já bloqueia; persistente, regra de taxa no WAF (#5, #18) |
| `creditor-login-blocked` | `LOGIN_BLOCKED` ≥ 3 em 15 min (conta o bloqueio e cada nova tentativa de quem está bloqueado; não é o número de pessoas) | Entradas recusadas por bloqueio: confirmar com a assessoria; desbloqueio por "Refazer acesso" na ficha do credor |
| `creditor-mfa-failure` | `MFA_FAILURE` ≥ 5 em 15 min | Senha conhecida e código errado (senha vazada?) ou relógio do celular errado: avisar a pessoa pela assessoria; repetido, "Refazer acesso" |
| `creditor-scope-denied` | `SCOPE_DENIED` do ator `CREDITOR` ≥ 5 em 5 min | Sondagem de ids de outro credor: no log de acesso, a pessoa e os registros pedidos; revogar a pessoa e avisar o credor e o responsável |

As listas de fontes, caches e operações ficam no `alarms_creditor_portal.tf`: fonte ou operação nova do portal pede o
ajuste no alarme na mesma mudança. `RATE_LIMITED` entra no filtro de autenticação só para painel e consulta (sem
alarme; a pressão de leitura e envio é vigiada pela métrica da aplicação). Custo por ambiente (o CloudWatch cobra
US$ 0,10 por métrica dentro de cada alarme, inclusive em metric math, e US$ 0,30 por métrica de filtro e `eventType`):
alarmes ~US$ 2,90/mês (fontes 8 métricas, limite 12, teto diário 5, autenticação 3, escopo 1) e filtros ~US$ 1,50/mês
(até 4 `eventType` + 1), total ~US$ 4,40/mês. Pendência: um contador da aplicação no momento do bloqueio (ex.:
`identity.creditor.lockouts`) para o alarme contar pessoas bloqueadas, e não tentativas recusadas por bloqueio.
No sandbox, a carga registra a etapa no log técnico com `step=creditor_portal` (fase, assessoria, pessoas, ativadas,
ações e `durationMs`) e na métrica `sandbox.seed.step{step}`; nunca e-mail, segredo, código, link, token ou sessão.

### 6.3 Portal do devedor (decisão 1715)

Alarmes em `alarms_debtor_portal.tf` sobre as métricas `portal.*` da aplicação, cada um uma consulta do Metrics Insights
que soma as dimensões técnicas (rota, método, canal, motivo, job, chave e evento do bloqueio) — rota, canal, motivo ou chave nova entra sem ajuste no
alarme. Nenhuma dimensão de assessoria, credor, portal (slug), devedor, documento ou IP (RS-93): quem e de onde estão no
log de acesso (`PORTAL_*`, documento mascarado). Todos com "sem dado não é alarme" e limiar inicial a recalibrar com o
tráfego da homologação. O reuso do token de renovação do portal (`TOKEN_REUSE_DETECTED`) já dispara o alarme global
`token-reuse`; recarregar duas vezes seguidas durante a retomada também dispara (falso positivo aceito no
SEG-20261130-04). O `SCHEMA` de cada consulta lista exatamente as tags da métrica: uma tag a mais ou a menos deixa o
alarme mudo (sem dado = OK). Por isso as tags, e os valores de `outcome`/`event` que o filtro usa (um método por valor em `PortalMetrics`, decisão 1810), ficam fixados em teste dos dois lados (`PortalMetricsTest`,
`PortalRateLimitMetricTest` e `debtor_portal.tftest.hcl`); mudar uma tag ou um desses valores pede mudar o alarme na mesma mudança. Toda dimensão vai entre aspas no `SCHEMA` e no `WHERE`: `method`, `key`, `type` e `operation` são palavras reservadas do Metrics Insights e, sem aspas, o apply falha (guarda para todas as consultas do módulo em `alarms.tftest.hcl`). No painel
operacional, os doze ficam no widget "Alarmes" e no gráfico "Portal do devedor (alarmes)", com a mesma consulta e o
mesmo período de cada alarme.

| Alarme | Condição | O que fazer |
| --- | --- | --- |
| `debtor-rate-limited` | `portal.access.rate_limited` (rotas `portal` e `refresh`) ≥ 50 em 15 min | Log de acesso por IP; tela em laço (defeito do frontend, ex.: retomada repetida) ou uso automatizado; persistente, regra de taxa no WAF (#5, #18) |
| `debtor-login-invalid` | `portal.access.logins{outcome=INVALID}` (código, link ou resposta de conhecimento) ≥ 30 em 15 min | Varredura de códigos: `PORTAL_LOGIN_FAILURE` e `PORTAL_LOCKED` no log de acesso; os bloqueios por documento e por IP já seguram; concentrado num IP, WAF |
| `debtor-code-decoy` | `portal.access.code_requests{outcome=DECOY}` (documento sem cadastro) ≥ 30 em 15 min | Enumeração de documentos (a resposta é igual, mas o volume denuncia): `PORTAL_CODE_REQUESTED` por IP; WAF se persistir |
| `debtor-codes-not-delivered` | `portal.access.code_requests{outcome=NOT_DELIVERED}` ≥ 10 em 15 min | Códigos recusados antes do envio (devedores sem conseguir entrar): template `PORTAL_CODIGO_*` de autenticação ausente, devedor sem contato no canal, canal sem conta ou porteiro — WARN "Código de acesso ao portal não enviado" (`channel`, `reason`) no log técnico — ou fila `portal_code_dispatch` cheia (`executor.*{name=portal_code_dispatch}`, log técnico "Fila de envio de códigos do portal cheia"). Provedor fora do ar não aparece aqui: a recusa do provedor acontece depois, no job do communication (alarmes `messaging-provider-rejected` e `messaging-provider-transient`, §6.4) |
| `debtor-codes-sent` | `portal.access.code_requests{outcome=SENT}` ≥ `debtor_portal_codes_sent_threshold` (padrão 100) em 15 min | Volume de códigos enviados acima do normal (SEG-20261204-35, decisão 1810): disparo de códigos a devedores a partir de uma lista de documentos, espalhado por IPs abaixo do limite por IP — custo de SMS/WhatsApp e devedor incomodado. `PORTAL_CODE_REQUESTED` com `match=true` e `dailyCap=false` no log de acesso (portal, canal, IP); concentrado num portal ou faixa de IPs, WAF. Limiar provisório: recalibrar com o tráfego da homologação e do começo da produção (exponha a variável em `envs/<ambiente>`); campanha que leva muitos devedores ao portal de uma vez também dispara |
| `debtor-code-daily-cap` | `portal.access.code_requests{outcome=DAILY_CAP}` ≥ 20 em 15 min | Insistência em pedir código para documentos que já atingiram o teto diário (decisões 1083 e 1090): `PORTAL_CODE_REQUESTED` com `dailyCap=true` e o WARN "Teto diário de códigos do portal atingido" (portal, canal); WAF se persistir |
| `debtor-locks-applied` | `portal.access.locks{event=APPLIED}` (documento, IP ou representante) ≥ 10 em 15 min | Muitos bloqueios progressivos novos: tentativas contra vários documentos ou de vários IPs. `PORTAL_LOCKED` no log de acesso (chave e prazo); ver junto `debtor-login-invalid` e `debtor-code-decoy` |
| `debtor-locks-refused` | `portal.access.locks{event=REFUSED}` ≥ 30 em 15 min | Insistência contra bloqueio vigente (não conta como `INVALID`). A recusa não gera evento no log de acesso: procure os 429 das rotas de acesso do portal no log técnico de requisições (`http.request`, campos `http.status`, `http.route` e `clientIp`) ou no log de acesso do ALB, e os `PORTAL_LOCKED` que criaram os bloqueios; o bloqueio já segura, o alarme mostra que a tentativa continua — WAF se persistir |
| `debtor-representative-unconfirmed` | `portal.representative{outcome=UNCONFIRMED}` ≥ 10 em 15 min | Tentativa de adivinhar o CPF do representante da empresa: bloqueios `REP_DEBTOR`/`REP_IP` em `portal.access.locks` e `PORTAL_LOCKED` no log de acesso; cada recusa sai no evento de negócio `portal.representative_declared` (`confirmed=false`) |
| `debtor-pix-failed` | `portal.pix{outcome=FAILED}` ≥ 3 em 15 min | Devedor sem conseguir gerar o Pix da parcela: WARN "Pix do portal não gerado" no log técnico, campo `reason` — `payment_instruction.no_pix_account` (cadastrar ou ativar a conta Pix do credor ou da assessoria), `pix_account.provider_unavailable` (provedor não habilitado no ambiente), acordo inativo, título indisponível ou estorno em conferência (conferir o caso). A recusa do **provedor** é assíncrona (`payment.instructions{outcome=failed}`, WARN "Cobrança Pix recusada pelo provedor") e tem o alarme `payment-provider-failed` (§6.4). Avisar a operação para oferecer outro meio |
| `debtor-service-requests-undelivered` | `portal.service_requests{outcome=UNDELIVERED}` ≥ 3 em 1 h | Pedidos de atendimento sem conversa aberta (WARN "Pedido do portal sem conversa aberta", campo `reason`: template `PORTAL_ATENDIMENTO_<CANAL>` ausente, devedor sem contato no canal ou canal sem conta): ficam na lista de pedidos do portal — avisar a operação para tratá-los por lá |
| `debtor-job-failures` | `portal.job.failures` (`portal.session_expiry`, `portal.retention`) ≥ 1 em 15 min | Log técnico do `PortalJobs` (assessoria e causa); falha na retenção atrasa o descarte de IP e agente (LGPD) — tratar no mesmo dia |

Custo por ambiente: o CloudWatch cobra US$ 0,10 por métrica analisada em cada alarme do Metrics Insights; com as
combinações de dimensões atuais (até 3 canais, até 3 métodos — `CHALLENGE` também aparece em `portal.access.logins` —, 2 rotas, 5 motivos, 2 jobs, 6 chaves de bloqueio), ~US$ 3–10/mês, conforme o CloudWatch conte só as séries que o `WHERE` seleciona (~32) ou todas as do `SCHEMA` (~91).

### 6.4 Recusa dos provedores de mensagens e de cobrança (decisão 1716)

Alarmes em `alarms_providers.tf` sobre a recusa que acontece **depois** do enfileiramento, nos jobs do communication
(`SendMessageJob`) e do payment (`InstructionRegistrationJob`) — o que os alarmes do portal (§6.3) não veem. Cada um é
uma consulta do Metrics Insights que soma canal, provedor e tipo (canal ou provedor novo entra sem ajuste); nenhuma
dimensão de assessoria, credor, devedor, contato ou mensagem (RS-93). Limiares nas variáveis
`messaging_provider_rejected_threshold`, `messaging_provider_transient_threshold` e `payment_provider_failed_threshold`
do módulo `observability` (≥ 1; para mudar num ambiente, exponha a variável em `envs/<ambiente>`) — o volume de mensagens da produção pede recalibrar com o tráfego real (uma campanha grande
com muitos números inválidos eleva `rejected` sem o provedor estar com problema). Provedor totalmente fora aparece
antes no `jobs-dead` (jobs `communication.send` ou `payment.instruction_registration` esgotados em ~5 min); o alarme
transitório pega a degradação intermitente. Falhas transitórias do PSP antes de esgotar as tentativas só aparecem no
log técnico (WARN "Falha transitória ao registrar cobrança Pix"), sem métrica. As tags de `communication.send.attempts` e
`payment.instructions` ficam fixadas em `CommunicationMetricsTest` e `PaymentMetricsTest`, e as consultas em
`providers.tftest.hcl`. No painel operacional, os três ficam no widget "Alarmes" e no gráfico "Recusa dos provedores
(alarmes)", com a mesma consulta de cada alarme.

| Alarme | Condição | O que fazer |
| --- | --- | --- |
| `messaging-provider-rejected` | `communication.send.attempts{outcome=rejected}` (todos os canais e provedores; hoje WhatsApp e e-mail — SMS ainda sem provedor de produção, #12) ≥ 50 em 15 min | WARN "Provedor recusou a mensagem" (`provider`, `errorCode`) no log técnico: um `errorCode` só e muitos destinatários = credencial, conta, remetente ou template do provedor (WhatsApp: corrigir na conta do canal; SMTP, como `SMTP_AUTHENTICATION`: configuração SMTP da plataforma, que afeta todas as assessorias); códigos variados de destinatário (número inválido, `SMTP_RECIPIENT_REJECTED`) = qualidade dos contatos da carga. As mensagens ficam `FAILED` (portal: códigos de acesso e confirmações não chegam) |
| `messaging-provider-transient` | `communication.send.attempts{outcome=transient}` ≥ 20 em cada um de 2 períodos seguidos de 15 min (cada nova tentativa conta) | Provedor instável ou lento: página de status do provedor, `communication.send.latency`; as mensagens seguem em nova tentativa (até 6, ~5 min) e, esgotadas, ficam `FAILED` com o job `DEAD` (`communication.jobs.failures`, alarme `jobs-dead`, que chega antes quando o provedor cai de vez). Persistente: avisar a operação (códigos do portal e réguas atrasados) |
| `payment-provider-failed` | `payment.instructions{outcome=failed}` (todos os tipos; hoje só Pix — boleto e link não chegam ao registro, #12) ≥ 3 em 15 min | Instruções encerradas como `FAILED` no registro: WARN "Cobrança Pix recusada pelo provedor" (`instructionId`, `code`) no log técnico e a auditoria `payment_instruction.failed` (`failureCode`). Pelo `code`: `PIX_ACCOUNT_INACTIVE` (conta Pix inativa ou removida no sistema — sem chamada ao PSP), `PIX_CERTIFICATE_MISSING`/`PIX_CERTIFICATE_INVALID`/`PIX_CREDENTIALS_MISSING` (cadastro da conta Pix), `PIX_ENDPOINT_FORBIDDEN` (endereço do PSP fora da lista permitida), `PIX_UNAVAILABLE` ou HTTP 5xx (PSP fora, depois de 6 tentativas em ~5 min), demais HTTP 4xx (recusa definitiva do PSP na 1ª tentativa: credencial, chave Pix do recebedor, dados do pagador). Devedores sem conseguir pagar: avisar a operação para oferecer outro meio |

Custo por ambiente: US$ 0,10 por métrica analisada; com os canais, provedores e tipos atuais, ~US$ 1–3/mês.

### 6.5 `ingestion-subject-recheck-dead` — reconferência adiada do titular anonimizado que não rodou (SEG-20261202-04)

**Condição:** `jobs.executed{type=ingestion.subject-recheck,outcome=dead}` > 0 em 5 min (`SUM("jobs.executed.count")`
por Metrics Insights, filtrado por `application`, `env`, `type` e `outcome`). Sem job morto no período o valor é 0 ou
não há dado, e o alarme volta a OK sozinho (a notificação de ALARM já foi enviada): o OK não significa resolvido — o
lote continua sem bloqueio até a reconferência rodar (passo 3). Aparece também no painel operacional. O `jobs-dead` dispara junto, mas olha o total de jobs em `DEAD`, que não volta a zero sozinho (os jobs
mortos ficam guardados): com qualquer job morto antigo ele já estaria em alarme e não notificaria de novo.

**O que significa:** a reconferência do titular anonimizado falhou no encerramento de um lote (a corrida do
SEG-20261130-05 junto com uma falha na consulta), o lote foi encerrado como falho sem ela (decisão 1626) e o job
`ingestion.subject-recheck` — que reconfere o lote encerrado e o bloqueia se achar linha de titular com dados eliminados
— esgotou as 8 tentativas (~21 min). Até a reconferência rodar, o lote fica `FAILED` **sem bloqueio**, mas com o
**arquivo retido** (decisão 1791): o download dele, dos lotes do mesmo conteúdo e do PDF de origem (com as páginas e os
títulos lidos) é recusado; o lote pode ser reprocessado (o lote novo nasce retido, recusa a linha no bloco e estende o
bloqueio ao original). Uma varredura rearma a reconferência todo dia e na subida da aplicação (decisão 1790), mas ela só passa depois de corrigida a causa: tratar no mesmo dia.

**Alarme irmão `ingestion-subject-recheck-rearm-error`:** `ingestion.subject.recheck.rearmed{outcome=error}` > 0 em 5 min — a própria varredura falhou (seleção dos lotes de uma assessoria ou rearme de um lote). Sem rearme não nasce job nem job morto, e o alarme acima não dispara de novo. O ERROR "Falha no rearme da reconferência adiada" (ou "Falha ao rearmar a reconferência adiada") no log técnico traz a assessoria, o lote quando houver e o tipo do erro; corrija a causa (normalmente RDS) e confira na execução seguinte (WARN "Reconferência adiada rearmada"). Os passos abaixo valem para os dois alarmes.

**O que fazer:**

1. **Identifique o lote e a causa.** No Logs Insights, no log técnico (`/gestor-cobranca/<env>/technical`), o aviso do
   encerramento de emergência traz a assessoria, o lote e só o tipo do erro; recorte uns 30 min antes do alarme (o job
   morre ~21 min depois do aviso):

   ```
   fields @timestamp, tenantId, batchId, error
   | filter message like /reconferência adiada para job/
   | sort @timestamp desc
   ```

   O ERROR do `JobWorker` "Job … (ingestion.subject-recheck) movido para DEAD …" traz o id do job e a
   exceção da última tentativa, mas não o lote. Com mais de um aviso no período, o lote pendente é o que tem, na
   auditoria, `import_batch.failed` com `subjectRecheck=deferred` **sem** `import_batch.subject_rechecked` depois dele (no
   banco, o lote com `subject_recheck_pending_since` preenchido).
2. **Corrija a causa.** A mesma falha em todas as tentativas é defeito ou indisponibilidade persistente na consulta do
   titular anonimizado (debt) ou nas linhas do lote: RDS (alarmes `rds-*`), `statement_timeout`, erro novo depois de
   uma implantação. "Movido para DEAD: … tentativas interrompidas", sem exceção, é queda da instância durante a execução
   (alarmes `unhealthy-hosts`, `host-memory`, histórico do Auto Scaling Group). Sem a correção, a reconferência morre de
   novo.
3. **Deixe a reconferência rodar.** O job é idempotente (linhas já no registro de bloqueio não entram de novo) e só
   toca lote encerrado. O lote fica marcado como pendente até a reconferência rodar até o fim, e a varredura de
   rearme (`ingestion.subject-recheck-rearm`, decisão 1790) enfileira job novo para ele, com as tentativas de novo,
   uma vez por dia (padrão 04:20) e na subida da aplicação: corrigida a causa com uma implantação, a reconferência
   roda logo depois (WARN "Reconferência adiada rearmada" com assessoria e lote, e métrica
   `ingestion.subject.recheck.rearmed`); corrigida sem implantação (ex.: RDS), na execução do dia seguinte. São até
   200 lotes por assessoria por execução, os mais antigos primeiro. Sem a correção, o job novo morre de novo e o
   alarme volta a disparar. Se a assessoria quiser a carga antes, ela pode reprocessar o lote: o lote novo recusa a
   linha do titular no bloco e estende o bloqueio ao original. Não peça o reprocessamento só para bloquear: ele
   importa as demais linhas.
4. **Confira o resultado** na auditoria do lote: `import_batch.subject_rechecked` com `linesFound` (0 = não havia linha
   do titular, nada mais a fazer) e, se achou, `import_batch.blocked_subject_found` com `detectedBy=deferred_recheck`.
5. **Se achou linha, veja se o arquivo saiu enquanto devia estar bloqueado.** O download é liberado também com o lote em
   andamento: olhe `FILE_DOWNLOADED` no log de acesso desde a criação do lote até o encerramento de emergência (depois
   dele o arquivo fica retido, decisão 1791; antes da V2312, até o bloqueio), com:
   * `resource=import_batch` e `resourceId` = o lote **e** cada lote do mesmo conteúdo que o bloqueio alcançou
     (auditoria `import_batch.blocked_subject_found` desses lotes, no mesmo instante), inclusive o lote de origem de um
     reprocessamento e os reprocessamentos dele;
   * `resource=pdf_import` e `resourceId` = a importação PDF de origem, se o lote veio de PDF.

   Não anote quem é o titular: lote, horários e quem baixou bastam. Houve download: leve ao encarregado, que avalia se é
   incidente com risco ou dano relevante (comunicação à ANPD e ao titular, Res. CD/ANPD 15/2024) e informa o
   controlador (a assessoria ou o credor); peça a quem baixou que apague a cópia local e registre a confirmação.
6. **Registre** a ocorrência (lote, causa, resultado e downloads) no acompanhamento da operação.

### 6.6 Base aberta do CNPJ: `company-registry-stale`, `company-registry-refresh-failed`, `company-registry-month-rejected`, `company-registry-operation-error`

Alarmes do módulo `companyregistry` (ADR 0014; [companyregistry.md](desenho/companyregistry.md) §6 e §9), só com o job
ligado (`company_registry_enabled`). A consulta do `debt` continua respondendo pela base ativa enquanto o alarme durar.

1. **Veja o estado** em `companyregistry.snapshot` (somente leitura pelo `app_runtime`): `status`, `failure_step`,
   `failure_code`, `step_failures` e as contagens em `stats`. No log técnico, `companyregistry.refresh.failed` traz o
   passo, o código e o `SQLState`.
2. **`refresh-failed`** — por código:
   * `SOURCE_UNAVAILABLE`, `FILE_MISSING`: Receita fora do ar ou mês ainda incompleto; o próximo dia retoma. Persistindo,
     confira no navegador se o token do compartilhamento mudou e atualize `company_registry_share_token`.
   * `SOURCE_REFUSED` (com `companyregistry.source.refused`): host fora da lista, redirecionamento ou endereço interno.
     Trate como incidente de segurança (DNS ou rede) antes de qualquer ajuste.
   * `SOURCE_CHANGED`: a Receita republicou arquivos durante o download; o download recomeça sozinho.
   * `ZIP_INVALID`, `ZIP_LIMIT`, `ARCHIVE_MISMATCH`: arquivo corrompido, fora do formato ou adulterado no S3; não libere
     o mês sem entender a causa (R-14).
   * `LOCK_TIMEOUT`: leituras longas da base impediram o esvaziamento da tabela inativa; tenta de novo no dia seguinte.
   * `ACTIVE_TABLE_PROTECTED`: a carga tentou escrever na tabela ativa (volta ao mês anterior durante a carga) — o
     banco recusou; confira quem trocou o mês.
   * `DATABASE_ERROR`, `UNEXPECTED`: veja o `SQLState` e o RDS (alarmes `rds-*`, disco livre).

   Com 3 falhas seguidas no mesmo passo, o mês fica `FAILED` e não é retomado sozinho: "Tentar de novo" na tela "Base
   do CNPJ" da plataforma (F2.3a) o retoma do passo que falhou, na janela seguinte; o próximo mês da Receita é tentado
   normalmente.
3. **`month-rejected`**: a validação de plausibilidade recusou o mês (código do critério em `failure_code`:
   `TOO_FEW_ROWS`, `TOO_MANY_ROWS`, `TOO_MANY_REJECTED`, `ACTIVE_SHARE`, `WITHOUT_NATURE`). A base anterior continua.
   Compare as contagens com o mês ativo antes de qualquer ação; o mês recusado não é repetido automaticamente.
4. **`operation-error`** (≥ 3 em 1 hora): o executor não conseguiu aplicar um pedido da plataforma por erro do banco
   (`companyregistry.operation.failed`, com `code` e `SQLState`). O pedido segue pendente e bloqueia os seguintes, inclusive
   um "voltar" urgente. Confira os grants do loader em `companyregistry.operation_request` (só `update` de `status`,
   `result_code` e `applied_at`), as travas (`SESSION_LOCK`/`BASE_LOCK` presas por uma carga longa) e o RDS. Um pedido
   vencido só é marcado `EXPIRED` pelo executor: com o job desligado, nenhuma ação é oferecida (409
   `company_registry.job_disabled`).
5. **`stale`**: a base tem mais de 50 dias. Normalmente vem depois de um dos dois acima; sem eles, confira se o job está
   ligado e rodando (`companyregistry.refresh.run` diário) e se a credencial do loader foi aceita
   (`companyregistry.loader.disabled` indica fonte ou senha ausente).

### 6.7 `<modulo>-jobs-failures` — falhas dos agendamentos dos módulos (decisões 1926 e 1929)

Alarmes Metrics Insights por métrica de falha de agendamento (`infra/terraform/modules/observability/alarms_jobs.tf`),
período de **1 hora** (nunca 24 h), sem dado não alarma, no widget "Alarmes" do painel operacional:

- **`<métrica>`** (17, ex.: `debt-jobs-failures`): **≥ 1** falha em 1 hora dos jobs que não são frequentes — diários,
  mensais, de hora em hora, na subida e todo job novo ainda não classificado. Com poucas assessorias o job diário
  quebrado falha 1 ou 2 vezes por dia, e um limiar maior nunca dispararia (retenções LGPD, prescrição, jurídico).
- **`<métrica>-total`** (8, só onde há jobs frequentes, ex.: `collection-jobs-failures-total`): **≥ 3** em 1 hora,
  somados todos os jobs. Frequente = roda a cada 15 min ou menos, ou uma vez por item de trabalho (envio de mensagem,
  discagem, etapa de campanha): quebrado, passa de 3 em 1 hora em qualquer assessoria; a falha pontual (banco ou
  provedor fora por um instante) não dispara.

| Métrica (tag) | Jobs frequentes (limiar 3, no `-total`) |
| --- | --- |
| `analytics.refresh.failures` (`trigger`) | `scheduled` (a cada 15 min) |
| `assistant.jobs.failures` (`job`) | `stale_turns` |
| `campaign.jobs.failures` (`job`) | `sweep`, `resume`, `holdout`, `campaign.step`, `campaign.enroll` |
| `collection.jobs.failures` (`job`) | `collection.auto_distribution`, `collection.callback_missed`, `collection.dispute_mail`, `collection.dispute_document_scan` |
| `communication.jobs.failures` (`job`) | `sla_scan`, `communication.send` |
| `incentive.jobs.failures` (`job`) | `incentive.posting_sweep` |
| `payment.jobs.failures` (`job`) | `expiration`, `pix_sync` |
| `telephony.jobs.failures` (`job`) | `dialer_heartbeat`, `agent_timeout`, `stale_calls`, `telephony.dial`, `telephony.bridge`, `telephony.recording_fetch` |
| `costing.refresh.failures` (`trigger`), `creditor_portal`, `creditor_request`, `debt`, `helpdesk`, `legal`, `negotiation`, `pendingwork` e `scoring` `.jobs.failures` (`job`) | nenhum (só o alarme de limiar 1) |

Metrics Insights só aceita `=`, `!=` e `AND` no `WHERE`: o alarme de limiar 1 tira os frequentes por `"job" != '…'`. O
job novo entra sozinho no limiar 1; o job frequente novo esquecido na lista só faz barulho até ser classificado, nunca
silêncio. A métrica de falha nova exige o alarme na mesma mudança: o `JobFailureAlarmContractTest` (backend) compara
os nomes literais `"<modulo>.jobs.failures"` e `"<modulo>.refresh.failures"` do código com o mapa do Terraform, confere
a tag de cada um e que todo job da lista de frequentes ainda existe no código. Cobertas por outro arquivo (lista
explícita no teste): `portal.job.failures` → `debtor-job-failures` (≥ 1 em 15 min, §6.3) e
`companyregistry.refresh.failures` → `company-registry-*` (§6.6).

Custo por ambiente: US$ 0,10 por métrica analisada em cada alarme do Metrics Insights (como no §6.3). São ~64 séries
de job (uma por valor da tag, criada na primeira falha desde a subida da instância); os alarmes de limiar 1 analisam as
não frequentes (~42) e os `-total` todas as das 8 métricas mistas (~38): **até ~US$ 8/mês** se todos os jobs tiverem
falhado; no uso normal, quase nada (série sem falha não existe). Sem serviço novo.

1. **Qual job**: no CloudWatch, a métrica do alarme por `job` (Metrics Insights com `GROUP BY "job"`), e no log técnico
   o ERROR do módulo, com `job` e `tenantId` (nunca dado pessoal).
2. **Uma assessoria ou todas**: falha em todas = defeito ou dependência fora (banco, provedor, S3) — ver o erro no log
   técnico e o `jobs-dead`, se o job for durável; falha em uma só = dado daquela assessoria (registro inconsistente,
   configuração ausente).
3. O agendamento roda de novo no horário seguinte; corrigida a causa, o alarme volta a OK sozinho. Persistindo sem causa
   clara, abrir incidente com o job, as assessorias e o primeiro horário da falha.

### Termo do acordo por credor e link de leitura (09/12/2026)

Auditoria: `agreement_term_template.created`, `.version_created`, `.updated`, `.discarded`, `.published` (nota da revisão,
SHA-256 revisado), `.superseded`,
`.retired` — só com o SHA-256 do texto, nunca o texto; `negotiation.term_link_issued` (proposta, origem, modelo,
resumo do termo, SHA-256 do PDF, validade — nunca o token nem a URL) e `negotiation.term_link_dispatched` (canal,
mensagem, situação), `negotiation.term_link_revoked` (proposta e motivo: `REISSUED`, `DISPATCH_FAILED`,
`TERM_CHANGED`, `PROPOSAL_CLOSED`, `DEBTOR_ANONYMIZED`; só na revogação de um link ainda ativo); `proposal.accepted` ganhou `termModel`, `termTemplateId`, `termContentDigest`, `termDelivery` e
`termReadingLinkId`.

Log de acesso: `TERM_LINK_OPENED` (anônimo: link, proposta, número da abertura e IP) e `TERM_LINK_REJECTED` (motivo e
IP; sem o token); `SENSITIVE_DATA_VIEWED` com `purpose=AGREEMENT_TERM` quando o modelo do credor pede o documento
completo do devedor no termo (na geração e a cada download do termo aceito com o documento completo, com `via` e
`viaId` da proposta ou do acordo).

Log técnico: falha ao apagar o PDF do link (`storageKey`) e falha da tarefa `negotiation.term-links`
(`negotiation.term_link_purge`, `negotiation.term_link_routes` em `negotiation.jobs.failures`).

