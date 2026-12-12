/** Contratos dos controllers do módulo collection (`collection.application.port.in`). */

import type { ContactReceiptView } from '../../debt/data/debt.models';

/** Valores monetários (`BigDecimal`) chegam como número JSON. */
export type Amount = number;

export type CaseStatus = 'OPEN' | 'IN_NEGOTIATION' | 'PROMISE' | 'AGREEMENT' | 'DISPUTED' | 'SUSPENDED' | 'LEGAL' | 'CLOSED';
export type OwnerType = 'ASSISTANT' | 'QUEUE' | 'USER' | 'NONE';
export type InteractionChannel = 'PHONE' | 'WHATSAPP' | 'EMAIL' | 'SMS' | 'IN_PERSON' | 'PORTAL' | 'LETTER';
export type InteractionDirection = 'OUTBOUND' | 'INBOUND';
export type EligibilityReason =
  | 'CASE_CLOSED'
  | 'CASE_SUSPENDED'
  | 'CASE_LEGAL'
  | 'DISPUTE_OPEN'
  | 'PORTFOLIO_NOT_OPERABLE'
  | 'NO_OPEN_TITLES'
  | 'TITLES_DISPUTED'
  | 'DEBTOR_ANONYMIZED'
  | 'DEBTOR_INSOLVENCY'
  | 'CONTACT_RESTRICTED'
  | 'PAYMENT_REVERSAL_HOLD'
  | 'CREDITOR_SUSPENDED';

/** Suspensão do caso pedida pela pessoa do credor no portal (Portal 3): marca própria do caso. */
export interface CreditorHoldView {
  since: string;
  /** Motivo codificado escolhido pelo credor. */
  reason: string;
  /** Pedido de origem na central "Pedidos dos credores". */
  requestId: string;
}

/** `CaseUseCases.CaseView` */
export interface CaseView {
  id: string;
  debtorId: string;
  creditorId: string;
  portfolioId: string;
  status: CaseStatus;
  resumeStatus: CaseStatus | null;
  statusReason: string | null;
  openedAt: string;
  closedAt: string | null;
  closeReason: string | null;
  openBalance: Amount;
  eligibleBalance: Amount;
  openTitles: number;
  suspendedTitles: number;
  disputedTitles: number;
  oldestDueDate: string | null;
  daysOverdue: number;
  eligible: boolean;
  eligibilityReasons: string[];
  contactableChannels: string[];
  eligibilityEvaluatedAt: string | null;
  queueId: string | null;
  ownerType: OwnerType;
  assigneeUserId: string | null;
  assigneeTeamId: string | null;
  assignedAt: string | null;
  nextActionAt: string | null;
  lastInteractionAt: string | null;
  lastEffectiveContactAt: string | null;
  interactionCount: number;
  effectiveContactCount: number;
  score: number | null;
  version: number;
  /** Suspensão pedida pela pessoa do credor no portal; nula sem a marca. */
  creditorHold?: CreditorHoldView | null;
}

export interface CaseFilter {
  creditorId?: string | null;
  portfolioId?: string | null;
  debtorId?: string | null;
  /** Situações separadas por vírgula (o servidor recebe `Set<String>`). */
  status?: string | null;
  queueId?: string | null;
  /** Id do responsável ou `me`. */
  assignee?: string | null;
  ownerType?: OwnerType | null;
  eligible?: boolean | null;
}

/** `CaseUseCases.CaseSheet` — devedor e contatos sempre mascarados. */
export interface CaseSheet {
  collectionCase: CaseView;
  debtor: SheetDebtor;
  titles: SheetTitle[];
  activeRestrictions: SheetRestriction[];
  openDisputes: DisputeView[];
  pendingPromise: PromiseView | null;
  openTasks: TaskView[];
  recentInteractions: InteractionView[];
  otherCases: CaseView[];
}

export interface SheetDebtor {
  id: string;
  name: string;
  maskedDocument: string | null;
  personType: 'INDIVIDUAL' | 'COMPANY';
  status: 'ACTIVE' | 'ANONYMIZED';
  contacts: SheetContact[];
}

export interface SheetContact {
  contactId: string;
  type: 'PHONE' | 'EMAIL' | 'ADDRESS';
  maskedValue: string;
  label: 'MOBILE' | 'HOME' | 'WORK' | 'OTHER';
  whatsapp: boolean;
  status: 'UNVERIFIED' | 'VALID' | 'INVALID';
  priority: number;
  /** Recebimento por carga (selo "Novo"); nulo = nunca veio de carga. */
  receipt?: ContactReceiptView | null;
}

