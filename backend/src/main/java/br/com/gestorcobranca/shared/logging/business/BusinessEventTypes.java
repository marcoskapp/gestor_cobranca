package br.com.gestorcobranca.shared.logging.business;

/**
 * Catálogo de tipos de evento de negócio ({@code <dominio>.<fato_no_passado>}). Manter este
 * catálogo estável: dashboards e consultas do CloudWatch dependem dos nomes. Ao criar um tipo
 * novo, documente-o em {@code docs/tecnico/logs-e-metricas.md}.
 */
public final class BusinessEventTypes {

    // Estrutura
    public static final String CREDITOR_CREATED = "creditor.created";
    public static final String PORTFOLIO_CREATED = "portfolio.created";
    public static final String PORTFOLIO_STATUS_CHANGED = "portfolio.status_changed";
    /** Regime da carteira alterado (consumo × empresarial, cobrança B2B §6). */
    public static final String PORTFOLIO_REGIME_CHANGED = "portfolio.regime_changed";
    public static final String POLICY_PUBLISHED = "policy.published";
    /** Versão do modelo do termo de acordo de um credor publicada (só ids, versão, vigência e campos usados). */
    public static final String TERM_TEMPLATE_PUBLISHED = "term_template.published";
    /** Versão do modelo do termo de acordo aposentada (o credor volta ao padrão da plataforma ou à versão seguinte). */
    public static final String TERM_TEMPLATE_RETIRED = "term_template.retired";

    // Ingestão
    public static final String IMPORT_STARTED = "import.started";
    public static final String IMPORT_COMPLETED = "import.completed";
    public static final String IMPORT_FAILED = "import.failed";
    public static final String IMPORT_CANCELLED = "import.cancelled";
    /** Lote bloqueado por titular anonimizado (SEG-20261124-D01h): só ids, efeito e quantidade de linhas. */
    public static final String IMPORT_BATCH_BLOCKED = "import.batch_blocked";
    /** Pedido de novo arquivo ao credor registrado (lote bloqueado; só ids, canal e duração). */
    public static final String IMPORT_FILE_REQUEST_SENT = "import.file_request_sent";
    public static final String IMPORT_FORMAT_CONFIRMED = "import.format_confirmed";
    public static final String IMPORT_TOTALS_MATCHED = "import.totals_matched";
    public static final String IMPORT_TOTALS_MISMATCH = "import.totals_mismatch";
    public static final String IMPORT_ALERTS_DETECTED = "import.alerts_detected";
    public static final String IMPORT_OUTLIERS_REVIEWED = "import.outliers_reviewed";
    public static final String IMPORT_REVIEW_COMMITTED = "import.review_committed";
    public static final String IMPORT_REVIEW_APPROVED = "import.review_approved";
    public static final String IMPORT_REVIEW_REJECTED = "import.review_rejected";
    // importação PDF inteligente (docs/tecnico/desenho/importacao-pdf.md)
    public static final String PDF_IMPORT_RECEIVED = "pdf_import.received";
    public static final String PDF_IMPORT_MAP_PROPOSED = "pdf_import.map_proposed";
    public static final String PDF_IMPORT_MAP_REUSED = "pdf_import.map_reused";
    public static final String PDF_IMPORT_MAP_EDITED = "pdf_import.map_edited";
    public static final String PDF_IMPORT_MAP_APPROVED = "pdf_import.map_approved";
    public static final String PDF_IMPORT_IMPORTED = "pdf_import.imported";
    public static final String PDF_IMPORT_DISCARDED = "pdf_import.discarded";
    public static final String PDF_IMPORT_MAPPING_FAILED = "pdf_import.mapping_failed";

