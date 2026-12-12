/** Contratos dos controllers do módulo compliance (`compliance.application.port.in`). */

export type ContactChannel = 'WHATSAPP' | 'EMAIL' | 'SMS' | 'PHONE' | 'PORTAL';
export type RestrictionType =
  | 'OPT_OUT'
  | 'DEBTOR_REQUEST'
  | 'LEGAL_BLOCK'
  | 'CREDITOR_REQUEST'
  | 'DECEASED'
  | 'FRAUD_SUSPECTED'
  | 'INVALID_CONTACT_HISTORY';
export type RestrictionSource = 'OPERATOR' | 'DEBTOR' | 'PROVIDER_STOP_KEYWORD' | 'CREDITOR' | 'LEGAL';
export type RestrictionStatus = 'ACTIVE' | 'REVOKED';

/** `ContactRestrictionUseCases.RestrictionView` (valor de contato sempre mascarado). */
export interface RestrictionView {
  id: string;
  debtorId: string | null;
  creditorId: string | null;
  channel: ContactChannel | null;
  type: RestrictionType;
  contactType: 'PHONE' | 'EMAIL' | null;
  contactMasked: string | null;
  reason: string;
  source: RestrictionSource;
  startsAt: string;
  endsAt: string | null;
  status: RestrictionStatus;
  effective: boolean;
  revokedAt: string | null;
  revokedBy: string | null;
  revokedReason: string | null;
  originRequestId: string | null;
  /** Interação de cobrança que originou a restrição (falecimento informado no atendimento), se houver. */
  originInteractionId: string | null;
  hasEvidence: boolean;
  evidenceFileName: string | null;
  evidenceSha256: string | null;
  createdAt: string;
  createdBy: string | null;
}

export interface RestrictionFilter {
  debtorId?: string | null;
  creditorId?: string | null;
  type?: string | null;
  status?: string | null;
  channel?: string | null;
}

export interface CreateRestrictionRequest {
  debtorId: string;
  creditorId: string | null;
  channel: ContactChannel | null;
  type: RestrictionType;
  contactType: 'PHONE' | 'EMAIL' | null;
  contactValue: string | null;
  reason: string;
  source: Exclude<RestrictionSource, 'PROVIDER_STOP_KEYWORD'>;
  startsAt: string | null;
  endsAt: string | null;
}

/** `ContactAttemptQueries.AttemptView` */
export interface AttemptView {
  id: string;
  debtorId: string;
  creditorId: string;
  channel: ContactChannel;
  attemptedAt: string;
  origin: 'OPERATOR' | 'CAMPAIGN' | 'SYSTEM';
  referenceType: string | null;
  referenceId: string | null;
  recordedBy: string | null;
}

export type WeekDay = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

/** `ContactPolicyUseCases.ChannelRuleInput` (horários `LocalTime` "HH:mm"). */
export interface ChannelRuleInput {
  channel: ContactChannel;
  windowStart: string | null;
  windowEnd: string | null;
  allowedDays: WeekDay[] | null;
  maxPerDay: number | null;
  maxPerWeek: number | null;
  minIntervalMinutes: number | null;
  blockOnHolidays: boolean;
}

export interface PublishPolicyRequest {
  creditorId: string | null;
  effectiveFrom: string | null;
  notes: string | null;
  rules: ChannelRuleInput[];
}

export interface ChannelRuleView {
  channel: ContactChannel;
  inheritsWindow: boolean;
  windowStart: string | null;
  windowEnd: string | null;
  allowedDays: WeekDay[] | null;
  maxPerDay: number | null;
  maxPerWeek: number | null;
  minIntervalMinutes: number | null;
  blockOnHolidays: boolean;
}

export interface PolicyView {
  id: string;
  creditorId: string | null;
  version: number;
  effectiveFrom: string;
  notes: string | null;
  rules: ChannelRuleView[];
  publishedAt: string;
  publishedBy: string | null;
}

export interface EffectiveChannelRule {
  channel: ContactChannel;
  ruleSource: 'CREDITOR' | 'TENANT' | 'NONE';
  windowSource: 'RULE' | 'TENANT_DEFAULT';
  windowStart: string | null;
  windowEnd: string | null;
  allowedDays: WeekDay[] | null;
  maxPerDay: number | null;
  maxPerWeek: number | null;
  minIntervalMinutes: number | null;
  blockOnHolidays: boolean;
}

export interface EffectivePolicyView {
  creditorId: string | null;
  tenantPolicyVersion: number | null;
  creditorPolicyVersion: number | null;
  channels: EffectiveChannelRule[];
}