export interface SheetTitle {
  titleId: string;
  externalId: string;
  installmentNumber: number | null;
  dueDate: string;
  principalAmount: Amount;
  openBalance: Amount;
  status: 'OPEN' | 'SETTLED' | 'CANCELLED' | 'SUSPENDED' | 'RETURNED';
  disputeBlocked: boolean;
  daysOverdue: number;
  /** Parte do total pago recebida diretamente pelo credor (selo "Pago ao credor"). */
  creditorPaidTotal: Amount;
}

/** `channel` nulo = todos os canais; `creditorId` nulo = todos os credores. */
export interface SheetRestriction {
  id: string;
  type: string;
  channel: string | null;
  creditorId: string | null;
  contactMasked: string | null;
  startsAt: string;
  endsAt: string | null;
}

export type AssignmentMode =
  | 'OPENED'
  | 'ROUTING'
  | 'NEXT_CASE'
  | 'MANUAL'
  | 'DISTRIBUTION'
  | 'REDISTRIBUTION'
  | 'RELEASE'
  | 'INTERACTION'
  | 'ASSISTANT_HANDOFF'
  | 'TAKE_OVER'
  | 'CLOSED';

/** `CaseWorkUseCases.AssignmentView` (`validTo` nulo no período vigente). */
export interface AssignmentView {
  id: string;
  caseId: string;
  mode: AssignmentMode;
  ownerType: OwnerType;
  userId: string | null;
  teamId: string | null;
  queueId: string | null;
  previousOwnerType: OwnerType | null;
  previousUserId: string | null;
  reason: string | null;
  validFrom: string;
  validTo: string | null;
  createdBy: string | null;
  /** Nível de quem recebeu na distribuição por nível (nulo fora dela ou sem permissão para ver). */
  tier?: PerformanceTier | null;
  /** Faixa de potencial do caso na distribuição por nível. */
  potentialBand?: PotentialBand | null;
}

/** `CaseWorkUseCases.DistributionResult` */
export interface DistributionResult {
  assigned: number;
  unassigned: number;
  assignments: { caseId: string; userId: string }[];
}

/** Nível de desempenho publicado pelo módulo de incentivo (A = melhor). */
export type PerformanceTier = 'A' | 'B' | 'C' | 'D';
/** Faixa de potencial do caso (tercis do valor esperado); DEVELOPMENT = fatia de desenvolvimento. */
export type PotentialBand = 'HIGH' | 'MEDIUM' | 'LOW' | 'DEVELOPMENT';

/** `CaseWorkUseCases.DistributionPreview` — prévia do "Distribuir", sem gravar. */
export interface DistributionPreview {
  queueId: string;
  strategy: QueueStrategy;
  considered: number;
  assigned: number;
  unassigned: number;
  /** Com `tier` nulo quando quem vê não enxerga o nível de todas as pessoas da fila: só o total por faixa. */
  byTierBand: { tier: PerformanceTier | null; band: PotentialBand; cases: number }[];
  /** Vazio quando quem vê não enxerga o nível de todas as pessoas da fila. */
  byTier: { tier: PerformanceTier; members: number; cases: number }[];
  /** Nível e capacidade só para quem pode ver o nível da pessoa. */
  members: { userId: string; tier: PerformanceTier | null; activeCases: number; capacity: number | null; planned: number }[];
}

export interface AssignRequest {
  userId: string | null;
  teamId: string | null;
  reason: string | null;
}

export interface RedistributeRequest {
  fromUserId: string;
  toUserIds: string[];
  reason: string | null;
}

// --------------------------------------------------------------------- filas

export type QueueOrdering = 'OLDEST_OVERDUE' | 'HIGHEST_BALANCE' | 'LOWEST_BALANCE' | 'LEAST_RECENTLY_WORKED' | 'HIGHEST_SCORE';
export type QueueStrategy = 'PULL' | 'ROUND_ROBIN' | 'LEAST_LOADED' | 'TIERED';

/** Distribuição automática da fila (horários HH:mm no fuso de operação, dias úteis). */
export interface AutoDistribution {
  enabled: boolean;
  times: string[];
  limit: number | null;
  /** Última rodada automática (ou última mudança da configuração). */
  lastRunAt?: string | null;
}

