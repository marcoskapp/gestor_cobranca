/** Contratos dos controllers do módulo debt (`debt.application.port.in`). */

import { PageResponse } from '../../../shared/models/page';

/** Valores monetários (`BigDecimal`) chegam como número JSON. */
export type Amount = number;

export type PersonType = 'INDIVIDUAL' | 'COMPANY';
export type DebtorStatus = 'ACTIVE' | 'ANONYMIZED';

/** `DebtorUseCases.DebtorView` (documento sempre mascarado; nulo após anonimização). */
/** `DebtorUseCases.DebtorName`: sem documento nem contatos. */
export interface DebtorName {
  id: string;
  name: string;
  status: 'ACTIVE' | 'ANONYMIZED';
}

export interface DebtorView {
  id: string;
  personType: PersonType;
  name: string;
  maskedDocument: string | null;
  birthDate: string | null;
  status: DebtorStatus;
  notes: string | null;
  createdAt: string;
  anonymizedAt: string | null;
  /** Nome fantasia (só pessoa jurídica). */
  tradeName: string | null;
  /** "Matriz" ou "Filial 0002" pelo sufixo do CNPJ (só pessoa jurídica). */
  establishment: string | null;
}

/** `DebtorUseCases.RevealedDocument` — nunca persistir nem registrar em log. */
export interface RevealedDocument {
  debtorId: string;
  documentType: string;
  document: string;
}

export interface RegisterDebtorRequest {
  document: string;
  name: string;
  birthDate: string | null;
  notes: string | null;
  tradeName: string | null;
}

export interface UpdateDebtorRequest {
  name: string;
  birthDate: string | null;
  notes: string | null;
  /** Nome fantasia (só pessoa jurídica; vazio remove). */
  tradeName: string | null;
}

export interface DebtorFilter {
  q?: string | null;
  creditorId?: string | null;
  portfolioId?: string | null;
  /** "Outras unidades da empresa": id do devedor de referência (nunca o CNPJ). */
  sameCompanyAs?: string | null;
  /** Só devedores com contato novo ainda sem tentativa, dentro da janela. */
  newContact?: boolean | null;
  /** Devedores que receberam contato novo nesta carga (link do relatório da carga). */
  newContactBatchId?: string | null;
}

export type ContactType = 'PHONE' | 'EMAIL' | 'ADDRESS';
export type ContactLabel = 'MOBILE' | 'HOME' | 'WORK' | 'OTHER';
export type ContactSource = 'IMPORT' | 'MANUAL' | 'DEBTOR' | 'PROVIDER';
export type ContactStatus = 'UNVERIFIED' | 'VALID' | 'INVALID';

/** `DebtorContactUseCases.ContactView` */
export interface ContactView {
  id: string;
  debtorId: string;
  type: ContactType;
  maskedValue: string;
  label: ContactLabel;
  whatsapp: boolean;
  source: ContactSource;
  status: ContactStatus;
  priority: number;
  lastVerifiedAt: string | null;
  invalidReason: string | null;
  /** Pessoa de contato mascarada como o valor ("A***"); o nome completo vem na revelação. */
  maskedPersonName: string | null;
  personRole: ContactPersonRole | null;
  decisionMaker: boolean;
  /** Recebimento por carga (selo "Novo"); nulo = o contato nunca veio de carga. */
  receipt?: ContactReceiptView | null;
}

/** Situação do contato recebido numa nova carga para devedor já existente (`novelty`). */
export type ContactNovelty = 'NEW' | 'NEW_ANSWERED' | 'NEW_NO_ANSWER';

/** `DebtorContactUseCases.ContactReceiptView`: só tipo e datas, nunca o valor do contato. */
export interface ContactReceiptView {
  /** Nulo: não é contato novo (ou a janela de novidade acabou, ou ficou inválido). */
  novelty: ContactNovelty | null;
  /** Carga que criou o contato. */
  receivedAt: string | null;
  noveltyUntil: string | null;
  /** Último reenvio pelo credor; nulo se nunca reenviado. */
  confirmedAt: string | null;
  firstAttemptAt: string | null;
}

/** `GET /debtors/contact-novelty-settings`: janela de novidade da assessoria. */
export interface ContactNoveltySettings {
  windowDays: number;
  defaultWindowDays: number;
  minWindowDays: number;
  maxWindowDays: number;
  customized: boolean;
  updatedAt: string | null;
}