export interface HolidayView {
  id: string;
  date: string;
  name: string;
}

export type LegalBasisCode =
  | 'EXECUCAO_CONTRATO'
  | 'EXERCICIO_REGULAR_DIREITOS'
  | 'LEGITIMO_INTERESSE'
  | 'PROTECAO_CREDITO'
  | 'CONSENTIMENTO'
  | 'OBRIGACAO_LEGAL';
export type ProcessingRole = 'OPERADOR' | 'CONTROLADOR' | 'CO_CONTROLADOR';

/** `LegalBasisUseCases.LegalBasisView` */
export interface LegalBasisView {
  id: string;
  creditorId: string;
  portfolioId: string | null;
  legalBasis: LegalBasisCode;
  processingRole: ProcessingRole;
  contractReference: string;
  validFrom: string;
  validUntil: string | null;
  legalResponsible: string;
  retentionMonths: number;
  notes: string | null;
  endReason: string | null;
  createdAt: string;
}

export interface RegisterLegalBasisRequest {
  creditorId: string;
  portfolioId: string | null;
  legalBasis: LegalBasisCode;
  processingRole: ProcessingRole | null;
  contractReference: string;
  validFrom: string;
  validUntil: string | null;
  legalResponsible: string;
  retentionMonths: number;
  notes: string | null;
}

export type RequestType =
  | 'CONFIRMATION'
  | 'ACCESS'
  | 'CORRECTION'
  | 'ANONYMIZATION'
  | 'PORTABILITY'
  | 'INFORMATION_SHARING'
  | 'OPPOSITION'
  | 'REVIEW_AUTOMATED_DECISION';
export type RequestChannel = 'EMAIL' | 'PHONE' | 'WHATSAPP' | 'PORTAL' | 'LETTER' | 'IN_PERSON' | 'CREDITOR_FORWARD';
export type RequestStatus = 'RECEIVED' | 'IDENTITY_VERIFIED' | 'IN_PROGRESS' | 'COMPLETED' | 'REJECTED';

/** `DataSubjectRequestUseCases.RequestView` (documento e contato do requerente mascarados). */
export interface DataSubjectRequestView {
  id: string;
  type: RequestType;
  channel: RequestChannel;
  status: RequestStatus;
  debtorId: string | null;
  requesterName: string;
  maskedDocument: string | null;
  maskedContact: string | null;
  details: string | null;
  receivedAt: string;
  dueAt: string;
  overdue: boolean;
  assignedTo: string | null;
  identityVerifiedAt: string | null;
  identityVerifiedBy: string | null;
  executedAt: string | null;
  completedAt: string | null;
  responseSummary: string | null;
  hasResultFile: boolean;
  resultSha256: string | null;
}

export interface DataSubjectRequestFilter {
  status?: string | null;
  type?: string | null;
  debtorId?: string | null;
  overdue?: boolean | null;
  /** Só com tentativa de retorno do titular eliminado ainda sem revisão (decisão 1604). */
  returnPending?: boolean | null;
}

export type ErasedSubjectReturnSource = 'IMPORT' | 'DEBTOR_FORM' | 'CO_OBLIGOR_FORM';
export type ErasedSubjectReturnOutcome = 'KEPT' | 'RELEASED';

/** Tentativa de trazer de volta o titular eliminado a pedido (decisão 1471). */
export interface ErasedSubjectReturnView {
  id: string;
  attemptedAt: string;
  source: ErasedSubjectReturnSource;
  creditorId: string | null;
  batchId: string | null;
  lines: number;
  outcome: ErasedSubjectReturnOutcome | null;
  reviewedAt: string | null;
  reviewedBy: string | null;
}

/**
 * Retorno do titular eliminado: se a carga e o cadastro o recusam hoje, as tentativas e a liberação (decisão 1604).
 * `releasable`: quem vê pode liberar (não foi quem executou a eliminação).
 */
export interface ErasedSubjectReturnsView {
  requestId: string;
  refusing: boolean;
  releasable: boolean;
  attempts: ErasedSubjectReturnView[];
  release: { releasedAt: string; releasedBy: string; reason: string } | null;
}

export interface OpenDataSubjectRequest {
  type: RequestType;
  channel: RequestChannel;
  requesterName: string;
  document: string | null;
  requesterContact: string | null;
  details: string | null;
  receivedAt: string | null;
}

