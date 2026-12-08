/** Contratos de `/api/v1/analytics/...` (records do backend; valores monetários como número ou texto). */

export type Money = number | string;

/** Indicador com denominador explícito; `value` nulo quando indisponível. */
export interface Ratio {
  value: Money | null;
  numerator: Money | null;
  denominator: Money | null;
  unavailableReason: string | null;
}

export interface ReportMeta {
  from: string;
  to: string;
  groupBy: string;
  dataUntil: string | null;
  notApplicableFilters: string[];
  peopleRestricted: boolean;
  unavailableMetrics: string[];
  /** Corte PF/PJ aplicado (`INDIVIDUAL`, `COMPANY`); vazio = todos os tipos ou o painel não tem o corte. */
  personTypes: string[];
}

export interface CountRow {
  key: string;
  label: string;
  count: number;
}

export interface DatasetFreshness {
  dataset: string;
  dataUntil: string | null;
  refreshedAt: string | null;
  durationMs: number;
  rowCount: number;
}

export interface PortfolioTotals {
  portfolioAmount: Money;
  openTitles: number;
  overdueAmount: Money;
  overdueTitles: number;
  overdueShare: Ratio;
  caseOpenBalance: Money;
  eligibleBalance: Money;
  eligibleShare: Ratio;
  openCases: number;
  eligibleCases: number;
  pendingQueueCases: number;
  pendingQueueBalance: Money;
  pendingQueueShare: Ratio;
}

export interface PortfolioRow {
  key: string;
  label: string;
  portfolioAmount: Money;
  openTitles: number;
  overdueAmount: Money;
  overdueShare: Ratio;
  eligibleBalance: Money;
  openCases: number;
  eligibleCases: number;
}

export interface CaseStatusRow {
  status: string;
  cases: number;
  openBalance: Money;
  eligibleBalance: Money;
  eligibleCases: number;
}

export interface QueueRow {
  queueId: string;
  label: string;
  cases: number;
  eligibleBalance: Money;
}

export interface PortfolioReport {
  meta: ReportMeta;
  referenceDate: string | null;
  totals: PortfolioTotals;
  byCreditor: PortfolioRow[];
  byPortfolio: PortfolioRow[];
  byDelayBucket: PortfolioRow[];
  /** `INDIVIDUAL`, `COMPANY` e `-` (não informado). */
  byPersonType: PortfolioRow[];
  casesByStatus: CaseStatusRow[];
  pendingQueue: QueueRow[];
}

export interface RecoveryTotals {
  recoveredGross: Money;
  reversed: Money;
  recoveredNet: Money;
  receipts: number;
  recoveryRate: Ratio;
  reversalShare: Ratio;
}

export interface RecoveryRow {
  key: string;
  label: string;
  recoveredGross: Money;
  reversed: Money;
  recoveredNet: Money;
  receipts: number;
  recoveryRate: Ratio;
}

export interface RecoveryReport {
  meta: ReportMeta;
  totals: RecoveryTotals;
  rows: RecoveryRow[];
  timeToReceipt: { agreements: number; averageDays: Money | null; medianDays: Money | null; p90Days: Money | null };
  cost: { commissionPerReal: Ratio; monthFrom: string | null; monthTo: string | null; statements: number };
}

export interface Funnel {
  effectiveContacts: number;
  proposals: number;
  agreements: number;
  firstInstallmentsPaid: number;
  contactToProposal: Ratio;
  proposalToAgreement: Ratio;
  agreementToFirstInstallment: Ratio;
  contactToAgreement: Ratio;
}

export interface BreakRate {
  windowDays: number;
  matured: number;
  broken: number;
  rate: Ratio;
}

export interface ConversionRow {
  key: string;
  label: string;
  effectiveContacts: number | null;
  proposals: number | null;
  agreements: number;
  agreedAmount: Money;
  paidAmount: Money;
  paidShare: Ratio;
  firstInstallmentsPaid: number;
  firstInstallmentRate: Ratio;
  contactToAgreement: Ratio;
}

export interface ConversionReport {
  meta: ReportMeta;
  funnel: Funnel;
  quality: {
    agreements: number;
    agreedAmount: Money;
    paidAmount: Money;
    paidShare: Ratio;
    installmentsPaid: number;
    installmentsPaidAmount: Money;
    renegotiations: number;
    renegotiationRate: Ratio;
    breaks: BreakRate[];
  };
  rows: ConversionRow[];
}

export interface ProductivityRow {
  key: string;
  label: string;
  workedCases: number;
  attempts: number;
  effectiveContacts: number;
  contactRate: Ratio;
  answeredCalls: number;
  talkSeconds: number;
  averageHandlingSeconds: Ratio;
  loggedHours: Money;
  agreements: number;
  agreementsPerLoggedHour: Ratio;
  recoveredNet: Money;
}

export interface ProductivityReport {
  meta: ReportMeta;
  total: ProductivityRow;
  rows: ProductivityRow[];
}