/** `QueueUseCases.QueueView` */
export interface QueueView {
  id: string;
  code: string;
  name: string;
  description: string | null;
  active: boolean;
  priority: number;
  creditorId: string | null;
  portfolioId: string | null;
  minDaysOverdue: number | null;
  maxDaysOverdue: number | null;
  minBalance: Amount | null;
  maxBalance: Amount | null;
  minScore: number | null;
  maxScore: number | null;
  ordering: QueueOrdering;
  strategy: QueueStrategy;
  maxCasesPerUser: number | null;
  teamIds: string[];
  updatedAt: string;
  version: number;
  /** Só devedores com marcador de vulnerabilidade (fila própria de atendimento cuidadoso). */
  vulnerableOnly?: boolean;
  /** Só devedores com contato novo recebido em carga, ainda sem tentativa. */
  newContactOnly?: boolean;
  /** Tipo de pessoa do devedor (nulo = qualquer). */
  personType?: 'INDIVIDUAL' | 'COMPANY' | null;
  autoDistribution?: AutoDistribution;
  /** Situação da empresa (resumo da qualificação PJ); preenchido = fila restrita a quem vê a situação. */
  companyStatuses?: CompanyStatus[];
}

/** `CollectionQueueController.QueueRequest` (`code` só na criação). */
export interface QueueRequest {
  code: string | null;
  name: string;
  description: string | null;
  priority: number;
  creditorId: string | null;
  portfolioId: string | null;
  minDaysOverdue: number | null;
  maxDaysOverdue: number | null;
  minBalance: number | null;
  maxBalance: number | null;
  minScore: number | null;
  maxScore: number | null;
  ordering: QueueOrdering;
  strategy: QueueStrategy;
  maxCasesPerUser: number | null;
  teamIds: string[];
  /** Só devedores com marcador de vulnerabilidade. */
  vulnerableOnly?: boolean;
  /** Só devedores com contato novo recebido em carga, ainda sem tentativa. */
  newContactOnly?: boolean;
  /** Tipo de pessoa do devedor (nulo = qualquer). */
  personType?: 'INDIVIDUAL' | 'COMPANY' | null;
  autoDistribution?: Omit<AutoDistribution, 'lastRunAt'>;
  /** Situação da empresa; vazio = não restringe (sempre o critério inteiro). */
  companyStatuses?: CompanyStatus[];
}

/** Resumo da qualificação do devedor PJ usado como critério de fila (`CollectionQueue.companyStatuses`). */
export type CompanyStatus = 'ALERT' | 'VERIFIED' | 'PARTIAL' | 'NOT_VERIFIED';

/** `CompanyQualificationSegmentationQueries.Availability`: se o critério já vale na assessoria. */
export type CompanyCriterionAvailability = 'AVAILABLE' | 'NO_LEGAL_BASIS' | 'PENDING_RECONCILIATION';

/** `QueueUseCases.QueueSummary` */
export interface QueueSummary {
  queueId: string;
  available: number;
  waiting: number;
  assigned: number;
  loads: { userId: string; activeCases: number }[];
}

// --------------------------------------------------------------------- tabulações e interações

/**
 * Ação automática da tabulação, executada no próprio registro da interação (`TabulationFollowUp`):
 * abrir contestação, registrar o falecimento informado (bloqueia o contato) ou invalidar o contato usado.
 */
export type TabulationFollowUp = 'NONE' | 'OPEN_DISPUTE' | 'REPORT_DECEASED' | 'INVALIDATE_CONTACT';

/** `TabulationUseCases.TabulationView` */
export interface TabulationView {
  id: string;
  code: string;
  name: string;
  effectiveContact: boolean;
  promise: boolean;
  callback: boolean;
  requiresNote: boolean;
  followUp: TabulationFollowUp;
  /** Tipo de contestação pré-selecionado (só com `OPEN_DISPUTE`; nulo = o operador escolhe). */
  disputeType: DisputeType | null;
  displayOrder: number;
  active: boolean;
  version: number;
}

export interface TabulationRequest {
  code: string | null;
  name: string;
  effectiveContact: boolean;
  promise: boolean;
  callback: boolean;
  requiresNote: boolean;
  followUp: TabulationFollowUp;
  disputeType: DisputeType | null;
  displayOrder: number;
}

/** `InteractionController.InteractionRequest` (registro manual pela tela). */
export interface InteractionRequest {
  channel: InteractionChannel;
  direction: InteractionDirection;
  tabulationId: string;
  note: string | null;
  contactId: string | null;
  startedAt: string | null;
  endedAt: string | null;
  promise: { amount: number; dueDate: string } | null;
  /** `dueAt` em `LocalDateTime` no fuso de operação (America/Sao_Paulo), sem deslocamento. */
  callback: { dueAt: string; assigneeUserId: string | null; note: string | null } | null;
  completesTaskId: string | null;
  /** Ação de abrir contestação: tipo (nulo = o padrão da tabulação) e títulos (vazio = todos em cobrança). */
  followUp?: { disputeType: DisputeType | null; titleIds: string[] } | null;
}