export type RetentionCategory =
  | 'DEBTOR_INACTIVE'
  | 'IMPORT_FILES'
  | 'MESSAGE_CONTENT'
  | 'CALL_RECORDINGS'
  | 'PORTAL_ACCESS_CHALLENGES'
  | 'PORTAL_ACCESS_THROTTLES'
  | 'PORTAL_SESSION_CLIENT_DATA'
  | 'SCORING_CASE_FACTS'
  | 'SCORING_FEATURE_SNAPSHOTS'
  | 'SCORING_CONTACT_FACTS'
  | 'CREDITOR_REQUESTS';

export type RetentionUnit = 'DAYS' | 'MONTHS';

/**
 * Política de uma categoria; a lista traz todas, e as ainda não configuradas vêm com `configured: false`, sem prazo da
 * assessoria. Categoria com padrão do sistema (`defaultAmount`) descarta sempre — pelo padrão enquanto a assessoria
 * não configura — e não pode ser desabilitada.
 */
export interface RetentionPolicyView {
  category: RetentionCategory;
  action: 'ANONYMIZE' | 'DELETE_FILE' | 'DELETE_RECORD' | 'CLEAR_FIELDS';
  unit: RetentionUnit;
  retentionAmount: number | null;
  defaultAmount: number | null;
  minAmount: number;
  maxAmount: number;
  enabled: boolean;
  executableHere: boolean;
  configured: boolean;
  updatedAt: string | null;
}

export interface RetentionRunView {
  id: string;
  category: RetentionCategory;
  trigger: 'SCHEDULED' | 'MANUAL';
  dryRun: boolean;
  retentionMonths: number;
  cutoff: string;
  startedAt: string;
  finishedAt: string | null;
  status: 'RUNNING' | 'COMPLETED' | 'FAILED';
  candidateCount: number;
  eligibleCount: number;
  processedCount: number;
  retainedCount: number;
  failedCount: number;
  failureReason: string | null;
}

export interface RetentionRunItemView {
  debtorId: string;
  outcome: 'ELIGIBLE' | 'ANONYMIZED' | 'RETAINED' | 'FAILED';
  errorCode: string | null;
  detail: string | null;
  processedAt: string | null;
}

// --- Resposta sugerida ao titular (art. 18, I e VII) e cadastro de operadores ---

export type RecipientType = 'CREDITOR' | 'PROVIDER' | 'LAW_FIRM' | 'INTEGRATION';

/** Tela que abre a evidência e as permissões da rota (uma de `anyPermission`, todas de `allPermissions`). */
export interface DraftLinkView {
  route: string;
  queryParams: Record<string, string>;
  anyPermission: string[];
  allPermissions: string[];
  label: string;
}

/** `DataSubjectResponseDraftUseCases.ProcessorSummary` */
export interface DraftProcessorSummary {
  id: string;
  name: string;
  role: string;
  purpose: string;
  countryCode: string;
  countryName: string;
  internationalTransfer: boolean;
  transferSafeguard: string | null;
  contractReference: string | null;
  current: boolean;
}

/** `DataSubjectResponseDraftUseCases.RecipientView` (textos já em linguagem simples). */
export interface DraftRecipientView {
  type: RecipientType;
  key: string;
  recipientId: string | null;
  name: string;
  purposes: string[];
  firstAt: string | null;
  lastAt: string | null;
  count: number;
  countLabel: string;
  links: DraftLinkView[];
  legalBases: string[];
  processor: DraftProcessorSummary | null;
}

export type DraftAlertCode =
  | 'PROCESSOR_UNREGISTERED'
  | 'PROCESSOR_NOT_CURRENT'
  | 'CREDITOR_WITHOUT_LEGAL_BASIS'
  | 'SOURCE_UNAVAILABLE'
  | 'TEXT_TOO_LONG';

export interface DraftAlertView {
  code: DraftAlertCode;
  severity: 'WARNING' | 'DANGER';
  message: string;
  recipientKey: string | null;
  recipientId: string | null;
}

export interface DraftParagraphView {
  text: string;
  recipientKeys: string[];
}

/** `DataSubjectResponseDraftUseCases.ResponseDraftView` */
export interface ResponseDraftView {
  requestId: string;
  type: RequestType;
  generatedAt: string;
  processing: boolean;
  dataCategories: string[];
  recipients: DraftRecipientView[];
  alerts: DraftAlertView[];
  unavailable: string[];
  paragraphs: DraftParagraphView[];
  text: string;
  textSha256: string;
  textMaxLength: number;
}