/** Papel da pessoa de contato (cobrança B2B). */
export type ContactPersonRole = 'FINANCE' | 'ACCOUNTS_PAYABLE' | 'OWNER_PARTNER' | 'LEGAL' | 'OTHER';

/** `DebtorContactUseCases.RevealedContact` — nunca persistir nem registrar em log. */
export interface RevealedContact {
  contactId: string;
  debtorId: string;
  type: ContactType;
  value: string;
  personName: string | null;
}

export interface AddContactRequest {
  type: ContactType;
  value: string;
  label: ContactLabel | null;
  whatsapp: boolean;
  priority: number | null;
  source: 'MANUAL' | 'DEBTOR' | null;
  personName?: string | null;
  personRole?: ContactPersonRole | null;
  decisionMaker?: boolean;
}

export interface UpdateContactRequest {
  label: ContactLabel;
  whatsapp: boolean;
  priority: number;
  /** Nulo mantém o nome atual (a tela só conhece o nome mascarado); vazio remove. */
  personName?: string | null;
  personRole?: ContactPersonRole | null;
  decisionMaker?: boolean;
}

/** Papel do representante da empresa (cobrança B2B). */
export type RepresentativeRole = 'MANAGING_PARTNER' | 'ATTORNEY_IN_FACT' | 'OTHER';

/** `CompanyRepresentativeUseCases.RepresentativeView` — CPF sempre mascarado. */
export interface RepresentativeView {
  id: string;
  companyId: string;
  name: string;
  maskedDocument: string;
  role: RepresentativeRole;
  canNegotiate: boolean;
  validUntil: string | null;
  evidenceNote: string | null;
  source: 'MANUAL' | 'IMPORT';
  active: boolean;
  /** Vigente, dentro da validade e com poder para negociar hoje. */
  negotiatesToday: boolean;
  createdAt: string;
  endedAt: string | null;
  endReason: string | null;
}

/** `CompanyRepresentativeUseCases.RevealedRepresentative` — nunca persistir nem registrar em log. */
export interface RevealedRepresentative {
  representativeId: string;
  companyId: string;
  document: string;
}

export interface RepresentativeRequest {
  document?: string;
  name: string;
  role: RepresentativeRole;
  canNegotiate: boolean;
  validUntil: string | null;
  evidenceNote: string | null;
}

export type TitleStatus = 'OPEN' | 'SETTLED' | 'CANCELLED' | 'SUSPENDED' | 'RETURNED';

/** `DebtTitleUseCases.TitleView` */
export interface TitleView {
  id: string;
  creditorId: string;
  portfolioId: string;
  debtorId: string;
  originContractId: string | null;
  externalId: string;
  installmentNumber: number | null;
  dueDate: string;
  principalAmount: Amount;
  openBalance: Amount;
  paidTotal: Amount;
  status: TitleStatus;
  statusReason: string | null;
  disputeBlocked: boolean;
  disputeId: string | null;
  lastPaymentAt: string | null;
  daysOverdue: number;
  importBatchId: string | null;
  /** Parte de `paidTotal` paga diretamente ao credor (positiva = selo "Pago ao credor"). */
  creditorPaidTotal: Amount;
  /** Motivo padronizado do cancelamento (só com a situação cancelada; nulo nos cancelamentos antigos). */
  cancellationReasonCode?: CancellationReason | null;
  /** Motivo do cancelamento informado pelo credor na carga (só no título suspenso porque o credor informou cancelamento). */
  reportedCancellationReasonCode?: CancellationReason | null;
  /**
   * Origem da suspensão do título suspenso (`CREDITOR_PORTAL` = a pessoa do credor suspendeu pelo portal: a retomada
   * pede o motivo, que o credor vê no pedido).
   */
  suspensionOrigin?: string | null;
  /** Pedido de origem da suspensão pedida pelo credor no portal em vigor (só com `suspensionOrigin` = `CREDITOR_PORTAL`). */
  creditorSuspensionRequestId?: string | null;
  /** Quando o credor suspendeu pelo portal. */
  creditorSuspendedAt?: string | null;
  /** Motivo codificado escolhido pelo credor (a tela mostra o rótulo). */
  creditorSuspensionReason?: string | null;
}

export type CancellationReason = 'PRODUCT_RETURN' | 'PAID_TO_CREDITOR' | 'REGISTRATION_ERROR' | 'CREDITOR_AGREEMENT' | 'DISPUTE_UPHELD' | 'OTHER';