    // Dívida
    public static final String DEBTOR_CONSOLIDATED = "debtor.consolidated";
    /** Recuperação judicial, extrajudicial ou falência do devedor PJ registrada (cobrança B2B §7). */
    public static final String DEBTOR_INSOLVENCY_REGISTERED = "debtor.insolvency_registered";
    /** Recuperação judicial convolada em falência. */
    public static final String DEBTOR_INSOLVENCY_CONVERTED = "debtor.insolvency_converted";
    /** Processo de insolvência encerrado: a cobrança volta a ser avaliada. */
    public static final String DEBTOR_INSOLVENCY_ENDED = "debtor.insolvency_ended";
    /** Verificação pública da empresa devedora registrada (tipo, fonte, resultado e resumo; sem texto livre). */
    public static final String COMPANY_VERIFICATION_RECORDED = "company.verification_recorded";
    /** Base legal da qualificação de empresas registrada ou retirada pela assessoria. */
    public static final String COMPANY_QUALIFICATION_LEGAL_BASIS_CHANGED = "company.qualification_legal_basis_changed";
    /** Requalificação automática da carteira pela base do CNPJ concluída numa assessoria (só contagens). */
    public static final String COMPANY_REGISTRY_REQUALIFICATION_COMPLETED = "company.registry_requalification_completed";
    /** Alerta da Receita aberto para revisão humana (tipo, situação, só conferência de filial; sem CNPJ). */
    public static final String COMPANY_REGISTRY_ALERT_OPENED = "company.registry_alert_opened";
    /** Alerta da Receita encerrado (tipo, motivo, dias aberto). */
    public static final String COMPANY_REGISTRY_ALERT_CLOSED = "company.registry_alert_closed";
    /** Devedor já existente recebeu contato novo numa carga (quantidade por tipo, sem valor). */
    public static final String CONTACT_RECEIVED_NEW = "contact.received_new";
    /** Primeira tentativa por um contato (novo × antigo, efetivo ou não). */
    public static final String CONTACT_FIRST_ATTEMPT = "contact.first_attempt";
    public static final String TITLE_STATUS_CHANGED = "title.status_changed";
    /** Estorno de pagamento recebido pelo credor reteve a cobrança do par devedor–credor (H07 parte 3). */
    public static final String REVERSAL_HOLD_PLACED = "reversal_hold.placed";
    /** Retenção liberada por uma pessoa (motivo codificado, idade em horas; nunca a justificativa). */
    public static final String REVERSAL_HOLD_RELEASED = "reversal_hold.released";
    /** Retenção encerrada sem liberação (titular anonimizado ou eliminado). */
    public static final String REVERSAL_HOLD_ENDED = "reversal_hold.ended";
    public static final String COLLATERAL_REGISTERED = "collateral.registered";
    public static final String COLLATERAL_STATUS_CHANGED = "collateral.status_changed";
    public static final String COLLATERAL_APPRAISED = "collateral.appraised";
    public static final String OBLIGATION_PARTY_REGISTERED = "obligation_party.registered";
    public static final String TITLE_PRESCRIPTION_INTERRUPTED = "title.prescription_interrupted";
    public static final String TITLE_PRESCRIPTION_APPROACHING = "title.prescription_approaching";
    public static final String TITLE_AMOUNT_ADJUSTMENT_REQUESTED = "title.amount_adjustment_requested";
    public static final String TITLE_AMOUNT_ADJUSTED = "title.amount_adjusted";
    public static final String TITLE_AMOUNT_ADJUSTMENT_REJECTED = "title.amount_adjustment_rejected";
    public static final String TITLE_AMOUNT_DIVERGENCE_DETECTED = "title.amount_divergence_detected";
    public static final String TITLE_AMOUNT_DIVERGENCE_RESOLVED = "title.amount_divergence_resolved";