/** `InteractionUseCases.InteractionView` */
export interface InteractionView {
  id: string;
  caseId: string;
  debtorId: string;
  creditorId: string;
  portfolioId: string;
  channel: InteractionChannel;
  direction: InteractionDirection;
  tabulationId: string | null;
  outcomeCode: string | null;
  effectiveContact: boolean;
  /** Ação automática da tabulação vigente no registro. */
  followUp: TabulationFollowUp;
  note: string | null;
  contactId: string | null;
  startedAt: string;
  endedAt: string | null;
  durationSeconds: number | null;
  operatorId: string | null;
  actorType: 'USER' | 'SYSTEM' | 'ASSISTANT' | 'INTEGRATION';
  source: string;
  externalRef: string | null;
  createdAt: string;
}

/** `InteractionUseCases.RecordResult` */
export interface RecordResult {
  interaction: InteractionView;
  duplicate: boolean;
  promise: PromiseView | null;
  callback: TaskView | null;
  collectionCase: CaseView;
  /** Resultado da ação automática, quando a tabulação tem ação. */
  followUp: FollowUpResult | null;
}

/** `InteractionUseCases.FollowUpResult` */
export interface FollowUpResult {
  action: Exclude<TabulationFollowUp, 'NONE'>;
  /** Executada, já em vigor (contestação aberta, falecimento registrado, contato já inválido) ou sem títulos. */
  outcome: 'DONE' | 'ALREADY_IN_EFFECT' | 'NO_TITLES';
  referenceType: 'dispute' | 'contact_restriction' | 'debtor_contact' | null;
  referenceId: string | null;
}

// --------------------------------------------------------------------- tarefas, promessas

export type TaskType = 'CALLBACK' | 'FOLLOW_UP';
export type TaskStatus = 'PENDING' | 'MISSED' | 'DONE' | 'CANCELLED';

/** `TaskUseCases.TaskView` */
export interface TaskView {
  id: string;
  caseId: string;
  creditorId: string;
  debtorId: string | null;
  /** Só na agenda e para quem pode ver devedores (`CASE_VIEW`/`DEBTOR_VIEW`). */
  debtorName: string | null;
  type: TaskType;
  status: TaskStatus;
  dueAt: string;
  /** Horário combinado no fuso de operação ("yyyy-MM-ddTHH:mm[:ss]"). */
  dueAtLocal: string;
  toleranceUntil: string;
  assigneeUserId: string | null;
  note: string | null;
  originInteractionId: string | null;
  completedAt: string | null;
  completedBy: string | null;
  completionInteractionId: string | null;
  completedOnTime: boolean | null;
  missedAt: string | null;
  cancelReason: string | null;
  version: number;
}

export interface ScheduleTaskRequest {
  type: TaskType;
  dueAt: string;
  assigneeUserId: string | null;
  note: string | null;
}

export interface AgendaFilter {
  userId?: string | null;
  from?: string | null;
  to?: string | null;
  status?: string | null;
}

export type PromiseStatus = 'PENDING' | 'KEPT' | 'BROKEN' | 'CANCELLED';

/** `PromiseUseCases.PromiseView` */
export interface PromiseView {
  id: string;
  caseId: string;
  debtorId: string;
  creditorId: string;
  portfolioId: string;
  amount: Amount;
  dueDate: string;
  breaksAfter: string;
  promisedAt: string;
  status: PromiseStatus;
  paidAmount: Amount;
  originInteractionId: string | null;
  operatorId: string | null;
  resolvedAt: string | null;
  resolutionReason: string | null;
  version: number;
}

// --------------------------------------------------------------------- contestações

export type DisputeType = 'NOT_RECOGNIZED' | 'ALREADY_PAID' | 'WRONG_AMOUNT' | 'FRAUD' | 'PRESCRIBED' | 'PRODUCT_OR_SERVICE' | 'OTHER';
export type DisputeOrigin = 'OPERATOR' | 'DEBTOR' | 'CREDITOR' | 'LEGAL';
export type DisputeStatus = 'OPEN' | 'UNDER_REVIEW' | 'RESOLVED' | 'WITHDRAWN';
export type DisputeOutcome = 'UPHELD' | 'REJECTED' | 'PARTIALLY_UPHELD';