export interface TitleFilter {
  creditorId?: string | null;
  portfolioId?: string | null;
  debtorId?: string | null;
  status?: string | null;
  dueFrom?: string | null;
  dueTo?: string | null;
  minOverdueDays?: number | null;
  maxOverdueDays?: number | null;
  /** Lote de importação que criou o título. */
  importBatchId?: string | null;
  /** Só títulos com valor pago diretamente ao credor. */
  paidToCreditor?: boolean | null;
}

export type LedgerComponent = 'PRINCIPAL' | 'INTEREST' | 'FINE' | 'FEES' | 'HONORARIUM';

export interface ComponentBalanceView {
  component: LedgerComponent;
  charged: Amount;
  discounted: Amount;
  paid: Amount;
  reversed: Amount;
  balance: Amount;
}

export interface BalanceSnapshotView {
  referenceDate: string;
  reportedBalance: Amount;
  importBatchId: string | null;
  recordedAt: string;
}

/** `DebtTitleUseCases.TitleBalanceView` */
export interface TitleBalanceView {
  titleId: string;
  status: TitleStatus;
  components: ComponentBalanceView[];
  openBalance: Amount;
  paidTotal: Amount;
  lastPaymentAt: string | null;
  divergence: Amount | null;
  snapshots: BalanceSnapshotView[];
}

export type LedgerEntryType = 'OPENING' | 'CHARGE' | 'ADJUSTMENT' | 'DISCOUNT' | 'DISCOUNT_REVERSAL' | 'WRITE_OFF' | 'PAYMENT' | 'REVERSAL';

export interface LedgerEntryView {
  id: string;
  entryType: LedgerEntryType;
  component: LedgerComponent;
  amount: Amount;
  occurredAt: string;
  referenceType: string | null;
  referenceId: string | null;
  reason: string | null;
  recordedAt: string;
  /** Quem recebeu, em pagamento e estorno (nulo nos demais e nos lançamentos antigos). */
  receivedBy: 'AGENCY' | 'CREDITOR' | null;
}

export interface LedgerPage {
  titleId: string;
  entries: PageResponse<LedgerEntryView>;
}

/** `DebtTitleUseCases.OwnershipView` (`releaseType` nulo no período atual). */
export interface OwnershipView {
  creditorId: string;
  portfolioId: string;
  assignedAt: string;
  releasedAt: string | null;
  releaseType: 'TRANSFER' | 'RETURN' | null;
  releaseReason: string | null;
}

/** `DebtorSheetQueries.DebtorSummary` */
export interface DebtorSummary {
  debtorId: string;
  name: string;
  maskedDocument: string | null;
  personType: PersonType;
  status: DebtorStatus;
  contacts: ContactSummary[];
  creditors: CreditorPosition[];
  totalOpenBalance: Amount;
  maxDaysOverdue: number;
  titleCount: number;
  /** Contratos em que o devedor é coobrigado vigente (credores do escopo). */
  coObligations: CoObligationSummary[];
  /** Garantias dos contratos em que o devedor é principal ou coobrigado. */
  collateral: CollateralSummary[];
}

/** `DebtorSheetQueries.CoObligationSummary` */
export interface CoObligationSummary {
  contractId: string;
  creditorId: string;
  contractExternalId: string;
  role: ObligationRole;
  sinceDate: string | null;
  principalDebtorId: string;
  openBalance: Amount;
  maxDaysOverdue: number;
  titleCount: number;
}

/** `DebtorSheetQueries.CollateralSummary` */
export interface CollateralSummary {
  collateralId: string;
  contractId: string;
  creditorId: string;
  debtorRole: ObligationRole;
  type: string;
  assetSummary: string | null;
  status: string;
  estimatedValue: Amount | null;
  lastAppraisalDate: string | null;
}

export interface ContactSummary {
  contactId: string;
  type: ContactType;
  maskedValue: string;
  label: ContactLabel;
  whatsapp: boolean;
  status: ContactStatus;
  priority: number;
  receipt?: ContactReceiptView | null;
}

export interface CreditorPosition {
  creditorId: string;
  openBalance: Amount;
  maxDaysOverdue: number;
  titles: TitleSummary[];
}

export interface TitleSummary {
  titleId: string;
  portfolioId: string;
  externalId: string;
  installmentNumber: number | null;
  dueDate: string;
  principalAmount: Amount;
  openBalance: Amount;
  status: TitleStatus;
  disputeBlocked: boolean;
  daysOverdue: number;
  /** Parte do total pago recebida diretamente pelo credor. */
  creditorPaidTotal: Amount;
}