export interface ReliabilityReport {
  meta: ReportMeta;
  integrations: {
    paymentInstructions: number;
    paymentInstructionsFailed: number;
    instructionFailureRate: Ratio;
    instructionFailuresByCode: CountRow[];
    calls: number;
    callsFailed: number;
    callFailureRate: Ratio;
    statementImports: number;
    statementImportsFailed: number;
  };
  messages: {
    outbound: number;
    failed: number;
    failureRate: Ratio;
    failuresByCode: CountRow[];
    statementLines: number;
    duplicateStatementLines: number;
    duplicateLineRate: Ratio;
    duplicatePaymentDivergences: number;
    slaBreaches: number;
  };
  reconciliation: {
    opened: number;
    openedByType: CountRow[];
    openNow: number;
    openNowAmount: Money;
    resolved: number;
    medianResolutionHours: Money | null;
  };
  jobs: { deadNow: number; deadByType: CountRow[]; finishedInPeriod: number; deadInPeriod: number; deadRate: Ratio } | null;
  imports: {
    batches: number;
    failed: number;
    failureRate: Ratio;
    medianSeconds: Money | null;
    p95Seconds: Money | null;
    rowsRead: number;
    rowsWithError: number;
    rowErrorRate: Ratio;
  };
}

/** Filtros comuns dos painéis (estado da URL). Listas vazias = sem filtro. */
export interface AnalyticsFilter {
  from: string;
  to: string;
  creditorIds: string[];
  portfolioIds: string[];
  operatorIds: string[];
  teamIds: string[];
  channels: string[];
  /** Tipo de pessoa do devedor (`INDIVIDUAL` ou `COMPANY`; a barra escolhe um só). Vazio = todos. */
  personTypes: string[];
  groupBy: string | null;
}

/** Contestações (F21): volume, prazos, procedência, canal com o credor e backlog por responsável. */
export interface DisputeTotals {
  opened: number;
  resolved: number;
  withdrawn: number;
  openNow: number;
  overdueNow: number;
  averageResolutionDays: Money | null;
  withinDeadline: Ratio;
  upheldRate: Ratio;
  creditorRequestsSent: number;
  creditorRequestsAnswered: number;
  averageCreditorResponseHours: Money | null;
  creditorAwaitingNow: number;
  creditorOverdueNow: number;
}

export interface DisputeRow {
  key: string;
  label: string;
  opened: number;
  resolved: number;
  upheld: number;
  upheldRate: Ratio;
  withinDeadline: Ratio;
  averageResolutionDays: Money | null;
  openNow: number;
  overdueNow: number;
  creditorRequestsAnswered: number;
  averageCreditorResponseHours: Money | null;
}

/** `key`: id do responsável ou `-` (sem responsável). */
export interface DisputeBacklogRow {
  key: string;
  label: string;
  open: number;
  overdue: number;
  internalOverdue: number;
  awaitingCreditor: number;
}

export interface DisputeReport {
  meta: ReportMeta;
  referenceDate: string;
  totals: DisputeTotals;
  byType: DisputeRow[];
  byOrigin: DisputeRow[];
  byCreditor: DisputeRow[];
  backlog: DisputeBacklogRow[];
}

export interface CompanyAlertTotals {
  openNow: number;
  openBranchOnly: number;
  openedInPeriod: number;
  openedBranchOnly: number;
  treated: number;
  dismissed: number;
  dismissRate: Ratio;
  averageDaysToTreat: Money | null;
  medianDaysToTreat: Money | null;
  p90DaysToTreat: Money | null;
  closedOtherwise: number;
}

export interface CompanyAlertSituationRow {
  kind: 'REGISTRATION' | 'INSOLVENCY';
  situation: string;
  open: number;
  openBranchOnly: number;
}

export interface CompanyAttempts {
  attempts: number;
  withOpenAlert: number;
  share: Ratio;
  /** Contato efetivo (pessoa certa) nas tentativas com e sem alerta aberto (decisão 1996). */
  effectiveWithAlert: number;
  effectiveRateWithAlert: Ratio;
  effectiveWithoutAlert: number;
  effectiveRateWithoutAlert: Ratio;
}

/** Alertas da Receita (qualificação do devedor PJ; indicadores.md §11). */
export interface CompanyAlertReport {
  meta: ReportMeta;
  referenceDate: string;
  totals: CompanyAlertTotals;
  openBySituation: CompanyAlertSituationRow[];
  /** `UP_TO_7`, `D8_30`, `OVER_30`. */
  openByAge: CountRow[];
  closedByReason: CountRow[];
  attempts: CompanyAttempts;
  exit: CompanyCollectionExit;
  returned: CompanyTitleReturn;
}

/**
 * Títulos de empresa devolvidos ao credor no período com alerta de CNPJ baixado ou inapto aberto, e os dias da abertura
 * do alerta (ou da entrada do título, se veio depois) até a devolução.
 */
export interface CompanyTitleReturn {
  titles: number;
  averageDays: number | null;
  medianDays: number | null;
}

/** Empresas baixadas ou inaptas que saíram da cobrança no período (alerta fechado por falta de título em cobrança). */
export interface CompanyCollectionExit {
  companies: number;
  averageDays: number | null;
  medianDays: number | null;
}

export type ReportName = 'portfolio' | 'recovery' | 'conversion' | 'productivity' | 'reliability' | 'disputes' | 'company-alerts';