    // Operação
    public static final String CASE_OPENED = "case.opened";
    public static final String CASE_ASSIGNED = "case.assigned";
    /** Rodada de distribuição em lote de uma fila (manual ou automática), com agregados por faixa e nível. */
    public static final String QUEUE_DISTRIBUTED = "queue.distributed";
    public static final String CASE_CLOSED = "case.closed";
    public static final String INTERACTION_RECORDED = "interaction.recorded";
    public static final String CONTACT_EFFECTIVE = "contact.effective";
    /** Ação automática da tabulação executada (contestação, falecimento informado, contato inválido). */
    public static final String INTERACTION_FOLLOW_UP = "interaction.follow_up";
    public static final String CALLBACK_SCHEDULED = "callback.scheduled";
    public static final String PROMISE_REGISTERED = "promise.registered";
    public static final String DISPUTE_OPENED = "dispute.opened";
    public static final String DISPUTE_RESOLVED = "dispute.resolved";
    public static final String DISPUTE_ASSIGNED = "dispute.assigned";
    public static final String DISPUTE_CREDITOR_REQUEST_SENT = "dispute.creditor_request_sent";
    public static final String DISPUTE_CREDITOR_REQUEST_FAILED = "dispute.creditor_request_failed";
    public static final String DISPUTE_CREDITOR_REQUEST_OVERDUE = "dispute.creditor_request_overdue";
    public static final String DISPUTE_CREDITOR_RESPONDED = "dispute.creditor_responded";
    /** Contestação de produto reincidente: mesma empresa e mesmo credor, improcedente nos últimos 90 dias (decisão 1854). */
    public static final String DISPUTE_REPEAT_FLAGGED = "dispute.repeat_flagged";
    /** Contestação de produto passou a aguardar a devolução (ou teve o prazo prorrogado) (decisão 1860). */
    public static final String DISPUTE_RETURN_AWAITED = "dispute.return_awaited";
    /** Prazo da devolução vencido sem confirmação: só sinaliza; quem decide é uma pessoa (decisão 1862). */
    public static final String DISPUTE_RETURN_OVERDUE = "dispute.return_overdue";
    /** Pessoa da assessoria confirmou se o produto foi devolvido (decisão 1861). */
    public static final String DISPUTE_RETURN_CLOSED = "dispute.return_closed";
    /** A pessoa do credor declarou no portal se recebeu o produto devolvido; sem efeito até a confirmação (fase C1). */
    public static final String DISPUTE_RETURN_REPORTED_BY_CREDITOR = "dispute.return_reported_by_creditor";
    /** Pessoa da assessoria confirmou a declaração do credor: a espera foi encerrada com o declarado (fase C1). */
    public static final String DISPUTE_RETURN_REPORT_CONFIRMED = "dispute.return_reported_by_creditor_confirmed";
    /** Pessoa da assessoria não confirmou a declaração do credor, com motivo (fase C1). */
    public static final String DISPUTE_RETURN_REPORT_DECLINED = "dispute.return_reported_by_creditor_declined";
    public static final String DISPUTE_CREDITOR_DOCUMENT_SCANNED = "dispute.creditor_document_scanned";
    /** E-mail do credor recebido no endereço de resposta de um pedido (aceito para confirmação ou em quarentena). */
    public static final String DISPUTE_CREDITOR_MAIL_RECEIVED = "dispute.creditor_mail_received";
    /** O analista confirmou a posição do credor a partir do e-mail (virou resposta do credor). */
    public static final String DISPUTE_CREDITOR_MAIL_CONFIRMED = "dispute.creditor_mail_confirmed";
    /** E-mail do credor descartado com motivo (pelo analista ou pela gestão, na quarentena). */
    public static final String DISPUTE_CREDITOR_MAIL_DISMISSED = "dispute.creditor_mail_dismissed";
    /** A gestão liberou da quarentena um e-mail do credor para o analista. */
    public static final String DISPUTE_CREDITOR_MAIL_RELEASED = "dispute.creditor_mail_released";
    public static final String DISPUTE_DEBTOR_NOTIFIED = "dispute.debtor_notified";
    public static final String DISPUTE_ADJUSTMENT_SUGGESTED = "dispute.adjustment_suggested";
    public static final String DISPUTE_ADJUSTMENT_CLOSED = "dispute.adjustment_closed";
    public static final String CASE_STATUS_CHANGED = "case.status_changed";
    public static final String CASE_ELIGIBILITY_CHANGED = "case.eligibility_changed";
    public static final String CALLBACK_KEPT = "callback.kept";
    public static final String CALLBACK_MISSED = "callback.missed";
    public static final String PROMISE_KEPT = "promise.kept";
    public static final String PROMISE_BROKEN = "promise.broken";