/** `DisputeUseCases.DisputeView` */
export interface DisputeView {
  id: string;
  caseId: string;
  debtorId: string;
  creditorId: string;
  portfolioId: string;
  titleIds: string[];
  /** Dados mínimos dos títulos contestados visíveis ao usuário, por vencimento. */
  titles: DisputedTitle[];
  type: DisputeType;
  origin: DisputeOrigin;
  status: DisputeStatus;
  description: string | null;
  blocksCollection: boolean;
  disputedAmount: Amount | null;
  openedAt: string;
  responseDueDate: string;
  overdue: boolean;
  outcome: DisputeOutcome | null;
  resolutionNote: string | null;
  resolvedAt: string | null;
  resolvedBy: string | null;
  evidenceCount: number;
  /** Analista responsável (nulo = sem responsável). */
  assigneeId: string | null;
  assigneeName: string | null;
  assignedAt: string | null;
  /** Prazo interno (SLA da equipe), nunca depois do prazo de resposta. */
  internalDueDate: string;
  deadlineSource: DeadlineSource;
  /** Desde quando aguarda o retorno do credor. */
  awaitingCreditorSince: string | null;
  debtorNoticeStatus: DebtorNoticeStatus | null;
  adjustmentAction: AdjustmentAction | null;
  adjustmentStatus: AdjustmentStatus | null;
  adjustmentBaseline: Amount | null;
  adjustmentNote: string | null;
  adjustmentClosedAt: string | null;
  /** Interação cuja tabulação abriu a contestação (ação automática), se houver. */
  originInteractionId: string | null;
  version: number;
  /** Alegação de produto ou serviço com problema (só nesse motivo; nulo quando não informada). */
  product: ProductClaimView | null;
  /** Reincidência: contestação de produto anterior, do mesmo credor e da mesma empresa, improcedente nos últimos 90 dias. */
  repeatOfDisputeId: string | null;
  /** Etapa "aguardando devolução" (decisão 1860); nula = nunca aguardou devolução. */
  productReturn: ProductReturnView | null;
}

export type ProductRequest = 'RETURN' | 'EXCHANGE' | 'REPAIR' | 'DISCOUNT';
export type CommercialOutcome = 'REFUSED' | 'RETURN_ACCEPTED' | 'EXCHANGE_OR_REPAIR' | 'DISCOUNT' | 'CANCELLATION';

/** `DisputeUseCases.ProductClaimView` / `ProductClaimInput` */
export type ProductReturnStatus = 'AWAITING' | 'RECEIVED' | 'NOT_RETURNED' | 'CANCELLED';

/** `DisputeUseCases.ProductReturnView`. */
export interface ProductReturnView {
  status: ProductReturnStatus;
  dueDate: string;
  /** Prazo vencido sem confirmação (sinalizado pela tarefa diária). */
  overdue: boolean;
  receivedOn: string | null;
  closedAt: string | null;
  closedBy: string | null;
  closedByName: string | null;
  /** Declaração do credor que originou o encerramento, confirmada por uma pessoa (fase C1); nulo = registro direto. */
  closedFromReportId: string | null;
  /** Declaração de recebimento do credor no portal: a aberta, ou a mais recente (fase C1). */
  report: ReturnReportView | null;
}

export type ReturnReportOutcome = 'RECEIVED' | 'NOT_RECEIVED';
export type ReturnReportStatus = 'OPEN' | 'CONFIRMED' | 'DECLINED' | 'SUPERSEDED';

/** `DisputeUseCases.ReturnReportView`. */
export interface ReturnReportView {
  id: string;
  outcome: ReturnReportOutcome;
  reportedOn: string | null;
  reportedAt: string;
  /** Observação do credor (texto livre). */
  note: string | null;
  status: ReturnReportStatus;
  /** É da espera atual (ainda aguardando, com o mesmo prazo): só assim pode ser confirmada. */
  current: boolean;
  decidedAt: string | null;
  decidedBy: string | null;
  decidedByName: string | null;
  declineReason: string | null;
}

export interface ProductClaimView {
  invoiceNumber: string | null;
  receivedOn: string | null;
  request: ProductRequest;
  /** Valor afetado (parte da compra com problema), em reais. */
  affectedAmount: number | null;
}

/** Desfecho comercial do credor na contestação de produto ou serviço (opcional, combina com a posição). */
export interface CommercialOutcomeFields {
  commercialOutcome: CommercialOutcome | null;
  /** Valor do abatimento (só com DISCOUNT). */
  outcomeAmount: number | null;
  /** Prazo para devolver o produto (só com RETURN_ACCEPTED). */
  returnDueDate: string | null;
}