export type ProcessorRoleCode = 'OPERATOR' | 'SUB_OPERATOR' | 'JOINT_CONTROLLER';
export type TransferSafeguardCode =
  | 'ADEQUACY_DECISION'
  | 'SPECIFIC_CONTRACTUAL_CLAUSES'
  | 'STANDARD_CONTRACTUAL_CLAUSES'
  | 'GLOBAL_CORPORATE_RULES'
  | 'SEALS_AND_CERTIFICATES'
  | 'ANPD_AUTHORIZATION'
  | 'SPECIFIC_CONSENT'
  | 'LEGAL_NECESSITY';

/** `DataProcessorUseCases.ProcessorView` */
export interface DataProcessorView {
  id: string;
  providerKey: string;
  name: string;
  role: ProcessorRoleCode;
  purpose: string;
  dataCategories: string;
  countryCode: string;
  internationalTransfer: boolean;
  transferSafeguard: TransferSafeguardCode | null;
  contractReference: string | null;
  validFrom: string;
  validUntil: string | null;
  active: boolean;
  current: boolean;
  updatedAt: string;
}

export interface DataProcessorDetails {
  name: string;
  role: ProcessorRoleCode;
  purpose: string;
  dataCategories: string;
  countryCode: string;
  transferSafeguard: TransferSafeguardCode | null;
  contractReference: string | null;
  validFrom: string;
  validUntil: string | null;
  active: boolean;
}

/** `DataProcessorUseCases.RecipientInUseView`: prestador configurado ainda sem cadastro. */
export interface RecipientInUseView {
  providerKey: string;
  name: string;
  purpose: string;
  source: string;
}

// ---------------------------------------------------------------- aviso ao credor da anonimização (LGPD art. 18 §6º)

export type ErasureNoticeOrigin = 'DATA_SUBJECT_REQUEST' | 'RETENTION';
export type ErasureNoticeStatus = 'PENDING' | 'NOTIFIED';
export type ErasureNoticeChannel = 'EMAIL' | 'PHONE' | 'LETTER' | 'MEETING' | 'OTHER';

export interface ErasureNoticeSummary {
  id: string;
  debtorId: string;
  creditorId: string;
  creditorName: string | null;
  origin: ErasureNoticeOrigin;
  originId: string;
  erasedAt: string;
  status: ErasureNoticeStatus;
  notifiedAt: string | null;
  notifiedChannel: ErasureNoticeChannel | null;
}

export interface ErasureNoticeItem {
  portfolioId: string;
  portfolioName: string | null;
  /** Referência do título no credor, com CPF/CNPJ mascarado. */
  reference: string;
  installmentNumber: number | null;
}

export interface ErasureNoticeView extends ErasureNoticeSummary {
  notifiedBy: string | null;
  notifiedByName: string | null;
  registeredAt: string | null;
  items: ErasureNoticeItem[];
  /** Texto pronto do aviso, sem nome, documento ou contato do titular. */
  message: string;
  /**
   * Lotes da importação bloqueados com o titular do aviso e o pedido de novo arquivo de cada um (decisões 1497 e 1623),
   * até 50: primeiro os sem pedido, do mais recente ao mais antigo.
   */
  fileRequests: ErasureNoticeFileRequest[];
  /** Quantos lotes há (maior que `fileRequests.length` quando a lista foi cortada). */
  fileRequestsTotal: number;
}

/** Evidência do pedido de novo arquivo ao credor, registrado na importação. */
export interface ErasureNoticeFileRequest {
  batchId: string;
  /** Protocolo do arquivo citado no pedido (início do código de integridade). */
  protocol: string;
  blockedAt: string | null;
  lines: number;
  inProgress: boolean;
  sentAt: string | null;
  channel: ErasureNoticeChannel | null;
  sentBy: string | null;
  sentByName: string | null;
}

export interface ErasureNoticeFilter {
  status?: string | null;
  creditorId?: string | null;
  originId?: string | null;
}

export interface CreditorPendingNotices {
  creditorId: string;
  creditorName: string | null;
  pending: number;
  oldestErasedAt: string;
}

/** Remessa ao credor: os avisos pendentes dele num texto só (até 100). */
export interface ErasureNoticeRemittance {
  creditorId: string;
  creditorName: string;
  noticeIds: string[];
  titles: number;
  pendingTotal: number;
  /** Eliminação mais recente da remessa: o aviso não pode ser anterior. */
  latestErasedAt: string | null;
  message: string | null;
}

export interface RegisterNoticeSent {
  notifiedAt: string;
  channel: ErasureNoticeChannel;
}