    // Negociação
    public static final String NEGOTIATION_SIMULATED = "negotiation.simulated";
    public static final String PROPOSAL_CREATED = "proposal.created";
    public static final String PROPOSAL_APPROVAL_REQUESTED = "proposal.approval_requested";
    public static final String PROPOSAL_APPROVED = "proposal.approved";
    public static final String PROPOSAL_REJECTED = "proposal.rejected";
    public static final String PROPOSAL_HANDOFF_REQUESTED = "proposal.handoff_requested";
    public static final String PROPOSAL_ACCEPTED = "proposal.accepted";
    public static final String PROPOSAL_EXPIRED = "proposal.expired";
    public static final String AGREEMENT_FORMALIZED = "agreement.formalized";
    public static final String AGREEMENT_SETTLED = "agreement.settled";
    public static final String AGREEMENT_BROKEN = "agreement.broken";
    public static final String AGREEMENT_RENEGOTIATED = "agreement.renegotiated";
    public static final String AGREEMENT_CANCELLED = "agreement.cancelled";
    /** Quebra suspensa por pagamento externo em revisão (decisão do responsável de 26/10/2026). */
    public static final String AGREEMENT_BREAK_SUSPENDED = "agreement.break_suspended";
    /** Suspensão da quebra encerrada: aprovado, recusado, prazo máximo ou acordo encerrado. */
    public static final String AGREEMENT_BREAK_SUSPENSION_ENDED = "agreement.break_suspension_ended";
    public static final String INSTALLMENT_OVERDUE = "installment.overdue";
    public static final String INSTALLMENT_PAID = "installment.paid";

    // Pagamentos
    public static final String PAYMENT_INSTRUCTION_CREATED = "payment_instruction.created";
    public static final String PAYMENT_INFORMED = "payment.informed";
    public static final String PAYMENT_CONFIRMED = "payment.confirmed";
    public static final String PAYMENT_RECONCILED = "payment.reconciled";
    public static final String PAYMENT_DIVERGENCE = "payment.divergence";
    public static final String PAYMENT_REVERSED = "payment.reversed";
    public static final String PAYMENT_REJECTED = "payment.rejected";
    public static final String PAYMENT_REALLOCATED = "payment.reallocated";

    // Comissão e prestação de contas
    public static final String COMMISSION_ACCRUED = "commission.accrued";
    public static final String SETTLEMENT_CLOSED = "settlement.closed";
    public static final String COMMISSION_REVERSED = "commission.reversed";
    public static final String COMMISSION_RULES_PUBLISHED = "commission.rules_published";
    public static final String SETTLEMENT_RECEIPT_PENDING_RULES = "settlement.receipt_pending_rules";
    public static final String SETTLEMENT_CALCULATED = "settlement.calculated";
    public static final String SETTLEMENT_ADJUSTED = "settlement.adjusted";
    public static final String SETTLEMENT_SENT = "settlement.sent";
    public static final String SETTLEMENT_ACKNOWLEDGED = "settlement.acknowledged";
    public static final String SETTLEMENT_CONTESTED = "settlement.contested";
    public static final String SETTLEMENT_EXPORTED = "settlement.exported";
    public static final String SETTLEMENT_TRANSFER_RECORDED = "settlement.transfer_recorded";

    // Remuneração variável dos negociadores (incentive)
    public static final String ATTRIBUTION_RECORDED = "attribution.recorded";
    public static final String COMMISSION_FORECAST = "commission.forecast";
    public static final String COMMISSION_ENTRY_POSTED = "commission.entry_posted";
    public static final String COMMISSION_ENTRY_CLEARED = "commission.entry_cleared";
    public static final String COMMISSION_ENTRY_REVERSED = "commission.entry_reversed";
    public static final String COMMISSION_PERIOD_CLOSED = "commission.period_closed";
    public static final String COMMISSION_STATEMENT_DISPUTED = "commission.statement_disputed";
    public static final String COMMISSION_STATEMENT_ADJUSTED = "commission.statement_adjusted";
    public static final String COMMISSION_STATEMENT_APPROVED = "commission.statement_approved";
    public static final String COMMISSION_STATEMENT_EXPORTED = "commission.statement_exported";
    public static final String COMMISSION_PLAN_PUBLISHED = "commission.plan_published";
    public static final String QUALITY_EVALUATED = "quality.evaluated";
    public static final String TIER_ROUND_PROPOSED = "tier.round_proposed";
    public static final String TIER_ROUND_PUBLISHED = "tier.round_published";
    public static final String TIER_ROUND_EXPIRED = "tier.round_expired";