export type DeadlineSource = 'INFORMED' | 'CREDITOR_TYPE' | 'CREDITOR' | 'TYPE' | 'TENANT_DEFAULT';
export type DebtorNoticeStatus = 'PENDING' | 'SENT' | 'NOT_REQUIRED';
export type AdjustmentAction = 'CANCEL_TITLES' | 'ADJUST_AMOUNT' | 'SETTLE_BY_PAYMENT';
export type AdjustmentStatus = 'PENDING' | 'DONE' | 'DISMISSED';
export type DisputeAssignmentMode = 'MANUAL' | 'TAKE' | 'AUTOMATIC' | 'REDISTRIBUTION' | 'RELEASE';
export type CreditorRequestStatus = 'QUEUED' | 'SENT' | 'FAILED' | 'ANSWERED' | 'CANCELLED';
export type CreditorPosition = 'CONFIRMS_DEBT' | 'ACCEPTS_CLAIM' | 'PARTIAL' | 'INFORMATION';
export type NoticeChannel = 'EMAIL' | 'WHATSAPP' | 'OTHER';
export type NoticeDelivery = 'QUEUED' | 'SENT' | 'DELIVERED' | 'READ' | 'FAILED' | 'BLOCKED' | 'REGISTERED';

/** `DisputeUseCases.DisputeDetail` */
export interface DisputeDetail {
  dispute: DisputeView;
  assignments: DisputeAssignmentView[];
  creditorRequests: CreditorRequestView[];
  creditorResponses: CreditorResponseView[];
  debtorNotices: DebtorNoticeView[];
}

export interface DisputeAssignmentView {
  id: string;
  previousAssigneeId: string | null;
  previousAssigneeName: string | null;
  assigneeId: string | null;
  assigneeName: string | null;
  mode: DisputeAssignmentMode;
  reason: string | null;
  assignedBy: string;
  assignedByName: string | null;
  assignedAt: string;
}

export interface AssigneeOption {
  userId: string;
  name: string;
  openDisputes: number;
}

export interface CreditorRequestDraft {
  templateKey: string;
  templateVersion: number;
  subject: string;
  body: string;
  to: string[];
  cc: string[];
  replyTo: string | null;
  copyAssignee: boolean;
  requestedDueDate: string;
  titles: DisputedTitle[];
  evidences: EvidenceView[];
  linkExpiresAt: string;
  recipientsFromPortfolio: boolean;
}

export interface CreditorRequestRequest {
  subject: string;
  body: string;
  requestedDueDate: string | null;
  titleIds: string[];
  evidenceIds: string[];
  copyAssignee: boolean;
}

export interface DisputeMailView {
  id: string;
  purpose: 'REQUEST' | 'REMINDER' | 'OVERDUE';
  status: 'QUEUED' | 'SENT' | 'FAILED' | 'SKIPPED';
  attempts: number;
  sentAt: string | null;
  failedAt: string | null;
  failureCode: string | null;
}

export interface CreditorRequestView {
  id: string;
  disputeId: string;
  sequenceNumber: number;
  templateKey: string;
  templateVersion: number;
  to: string[];
  cc: string[];
  replyTo: string | null;
  subject: string;
  body: string;
  requestedDueDate: string;
  status: CreditorRequestStatus;
  overdue: boolean;
  sentAt: string | null;
  answeredAt: string | null;
  linkExpiresAt: string | null;
  linkDownloads: number;
  titleIds: string[];
  evidenceIds: string[];
  requestedBy: string;
  requestedByName: string | null;
  createdAt: string;
  mails: DisputeMailView[];
}

export interface CreditorResponseRequest extends Partial<CommercialOutcomeFields> {
  position: CreditorPosition;
  note: string;
  requestId: string | null;
  receivedAt: string | null;
}

export interface CreditorResponseView {
  id: string;
  disputeId: string;
  requestId: string | null;
  source: 'MANUAL' | 'PUBLIC_API' | 'EMAIL' | 'CREDITOR_PORTAL';
  position: CreditorPosition;
  note: string;
  receivedAt: string;
  recordedBy: string;
  recordedByName: string | null;
  evidenceIds: string[];
  /** Documentos enviados pela API ainda na verificação de segurança (quarentena). */
  documentsInVerification: number;
  /** Documentos da API recusados na verificação (malware ou sem veredito). */
  documentsRejected: number;
  commercialOutcome: CommercialOutcome | null;
  outcomeAmount: number | null;
  returnDueDate: string | null;
}

export interface NoticeChannelOption {
  channel: 'EMAIL' | 'WHATSAPP';
  allowed: boolean;
  reasons: string[];
  nextAllowedAt: string | null;
  contactId: string | null;
  maskedContact: string | null;
}

export interface DebtorNoticeDraft {
  templateKey: string;
  templateVersion: number;
  subject: string;
  body: string;
  channels: NoticeChannelOption[];
}

export interface DebtorNoticeRequest {
  channel: NoticeChannel;
  contactId: string | null;
  subject: string | null;
  body: string;
}