export type InstrumentType = 'CONTRACT' | 'CCB' | 'PROMISSORY_NOTE' | 'DUPLICATE' | 'CHECK' | 'DEBT_CONFESSION' | 'OTHER';
export type ObligationRole = 'PRINCIPAL' | 'GUARANTOR_AVAL' | 'GUARANTOR_SURETY' | 'CO_DEBTOR' | 'THIRD_PARTY_COLLATERAL_PROVIDER';

/** `OriginContractUseCases.ContractView` — contrato de origem informado na carga do credor. */
export interface OriginContractView {
  id: string;
  creditorId: string;
  portfolioId: string;
  debtorId: string;
  externalId: string;
  product: string | null;
  signedAt: string | null;
  originalAmount: Amount | null;
  instrumentType: InstrumentType | null;
  executiveTitle: boolean;
}

/** `ObligationPartyUseCases.PartyView` — coobrigados do contrato (documento mascarado). */
export interface ObligationPartyView {
  partyId: string;
  contractId: string;
  debtorId: string;
  name: string;
  maskedDocument: string | null;
  role: ObligationRole;
  sinceDate: string | null;
  endedOn: string | null;
  endReason: string | null;
  active: boolean;
}

/** `TitlePrescriptionUseCases.PrescriptionView` — prescrição estimada por pretensão. */
export interface PrescriptionView {
  titleId: string;
  originContractId: string | null;
  instrumentType: InstrumentType | null;
  executiveTitle: boolean;
  claims: PrescriptionClaimView[];
  interruptions: PrescriptionInterruptionView[];
}

export interface PrescriptionClaimView {
  claim: 'EXECUTION' | 'COLLECTION';
  situation: 'RUNNING' | 'PRESCRIBED';
  ruleId: string | null;
  ruleValidated: boolean;
  legalBasis: string | null;
  baseDate: string | null;
  countingStart: string | null;
  termMonths: number;
  estimatedDate: string | null;
  daysRemaining: number;
  lastAlertedFor: string | null;
}

export interface PrescriptionInterruptionView {
  id: string;
  type: 'PROTEST' | 'CITATION' | 'ACKNOWLEDGEMENT' | 'OTHER';
  date: string;
  reference: string | null;
  notes: string | null;
  origin: 'MANUAL' | 'LEGAL';
  originReferenceId: string | null;
  effectiveFor: string[];
  evidence: { fileName: string; contentType: string; size: number; sha256: string } | null;
  recordedAt: string;
  recordedBy: string | null;
}

// ---------------------------------------------------------------- correção manual do valor (decisões 802–813)

export type AmountComponent = 'PRINCIPAL' | 'INTEREST' | 'FINE' | 'FEES' | 'HONORARIUM';
export type AmountAdjustmentReason = 'CALCULATION_ERROR' | 'CREDITOR_CONFIRMATION' | 'DISPUTE_UPHELD' | 'DUPLICATE_CHARGE' | 'CONTRACT_TERMS' | 'PARTIAL_WAIVER' | 'OTHER';
export type AmountAdjustmentStatus = 'PENDING_APPROVAL' | 'APPLIED' | 'REJECTED' | 'CANCELLED';
export type AmountAdjustmentMode = 'WITHIN_LIMIT' | 'DUAL_CONTROL';
export type AmountDivergenceStatus = 'OPEN' | 'KEPT_MANUAL' | 'ACCEPTED_CREDITOR' | 'RESOLVED_BY_CREDITOR' | 'SUPERSEDED';
/** STATUS (fora de cobrança), AGREEMENT (acordo em vigor), PENDING (pedido aguardando aprovação). */
export type AmountAdjustmentBlocker = 'STATUS' | 'AGREEMENT' | 'PENDING';

export interface AmountAdjustmentLine {
  component: AmountComponent;
  previousBalance: number;
  newBalance: number;
  delta: number;
}

export interface AmountAdjustmentView {
  id: string;
  titleId: string;
  creditorId: string;
  status: AmountAdjustmentStatus;
  approvalMode: AmountAdjustmentMode;
  reason: AmountAdjustmentReason;
  note: string;
  disputeId: string | null;
  evidence: { fileName: string; contentType: string; size: number; sha256: string } | null;
  previousPrincipal: number;
  newPrincipal: number;
  previousOpenBalance: number;
  newOpenBalance: number;
  delta: number;
  lines: AmountAdjustmentLine[];
  requestedBy: string;
  requestedByName: string | null;
  requestedAt: string;
  decidedBy: string | null;
  decidedByName: string | null;
  decidedAt: string | null;
  decisionNote: string | null;
  appliedAt: string | null;
  titleLabel: string | null;
}