    // Comunicação e campanhas
    public static final String MESSAGE_SENT = "message.sent";
    public static final String MESSAGE_DELIVERED = "message.delivered";
    public static final String MESSAGE_READ = "message.read";
    public static final String MESSAGE_FAILED = "message.failed";
    public static final String MESSAGE_REPLIED = "message.replied";
    public static final String MESSAGE_BLOCKED = "message.blocked";
    public static final String MESSAGE_RECEIVED = "message.received";
    public static final String CONVERSATION_STARTED = "conversation.started";
    public static final String CONVERSATION_HANDOFF = "conversation.handoff";
    public static final String CONVERSATION_CLOSED = "conversation.closed";
    public static final String CONVERSATION_SLA_BREACHED = "conversation.sla_breached";
    public static final String TEMPLATE_PUBLISHED = "template.published";
    public static final String CAMPAIGN_ACTIVATED = "campaign.activated";
    public static final String CAMPAIGN_PAUSED = "campaign.paused";
    public static final String CAMPAIGN_STEP_EXECUTED = "campaign.step_executed";
    public static final String CAMPAIGN_STEP_SKIPPED = "campaign.step_skipped";
    public static final String CAMPAIGN_FINISHED = "campaign.finished";
    public static final String CAMPAIGN_REPLIED = "campaign.replied";
    public static final String CAMPAIGN_CADENCE_EXHAUSTED = "campaign.cadence_exhausted";
    public static final String EXPERIMENT_VARIANT_ASSIGNED = "experiment.variant_assigned";

    // Compliance
    public static final String CONTACT_OPT_OUT = "contact.opt_out";
    public static final String CONTACT_RESTRICTED = "contact.restricted";
    public static final String CONTACT_RESTRICTION_REVOKED = "contact.restriction_revoked";
    public static final String CONTACT_DENIED = "contact.denied";
    public static final String DATA_SUBJECT_REQUEST_OPENED = "data_subject_request.opened";
    public static final String DATA_SUBJECT_REQUEST_COMPLETED = "data_subject_request.completed";
    public static final String RETENTION_RUN_COMPLETED = "retention.run_completed";
    // Aviso ao credor da anonimização do titular (LGPD art. 18 §6º, decisão 1478) — só ids, origem, quantidade e canal
    public static final String CREDITOR_ERASURE_NOTICE_OPENED = "creditor_erasure_notice.opened";
    public static final String CREDITOR_ERASURE_NOTICE_NOTIFIED = "creditor_erasure_notice.notified";
    // Retorno recusado do titular eliminado a pedido (decisão 1471) — credor, lote, origem e linhas; nunca o documento,
    // o índice nem o pedido
    public static final String ERASED_SUBJECT_RETURN_REFUSED = "erased_subject.return_refused";
    public static final String ERASED_SUBJECT_RETURN_REVIEWED = "erased_subject.return_reviewed";
    // Marcador de vulnerabilidade (compliance) — sem devedor e sem a categoria sensível; §3.1a de logs-e-metricas.md
    public static final String VULNERABILITY_REGISTERED = "vulnerability.registered";
    public static final String VULNERABILITY_RETIRED = "vulnerability.retired";
    public static final String VULNERABILITY_CAPACITY_CHANGED = "vulnerability.capacity_changed";
    public static final String VULNERABILITY_SUGGESTED = "vulnerability.suggested";
    public static final String VULNERABILITY_SUGGESTION_RESOLVED = "vulnerability.suggestion_resolved";

    // Reclamações (módulo complaint) — atributos em docs/tecnico/logs-e-metricas.md §3.15
    public static final String COMPLAINT_REGISTERED = "complaint.registered";
    public static final String COMPLAINT_ASSIGNED = "complaint.assigned";
    public static final String COMPLAINT_ANSWERED = "complaint.answered";
    public static final String COMPLAINT_CLOSED = "complaint.closed";
    public static final String COMPLAINT_OVERDUE = "complaint.overdue";
    public static final String COMPLAINT_EVIDENCE_SCANNED = "complaint.evidence_scanned";