export interface DebtorNoticeView {
  id: string;
  disputeId: string;
  channel: NoticeChannel;
  messageId: string | null;
  status: NoticeDelivery;
  failureDetail: string | null;
  subject: string | null;
  body: string;
  sentBy: string;
  sentByName: string | null;
  createdAt: string;
  statusAt: string;
}

export interface RedistributionResult {
  moved: number;
  unassigned: number;
}

// ---- configuração das contestações

export interface DisputeSettingsView {
  distributionMode: 'MANUAL' | 'LEAST_LOADED';
  internalDays: number;
  creditorRequestDays: number;
  reminderDaysBefore: number;
  evidenceLinkDays: number;
  /** Prazo padrão de resposta ao devedor (parâmetros da operação). */
  responseDays: number;
  customized: boolean;
  updatedAt: string | null;
}

export type DisputeSettingsRequest = Pick<DisputeSettingsView, 'distributionMode' | 'internalDays' | 'creditorRequestDays' | 'reminderDaysBefore' | 'evidenceLinkDays'>;

export interface DeadlineRuleView {
  id: string;
  creditorId: string | null;
  type: DisputeType | null;
  responseDays: number;
  internalDays: number;
  source: DeadlineSource;
  updatedAt: string;
  version: number;
}

export interface DeadlinePreview {
  responseDueDate: string;
  internalDueDate: string;
  responseDays: number;
  internalDays: number;
  source: DeadlineSource;
}

export interface PoolMemberView {
  id: string;
  creditorId: string | null;
  userId: string;
  userName: string | null;
  eligible: boolean;
  openDisputes: number;
}

export type DisputeTemplateKind = 'CREDITOR_REQUEST' | 'DEBTOR_RESPONSE';

export interface DisputeTemplateView {
  kind: DisputeTemplateKind;
  key: string;
  /** 0 = padrão do sistema. */
  version: number;
  subject: string;
  body: string;
  customized: boolean;
  variables: string[];
  createdAt: string | null;
  createdBy: string | null;
}

export interface OpenDisputeRequest {
  titleIds: string[];
  type: DisputeType;
  origin: DisputeOrigin;
  description: string;
  blocksCollection: boolean;
  responseDueDate: string | null;
  /** Só no motivo "Produto ou serviço com problema". */
  product?: ProductClaimView | null;
}

export interface DisputeFilter {
  creditorId?: string | null;
  status?: string | null;
  overdue?: boolean | null;
  type?: string | null;
  origin?: string | null;
  /** `me` ou id do analista. */
  assignee?: string | null;
  unassigned?: boolean | null;
  dueUntil?: string | null;
  awaitingCreditor?: boolean | null;
  noticePending?: boolean | null;
  adjustmentPending?: boolean | null;
  /** Visão do supervisor: sem responsável ou com prazo vencido. */
  supervision?: boolean | null;
  /** Com resposta do credor por e-mail aguardando confirmação. */
  mailReplyPending?: boolean | null;
  /** Com recebimento do produto informado pelo credor a confirmar (fase C1). */
  returnReportPending?: boolean | null;
  /** Contestações do devedor (vínculos da ficha do devedor; nunca vai para a URL da tela). */
  debtorId?: string | null;
}

/** `DisputeUseCases.EvidenceView` */
export interface EvidenceView {
  id: string;
  disputeId: string;
  fileName: string;
  contentType: string;
  size: number;
  sha256: string;
  createdAt: string;
  createdBy: string | null;
  /** Nome de quem anexou; nulo para sistema/integração. */
  createdByName: string | null;
  /** Resposta do credor que trouxe o documento (nulo = anexado pela assessoria). */
  creditorResponseId: string | null;
  /** E-mail do credor que trouxe o anexo (nulo = não veio por e-mail). */
  mailReplyId: string | null;
  /** Documento de mensagem do credor juntado pelo analista (fase C2; nulo = não veio de mensagem). */
  creditorMessageDocumentId: string | null;
}

export type MailReplyStatus = 'PENDING_CONFIRMATION' | 'QUARANTINED' | 'CONFIRMED' | 'DISMISSED';
export type MailQuarantineReason =
  | 'SENDER_NOT_REGISTERED'
  | 'AUTHENTICATION_FAILED'
  | 'VIRUS'
  | 'SPAM'
  | 'RATE_LIMITED'
  | 'TOO_LARGE'
  | 'TOO_MANY_ATTACHMENTS'
  | 'ROUTE_EXPIRED'
  | 'DISPUTE_CLOSED'
  | 'MALFORMED';