/** `TitleAmountAdjustmentUseCases.ApprovalView` (tela de aprovação da correção). */
export interface AmountAdjustmentApproval {
  adjustment: AmountAdjustmentView;
  /** Aumento de componente (sempre segunda pessoa), redução acima do limite ou somada às reduções recentes. */
  reason: 'INCREASE' | 'REDUCTION_ABOVE_LIMIT' | 'CUMULATIVE_ABOVE_LIMIT';
  increases: number;
  decreases: number;
  recentReductions: number;
  /** Limite no pedido (pedido antigo: o limite atual). */
  threshold: number;
  excess: number;
  cumulativeWindowDays: number;
  ownRequest: boolean;
  /** Contestação citada no pedido e o que o credor autorizou nela (decisão 1864); nula = sem contestação. */
  dispute: AmountDisputeSupport | null;
}

export interface AmountDisputeSupport {
  id: string;
  /** Nulo quando a contestação não é do título ou do credor (nenhum dado dela vem). */
  standing: 'PENDING' | 'UPHELD' | 'PARTIALLY_UPHELD' | 'REJECTED' | 'WITHDRAWN' | null;
  authorization: 'REFUSED' | 'RETURN' | 'EXCHANGE_OR_REPAIR' | 'DISCOUNT' | 'CANCELLATION' | null;
  creditorAmount: number | null;
  affectedAmount: number | null;
  titleCount: number;
  /** Serve de justificativa: cobre o título, mesmo credor, nem improcedente nem retirada. */
  valid: boolean;
}

/** Abatimento a sugerir a partir da contestação (decisão 1864): só com ela válida e de um único título. */
export function disputeReduction(d: AmountDisputeSupport | null | undefined): { amount: number; source: 'DISCOUNT' | 'AFFECTED' } | null {
  if (!d?.valid || d.titleCount !== 1) {
    return null;
  }
  if (d.authorization === 'DISCOUNT' && d.creditorAmount) {
    return { amount: d.creditorAmount, source: 'DISCOUNT' };
  }
  if ((d.authorization === 'RETURN' || d.authorization === 'CANCELLATION') && d.affectedAmount) {
    return { amount: d.affectedAmount, source: 'AFFECTED' };
  }
  return null;
}

export interface AmountDivergenceView {
  id: string;
  titleId: string;
  creditorId: string;
  status: AmountDivergenceStatus;
  currentPrincipal: number;
  reportedPrincipal: number;
  importBatchId: string | null;
  detectedAt: string;
  lastSeenAt: string;
  occurrences: number;
  resolvedBy: string | null;
  resolvedByName: string | null;
  resolvedAt: string | null;
  resolutionNote: string | null;
  titleLabel: string | null;
}

export interface AmountAdjustmentContext {
  titleId: string;
  components: { component: AmountComponent; balance: number }[];
  principalAmount: number;
  openBalance: number;
  approvalThreshold: number;
  manualPrincipal: boolean;
  creditorPrincipal: number;
  blockers: AmountAdjustmentBlocker[];
  agreementId: string | null;
  pending: AmountAdjustmentView | null;
  openDivergence: AmountDivergenceView | null;
  /** Reduções aplicadas sem segunda pessoa neste título na janela do limite acumulado (somam com a nova correção). */
  recentReductions: number;
  cumulativeWindowDays: number;
}

export interface AmountAdjustmentHistory {
  titleId: string;
  adjustments: AmountAdjustmentView[];
  divergences: AmountDivergenceView[];
}

export interface AmountAdjustmentRequest {
  components: Partial<Record<AmountComponent, number>>;
  reason: AmountAdjustmentReason;
  note: string;
  disputeId: string | null;
}

export interface AmountAdjustmentSettings {
  approvalThreshold: number;
  customized: boolean;
  updatedAt: string | null;
  /** Aumento aguardando a confirmação de outra pessoa (o limite vigente não muda até lá). */
  proposedThreshold: number | null;
  proposedBy: string | null;
  proposedByName: string | null;
  proposedAt: string | null;
  /** Fim do prazo para confirmar a proposta; vencida, não é mais confirmada e o job diário a descarta. */
  proposalExpiresAt: string | null;
  proposalExpired: boolean;
  /** Janela do limite acumulado por título, em dias. */
  cumulativeWindowDays: number;
}