    // Mensagens do credor (módulo creditorrequest, fase C2) — sem texto, nome de arquivo, devedor ou pessoa
    /** Mensagem do credor na conversa (direction = from_creditor; quantidade de documentos). */
    public static final String CREDITOR_REQUEST_MESSAGE_SENT = "creditor_request.message_sent";
    /**
     * Resposta de uma pessoa da assessoria ao credor (direction = to_creditor; answeredPending = havia mensagem sem
     * resposta). O pedido formal e o encerramento tiram a conversa da pendência sem este evento.
     */
    public static final String CREDITOR_REQUEST_MESSAGE_ANSWERED = "creditor_request.message_answered";
    /** Documento da mensagem do credor juntado como evidência da contestação por uma pessoa da assessoria. */
    public static final String CREDITOR_REQUEST_DOCUMENT_ATTACHED = "creditor_request.document_attached";
    public static final String CREDITOR_REQUEST_DOCUMENT_QUARANTINED = "creditor_request.document_quarantined";
    public static final String CREDITOR_REQUEST_DOCUMENT_RELEASED = "creditor_request.document_released";
    public static final String CREDITOR_REQUEST_DOCUMENT_INFECTED = "creditor_request.document_infected";
    /** Envio recusado por um teto diário ({@code limit} = qual teto). */
    public static final String CREDITOR_REQUEST_DAILY_LIMIT = "creditor_request.daily_limit";
    // Instruções do credor (Portal 3, ADR 0018) — tema, local, efeito e códigos; nunca o texto do credor
    /** Instrução aberta pelo credor ({@code theme}, {@code location}, {@code effect}). */
    public static final String CREDITOR_REQUEST_OPENED = "creditor_request.opened";
    /** Suspensão imediata gravada no dono ({@code target} = title ou case; {@code reason} codificado). */
    public static final String CREDITOR_REQUEST_IMMEDIATE_ACTION_APPLIED = "creditor_request.immediate_action_applied";
    /** "Ciente" da assessoria (suspensão imediata ou registro). */
    public static final String CREDITOR_REQUEST_ACKNOWLEDGED = "creditor_request.acknowledged";
    /** Instrução concluída pela assessoria ({@code overdue}). */
    public static final String CREDITOR_REQUEST_COMPLETED = "creditor_request.completed";
    /** Instrução recusada pela assessoria ({@code overdue}). */
    public static final String CREDITOR_REQUEST_DECLINED = "creditor_request.declined";
    /** Reclassificação na triagem ({@code from}, {@code to}). */
    public static final String CREDITOR_REQUEST_TRIAGED = "creditor_request.triaged";
    /** A assessoria retomou a cobrança suspensa por um pedido do credor ({@code target}, {@code reason}). */
    public static final String CREDITOR_REQUEST_RESUMED = "creditor_request.resumed";

    // Telefonia (telephony) — atributos em docs/tecnico/logs-e-metricas.md §3.7
    public static final String CALL_DIALED = "call.dialed";
    public static final String CALL_BLOCKED = "call.blocked";
    public static final String CALL_COMPLETED = "call.completed";
    public static final String CALL_ABANDONED = "call.abandoned";
    public static final String CALL_TABULATED = "call.tabulated";
    public static final String CALL_RECORDING_STORED = "call.recording_stored";
    public static final String DIALER_CAMPAIGN_ACTIVATED = "dialer.campaign_activated";
    public static final String DIALER_CAMPAIGN_PAUSED = "dialer.campaign_paused";
    public static final String DIALER_CAMPAIGN_FINISHED = "dialer.campaign_finished";
    public static final String AGENT_PRESENCE_CHANGED = "agent.presence_changed";

    // Portal do credor (ADR 0011): sem nome nem e-mail da pessoa do credor
    /** Portal do credor liberado ou desativado para um credor ({@code enabled}). */
    public static final String CREDITOR_PORTAL_TOGGLED = "creditor_portal.toggled";
    /** Pessoa do credor convidada ou com o acesso refeito ({@code role}, {@code reinvite}). */
    public static final String CREDITOR_USER_INVITED = "creditor_portal.user_invited";
    /** Convite usado: senha e autenticador cadastrados ({@code role}, {@code hoursSinceInvite}). */
    public static final String CREDITOR_USER_ACTIVATED = "creditor_portal.user_activated";
    /** Acesso da pessoa do credor revogado pela assessoria ({@code role}). */
    public static final String CREDITOR_USER_REVOKED = "creditor_portal.user_revoked";
    /** Sessão aberta no portal do credor ({@code role}). */
    public static final String CREDITOR_PORTAL_LOGIN = "creditor_portal.login";
    /**
     * Arquivo de baixas gerado pela pessoa do credor ({@code from}, {@code to}, {@code days}, {@code rows},
     * {@code bytes}, {@code layoutVersion}; sem nome, documento ou referência de título).
     */
    public static final String CREDITOR_RECONCILIATION_EXPORTED = "creditor_portal.reconciliation_exported";