/** `DisputeMailReplyUseCases.MailReplyView`: resposta do credor recebida por e-mail, a confirmar pelo analista. */
export interface MailReplyView {
  id: string;
  disputeId: string;
  requestId: string;
  requestSequence: number;
  creditorId: string;
  sender: string;
  subject: string | null;
  /** Texto puro (o HTML do e-mail nunca é exibido). */
  text: string | null;
  textTruncated: boolean;
  receivedAt: string;
  status: MailReplyStatus;
  quarantineReason: MailQuarantineReason | null;
  /** A gestão pode liberar para o analista. */
  releasable: boolean;
  /** DMARC (ou SPF + DKIM) aprovado. */
  authenticated: boolean;
  spf: string;
  dkim: string;
  dmarc: string;
  virus: string;
  spam: string;
  rawSha256: string;
  rawSize: number;
  attachments: number;
  evidenceIds: string[];
  attachmentsInVerification: number;
  attachmentsRejected: number;
  responseId: string | null;
  decidedBy: string | null;
  decidedByName: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  releasedByName: string | null;
  releasedAt: string | null;
  releaseNote: string | null;
}

/** `DisputeUseCases.DisputedTitle` */
export interface DisputedTitle {
  titleId: string;
  externalId: string;
  installmentNumber: number | null;
  dueDate: string;
  principalAmount: Amount;
  openBalance: Amount | null;
  /** Situação atual do título (OPEN, SUSPENDED, SETTLED, CANCELLED…). */
  status: string | null;
}

// --------------------------------------------------------------------- posso contatar agora?

export type ContactDenialReason =
  | 'RESTRICTED_DEBTOR'
  | 'RESTRICTED_CHANNEL'
  | 'RESTRICTED_CONTACT_VALUE'
  | 'OUTSIDE_WINDOW'
  | 'HOLIDAY'
  | 'DAILY_LIMIT'
  | 'WEEKLY_LIMIT'
  | 'MIN_INTERVAL'
  | 'DEBTOR_ANONYMIZED'
  | 'PAYMENT_REVERSAL_HOLD';

/** `ContactAvailabilityQueries.ChannelAvailability` */
export interface ChannelAvailability {
  channel: InteractionChannel;
  allowed: boolean;
  reasons: string[];
  nextAllowedAt: string | null;
  contactId: string | null;
}

/** `ContactAvailabilityQueries.ContactAvailability` */
export interface ContactAvailability {
  caseId: string;
  evaluatedAt: string;
  caseEligible: boolean;
  caseReasons: string[];
  channels: ChannelAvailability[];
}

// --------------------------------------------------------------------- parâmetros

/** `CollectionSettingsUseCases.SettingsView` */
export interface SettingsView {
  promiseToleranceDays: number;
  promiseMaxDays: number;
  callbackToleranceMinutes: number;
  disputeResponseDays: number;
  customized: boolean;
  updatedAt: string | null;
}

/** `CollectionSettingsUseCases.TierSettingsView` — distribuição por nível de desempenho. */
export interface TierSettingsView {
  /** Multiplicador de capacidade por nível, em % (50–200). */
  capacityPercent: Record<PerformanceTier, number>;
  /** % dos casos de alto potencial entregues por rodízio a todos os níveis (0–50). */
  developmentShare: number;
  defaultTier: PerformanceTier;
  customized: boolean;
  updatedAt: string | null;
}

export type TierSettingsRequest = Pick<TierSettingsView, 'capacityPercent' | 'developmentShare' | 'defaultTier'>;

export interface SettingsRequest {
  promiseToleranceDays: number;
  promiseMaxDays: number;
  callbackToleranceMinutes: number;
  disputeResponseDays: number;
}

// --------------------------------------------------------------------- "Seu dia" (início)

/** Trabalho do dia do operador (só contagens; nenhum dado de devedor). */
export interface OperatorDay {
  assignedCases: number;
  /** Retornos pendentes ainda hoje (a partir de agora). */
  callbacksToday: number;
  /** Retornos perdidos (até 30 dias) ou com horário já passado. */
  callbacksOverdue: number;
  promisesDueToday: number;
  /** Promessas vencidas ainda na tolerância antes da quebra. */
  promisesAwaitingPayment: number;
  interactionsToday: number;
  effectiveContactsToday: number;
  promisesRecordedToday: number;
}

export interface QueueDay {
  queueId: string;
  name: string;
  waiting: number;
  /** Aguardando com a próxima ação vencida. */
  overdue: number;
}

/** Equipes supervisionadas pelo usuário. */
export interface TeamDay {
  teams: number;
  members: number;
  assignedCases: number;
  callbacksOverdue: number;
  promisesDueToday: number;
  queues: QueueDay[];
}

/** `GET /collection/my-day` (`CASE_WORK` ou `CASE_ASSIGN`). */
export interface MyDayView {
  date: string;
  operator: OperatorDay | null;
  team: TeamDay | null;
}