    // Portal, score, IA
    public static final String PORTAL_ACCESSED = "portal.accessed";
    public static final String PORTAL_AGREEMENT_FORMALIZED = "portal.agreement_formalized";
    /** Devedor consultou as condições/simulou no portal (etapa "simulação" do funil). */
    public static final String PORTAL_SIMULATED = "portal.simulated";
    /** Pix da entrada/à vista ou 2ª via emitido pelo portal (etapa "pagamento solicitado"). */
    public static final String PORTAL_PIX_ISSUED = "portal.pix_issued";
    /** Pagamento confirmado de acordo fechado no portal (etapa "pagamento" do funil). */
    public static final String PORTAL_PAYMENT_CONFIRMED = "portal.payment_confirmed";
    /** Pedido que foge do portal (falar com atendente, contestação) encaminhado à fila humana. */
    public static final String PORTAL_SERVICE_REQUESTED = "portal.service_requested";
    public static final String PORTAL_DISPUTE_REGISTERED = "portal.dispute_registered";
    /** Devedor PJ informou quem está negociando pela empresa no portal (só {@code confirmed}; nunca o CPF ou o nome). */
    public static final String PORTAL_REPRESENTATIVE_DECLARED = "portal.representative_declared";
    /** Configuração do portal de um credor criada ou alterada. */
    public static final String PORTAL_CONFIGURATION_CHANGED = "portal.configuration_changed";
    public static final String SCORE_CALCULATED = "score.calculated";
    // Score de propensão (módulo scoring) — atributos em docs/tecnico/logs-e-metricas.md §3.8
    public static final String SCORE_BATCH_COMPLETED = "score.batch_completed";
    public static final String SCORE_TRAINING_COMPLETED = "score.training_completed";
    public static final String SCORE_MODEL_PROMOTED = "score.model_promoted";
    public static final String SCORE_MODEL_REJECTED = "score.model_rejected";
    public static final String SCORE_DRIFT_DETECTED = "score.drift_detected";
    public static final String SCORE_COHORT_MEASURED = "score.cohort_measured";
    public static final String SCORE_REVIEWED = "score.reviewed";
    // API pública de integração (módulo publicapi) — atributos em docs/tecnico/logs-e-metricas.md §3.13
    public static final String PUBLIC_API_TOKEN_CREATED = "public_api.token_created";
    public static final String PUBLIC_API_TOKEN_REVOKED = "public_api.token_revoked";
    public static final String PUBLIC_API_TOKEN_ROTATED = "public_api.token_rotated";
    // controle dos tokens pela plataforma (revogação pela plataforma usa PUBLIC_API_TOKEN_REVOKED com byPlatform=true)
    public static final String PUBLIC_API_TOKEN_PAUSED = "public_api.token_paused";
    public static final String PUBLIC_API_TOKEN_RESUMED = "public_api.token_resumed";
    public static final String CONTRACT_INTEGRATION_PRICING_DEFINED = "contract.integration_pricing_defined";
    public static final String PUBLIC_API_STATEMENT_CLOSED = "public_api.statement_closed";
    public static final String PUBLIC_API_RECORDS_PROCESSED = "public_api.records_processed";
    // Faturamento da plataforma às assessorias pelo consumo da API — atributos em docs/tecnico/logs-e-metricas.md §3.14
    public static final String PLATFORM_BILLING_POLICY_DEFINED = "platform_billing.policy_defined";
    public static final String PLATFORM_BILLING_STATEMENT_CLOSED = "platform_billing.statement_closed";
    public static final String ASSISTANT_REPLIED = "assistant.replied";
    public static final String ASSISTANT_HANDOFF = "assistant.handoff";

    private BusinessEventTypes() {
    }

    // Jurídico (módulo legal) — atributos em docs/LOGGING.md §3.6
    public static final String LEGAL_MATTER_REFERRED = "legal.matter_referred";
    public static final String LEGAL_STAGE_CHANGED = "legal.stage_changed";
    public static final String LEGAL_MATTER_ASSIGNED = "legal.matter_assigned";
    public static final String LEGAL_VIABILITY_ASSESSED = "legal.viability_assessed";
    public static final String LEGAL_AUTHORIZATION_REQUESTED = "legal.authorization_requested";
    public static final String LEGAL_AUTHORIZATION_DECIDED = "legal.authorization_decided";
    public static final String LEGAL_MEASURE_REGISTERED = "legal.measure_registered";
    public static final String LEGAL_MEASURE_STATUS_CHANGED = "legal.measure_status_changed";
    public static final String LEGAL_LAWSUIT_FILED = "legal.lawsuit_filed";
    public static final String LEGAL_MOVEMENT_RECORDED = "legal.movement_recorded";
    public static final String LEGAL_RECOVERY_RECORDED = "legal.recovery_recorded";
    public static final String LEGAL_DEADLINE_CREATED = "legal.deadline_created";
    public static final String LEGAL_DEADLINE_APPROACHING = "legal.deadline_approaching";
    public static final String LEGAL_DEADLINE_MET = "legal.deadline_met";
    public static final String LEGAL_DEADLINE_MISSED = "legal.deadline_missed";
    public static final String LEGAL_HEARING_SCHEDULED = "legal.hearing_scheduled";
    public static final String LEGAL_HEARING_HELD = "legal.hearing_held";
    public static final String LEGAL_EXPENSE_RECORDED = "legal.expense_recorded";
    public static final String LEGAL_EXPENSE_CANCELLED = "legal.expense_cancelled";
    public static final String LEGAL_EXPENSE_REIMBURSED = "legal.expense_reimbursed";
    public static final String LEGAL_AGREEMENT_LINKED = "legal.agreement_linked";
    public static final String LEGAL_AGREEMENT_BROKEN = "legal.agreement_broken";
    public static final String LEGAL_TITLES_SETTLED = "legal.titles_settled";
    public static final String LEGAL_PRESCRIPTION_ALERT = "legal.prescription_alert";
    public static final String LEGAL_MATTER_CLOSED = "legal.matter_closed";

    // Assistente de IA (módulo assistant) — atributos em docs/tecnico/logs-e-metricas.md §3.8.
    // assistant.replied e assistant.handoff (este publicado pelo communication na transferência) acima.
    public static final String ASSISTANT_DRAFT_PROPOSED = "assistant.draft_proposed";
    public static final String ASSISTANT_HANDOFF_TRIGGERED = "assistant.handoff_triggered";
    public static final String ASSISTANT_APPROVAL_REQUESTED = "assistant.approval_requested";
    public static final String ASSISTANT_GUARDRAIL_BLOCKED = "assistant.guardrail_blocked";
    public static final String ASSISTANT_REPLY_BLOCKED = "assistant.reply_blocked";
    public static final String ASSISTANT_TURN_FAILED = "assistant.turn_failed";
    public static final String ASSISTANT_POLICY_RETIRED = "assistant.policy_retired";
    public static final String ASSISTANT_PORTFOLIO_DISABLED = "assistant.portfolio_disabled";
    public static final String ASSISTANT_REVIEW_RECORDED = "assistant.review_recorded";
    // Pix na conversa pelo assistente (ADR-0009)
    public static final String ASSISTANT_PIX_ISSUED = "assistant.pix_issued";
    public static final String ASSISTANT_PIX_DENIED = "assistant.pix_denied";
    public static final String ASSISTANT_PIX_SUGGESTED = "assistant.pix_suggested";
    public static final String ASSISTANT_PIX_DELIVERY = "assistant.pix_delivery";
    public static final String ASSISTANT_PIX_PAID = "assistant.pix_paid";

    // Minhas pendências (módulo pendingwork): primeira observação do dia por usuário e tipo (envelhecimento)
    public static final String PENDING_WORK_OBSERVED = "pending_work.observed";

    // Chat de suporte (módulo helpdesk) — atributos em docs/tecnico/logs-e-metricas.md §3.11. Sem conteúdo da conversa.
    public static final String HELPDESK_QUESTION_ANSWERED = "helpdesk.question_answered";
    public static final String HELPDESK_QUESTION_UNANSWERED = "helpdesk.question_unanswered";
    public static final String HELPDESK_FEEDBACK_RECORDED = "helpdesk.feedback_recorded";
    public static final String HELPDESK_TICKET_DRAFTED = "helpdesk.ticket_drafted";
    public static final String HELPDESK_TICKET_OPENED = "helpdesk.ticket_opened";
    public static final String HELPDESK_TICKET_CANCELLED = "helpdesk.ticket_cancelled";
}
