/** Contratos da API do portal do credor (`/api/creditor/v1`, ADR 0011). */

export type CreditorLoginStatus = 'AUTHENTICATED' | 'MFA_REQUIRED' | 'PASSWORD_CHANGE_REQUIRED';

export interface CreditorMe {
  userId: string;
  name: string;
  email: string;
  role: string;
  roleLabel: string;
  permissions: string[];
  creditorId: string;
  creditorName: string;
  tenantSlug: string;
  tenantName: string;
  lastLoginAt: string | null;
  /** Endereço atual do credor da sessão (`/credor/<assessoria>/<siteSlug>`); nulo: só o endereço da assessoria. */
  siteSlug: string | null;
}

export interface CreditorLoginResponse {
  status: CreditorLoginStatus;
  accessToken: string | null;
  accessTokenExpiresAt: string | null;
  stepToken: string | null;
  me: CreditorMe | null;
}

export interface CreditorActivationStart {
  name: string;
  account: string;
  creditorName: string;
  tenantName: string;
  secret: string;
  otpAuthUri: string;
  /** Endereço atual do credor da conta: a tela troca para ele antes de mostrar a marca (o convite pode ser antigo). */
  siteSlug: string | null;
}

export interface CreditorSite {
  slug: string;
  name: string;
}

/** Marca própria do credor (`GET /sites/{assessoria}/{credor}`): cores `#RRGGBB` e a versão do logotipo. */
export interface CreditorBrand {
  creditorName: string | null;
  primaryColor: string | null;
  accentColor: string | null;
  logoVersion: string | null;
}

/**
 * Entrada do portal: nome da assessoria e a marca do credor. Endereço de credor desconhecido, sem portal liberado ou
 * desativado responde igual ao endereço neutro (marca nula) — o corpo nunca repete o endereço.
 */
export interface CreditorEntry {
  name: string;
  brand: CreditorBrand | null;
}

/** Permissões do portal (espelho de `Permission.CREDITOR_ONLY`). */
export const CreditorPermission = {
  OVERVIEW: 'CREDITOR_PORTAL_OVERVIEW',
  STATEMENT_RESPOND: 'CREDITOR_STATEMENT_RESPOND',
  DISPUTE_RESPOND: 'CREDITOR_DISPUTE_RESPOND',
  PAYMENT_REPORT: 'CREDITOR_PAYMENT_REPORT',
  ACTIVITY_VIEW: 'CREDITOR_ACTIVITY_VIEW',
  RECONCILIATION_EXPORT: 'CREDITOR_RECONCILIATION_EXPORT',
  DEBTOR_NAME_VIEW: 'CREDITOR_DEBTOR_NAME_VIEW',
  REQUEST_SEND: 'CREDITOR_REQUEST_SEND',
  TITLE_SUSPEND: 'CREDITOR_TITLE_SUSPEND',
  DEBTOR_ANALYSIS_VIEW: 'CREDITOR_DEBTOR_ANALYSIS_VIEW',
} as const;

/** Situação do demonstrativo visível ao credor (só os já enviados). */
export type CreditorStatementStatus = 'SENT' | 'ACKNOWLEDGED' | 'CONTESTED';
/** Quem paga quem: a assessoria repassa ao credor, o credor paga à assessoria, ou nada a pagar. */
export type TransferDirection = 'AGENCY_TO_CREDITOR' | 'CREDITOR_TO_AGENCY' | 'NONE';

export interface CreditorStatementItem {
  id: string;
  sequenceNumber: number;
  periodStart: string;
  periodEnd: string;
  status: CreditorStatementStatus;
  recovered: number;
  netTransfer: number;
  direction: TransferDirection;
  sentAt: string | null;
  respondedAt: string | null;
  /** Prazo para aceitar ou contestar (data do envio + dias da assessoria; só lembrete, sem efeito automático). */
  responseDueOn: string | null;
  /** O prazo venceu e o demonstrativo segue sem resposta (continua "Aguardando sua resposta"). */
  responseOverdue: boolean;
  /** Do líquido, quanto já foi repassado (ou pago à assessoria) e quanto falta. */
  transferred: number;
  outstanding: number;
}

export interface CreditorStatementTotals {
  receivedByAgency: number;
  receivedByCreditor: number;
  reversed: number;
  recovered: number;
  agencyHonorarium: number;
  commission: number;
  fixedFees: number;
  expenses: number;
  adjustments: number;
  netTransfer: number;
}

export interface CreditorStatementFile {
  id: string;
  format: 'CSV' | 'XLSX' | 'PDF';
  fileName: string;
  size: number;
  sha256: string;
  createdAt: string;
}

export interface CreditorStatementDetail {
  statement: CreditorStatementItem;
  totals: CreditorStatementTotals;
  files: CreditorStatementFile[];
  transferred: number;
  outstanding: number;
  responseNote: string | null;
  /** A resposta foi dada pela própria pessoa do credor no portal (e não registrada pela assessoria). */
  respondedInPortal: boolean;
}

export interface CreditorOpenPeriod {
  periodStart: string;
  asOf: string;
  expectedPeriodEnd: string | null;
  recovered: number;
  netTransfer: number;
  direction: TransferDirection;
  calculatedAt: string;
  /** Acumulado por dia do período em aberto (dia 1 = início do período). */
  daily: CreditorDailyPoint[];
  /** Acumulado por dia do período anterior, para comparar no mesmo dia. */
  previousDaily: CreditorDailyPoint[];
}

export interface CreditorDailyPoint {
  day: number;
  date: string;
  recovered: number;
  netTransfer: number;
}

// ------------------------------------------------------------------ Início (fatia 7): indicadores e pendências

/** Período do Início, numa lista fechada (o servidor recusa outro valor). */
export type CreditorPeriod = 'THIS_MONTH' | 'LAST_MONTH' | 'LAST_3_MONTHS' | 'THIS_YEAR';
/** Fonte do Início fora do ar nesta resposta: a seção dela vem nula. */
export type CreditorOverviewSource = 'INDICATORS' | 'TRANSFER';

export interface CreditorRecovery {
  recovered: number;
  /** Parte do recuperado paga diretamente a você (já dentro de `recovered`). */
  paidToCreditor: number;
  previousRecovered: number;
  previousPaidToCreditor: number;
}

export interface CreditorMonthlyRecovery {
  /** `AAAA-MM` */
  month: string;
  recovered: number;
  paidToCreditor: number;
}

export interface CreditorPortfolioShare {
  /** Nulos na linha "Outros". */
  portfolioId: string | null;
  name: string | null;
  recovered: number;
  /** Soma das demais carteiras e do recebido sem carteira. */
  others: boolean;
}

export interface CreditorBalance {
  amount: number;
  titles: number;
  referenceDate: string;
}

export interface CreditorAgreements {
  onTrack: number;
  active: number;
  /** Fração de 0 a 1; nula sem acordo em vigor. */
  ratio: number | null;
  /** Abaixo de 80%. */
  alert: boolean;
  referenceDate: string;
}

export interface CreditorTransferEstimate {
  periodStart: string;
  asOf: string;
  expectedPeriodEnd: string | null;
  netTransfer: number;
  direction: TransferDirection;
  calculatedAt: string;
}

/** `GET /api/creditor/v1/overview?period=` */
export interface CreditorOverview {
  period: CreditorPeriod;
  from: string | null;
  to: string | null;
  previousFrom: string | null;
  previousTo: string | null;
  /** Instante em que o servidor montou a resposta ("Atualizado às"). */
  generatedAt: string;
  /** "Dados até" dos indicadores (nulo: ainda sem atualização). */
  dataUntil: string | null;
  recovery: CreditorRecovery | null;
  /** Sempre os 6 últimos meses, o corrente incluído. */
  monthly: CreditorMonthlyRecovery[] | null;
  /** As 5 carteiras com mais recuperado e "Outros". */
  byPortfolio: CreditorPortfolioShare[] | null;
  balance: CreditorBalance | null;
  agreements: CreditorAgreements | null;
  transfer: CreditorTransferEstimate | null;
  unavailable: CreditorOverviewSource[];
}

export type CreditorAwaitingKind = 'DISPUTE' | 'STATEMENT' | 'PAYMENT_REJECTED';
export type CreditorAwaitingSource = 'DISPUTES' | 'STATEMENTS' | 'PAYMENTS';

export interface CreditorAwaitingItem {
  kind: CreditorAwaitingKind;
  id: string;
  /** Prazo (data, sem hora); nulo no pagamento recusado. */
  dueOn: string | null;
  overdue: boolean;
  dueSoon: boolean;
  /** A pessoa da sessão pode resolver (senão o item é do time). */
  youCanAct: boolean;
  dispute: { protocol: string; type: string } | null;
  statement: { sequenceNumber: number; periodStart: string; periodEnd: string } | null;
  payment: { paidOn: string; amount: number; rejectionReason: CreditorRejectionReason | null; decidedAt: string | null } | null;
}

/** `GET /api/creditor/v1/awaiting` (sem cache; mesmos filtros das listas de destino). */
export interface CreditorAwaiting {
  /** Todos os itens que dependem do credor (pode passar dos itens devolvidos). */
  total: number;
  dueSoon: number;
  overdue: number;
  /** `requests`: pedidos (instruções) com pergunta da assessoria aguardando a resposta da pessoa ("Meus pedidos"). */
  counts: { disputes: number; statements: number; rejectedPayments: number; requests?: number };
  /** Até 50: vencidos primeiro, depois pelo prazo, depois os sem prazo. */
  items: CreditorAwaitingItem[];
  unavailable: CreditorAwaitingSource[];
}

// ------------------------------------------------------------------ Minha atividade (fatia 7)

export type CreditorActivityScope = 'own' | 'team';
export type CreditorActivityAction =
  | 'STATEMENT_ACKNOWLEDGED'
  | 'STATEMENT_CONTESTED'
  | 'DISPUTE_RESPONDED'
  | 'PAYMENT_REPORTED'
  | 'SIGNED_IN'
  | 'SIGNED_OUT'
  | 'PASSWORD_CHANGED'
  | 'MFA_ENROLLED'
  | 'FILE_DOWNLOADED'
  | 'FILE_EXPORTED'
  | 'DISPUTE_RETURN_REPORTED'
  | 'DISPUTE_MESSAGE_SENT'
  | 'DEBTOR_NAME_VIEWED'
  | 'DEBTOR_ANALYSIS_VIEWED'
  | 'REQUEST_SENT'
  | 'REQUEST_MESSAGE_SENT'
  | 'TITLE_SUSPENDED'
  | 'CASE_SUSPENDED';
export type CreditorActivityReference =
  | 'STATEMENT'
  | 'DISPUTE'
  | 'PAYMENT'
  | 'STATEMENT_FILE'
  | 'DISPUTE_DOCUMENT'
  | 'TITLE'
  | 'REQUEST';

export interface CreditorActivityItem {
  occurredAt: string;
  action: CreditorActivityAction;
  /** Feita pela própria pessoa da sessão. */
  mine: boolean;
  personName: string | null;
  referenceType: CreditorActivityReference | null;
  referenceId: string | null;
}

/** `GET /api/creditor/v1/activity?scope=own|team&before=&size=` */
export interface CreditorActivityPage {
  scope: 'OWN' | 'TEAM';
  /** Janela da consulta (90 dias). */
  windowDays: number;
  nextCursor: string | null;
  items: CreditorActivityItem[];
}

/** Contestações no portal do credor (fatia 5): só as em que a assessoria pediu a posição do credor. */
export type CreditorDisputeSituation = 'AWAITING_YOU' | 'ANSWERED' | 'CLOSED';
export type CreditorDisputeOutcome = 'UPHELD' | 'REJECTED' | 'PARTIALLY_UPHELD' | 'WITHDRAWN';
export type CreditorDisputePosition = 'CONFIRMS_DEBT' | 'ACCEPTS_CLAIM' | 'PARTIAL' | 'INFORMATION';
/** Quem levou a resposta: a pessoa do credor no portal, a integração do credor ou a assessoria (de outro canal). */
export type CreditorDisputeResponseOrigin = 'CREDITOR_PORTAL' | 'INTEGRATION' | 'AGENCY';

export interface CreditorDisputeItem {
  id: string;
  protocol: string;
  type: string;
  situation: CreditorDisputeSituation;
  outcome: CreditorDisputeOutcome | null;
  openedAt: string;
  disputedAmount: number;
  titleCount: number;
  requestedDueDate: string | null;
  overdue: boolean;
  lastResponseAt: string | null;
  closedAt: string | null;
}

export interface CreditorDisputeTitle {
  /** Abre a ficha do título no portal. */
  titleId: string;
  externalId: string;
  installmentNumber: number | null;
  dueDate: string | null;
  openBalance: number | null;
}

/** Quem escreveu a mensagem: você, outra pessoa do seu time (sem nome) ou a assessoria (com `authorName`). */
export type CreditorMessageAuthor = 'YOU' | 'TEAM' | 'AGENCY';
/** Situação do documento anexado a uma mensagem. */
export type CreditorMessageDocumentStatus = 'IN_VERIFICATION' | 'AVAILABLE' | 'REJECTED' | 'UNAVAILABLE';

export interface CreditorMessageDocument {
  id: string;
  fileName: string | null;
  size: number;
  status: CreditorMessageDocumentStatus;
  /** Liberado sem verificação de malware (destacar). */
  notScanned: boolean;
  /** Só quando disponível. */
  sha256: string | null;
  /** Enviado pela assessoria (decisão 1893 revista). */
  fromAgency: boolean;
  /** A pessoa pode baixar (documento da assessoria só para quem responde contestações). */
  downloadable: boolean;
}

export interface CreditorDisputeMessage {
  id: string;
  sequenceNumber: number;
  /** TEXT ou o registro do pedido formal da assessoria. */
  kind: 'TEXT' | 'FORMAL_REQUEST_SENT';
  author: CreditorMessageAuthor;
  /** Forma reduzida do nome de quem respondeu na assessoria ("Ana S."); nula fora da assessoria ou se não encontrado. */
  authorName: string | null;
  sentAt: string;
  /** Nulo no registro do pedido formal e depois do apagamento pelo prazo de guarda. */
  text: string | null;
  documents: CreditorMessageDocument[];
}

/** Mensagens da contestação com a assessoria (fase C2). */
export interface CreditorDisputeMessages {
  /** A contestação foi encerrada: só leitura. */
  readOnly: boolean;
  awaitingAgency: boolean;
  /** "A assessoria responde até" (nulo se não aguarda). */
  agencyDueOn: string | null;
  agencyOverdue: boolean;
  messages: CreditorDisputeMessage[];
}

export interface CreditorDisputeDocument {
  id: string;
  fileName: string;
  size: number;
  sha256: string;
}

export interface CreditorDisputeRequest {
  id: string;
  sequenceNumber: number;
  sentAt: string | null;
  requestedDueDate: string;
  awaiting: boolean;
  overdue: boolean;
  subject: string;
  body: string;
  documents: CreditorDisputeDocument[];
}

export interface CreditorDisputeResponse {
  id: string;
  requestId: string | null;
  position: CreditorDisputePosition;
  origin: CreditorDisputeResponseOrigin;
  /** Só o resumo escrito no portal; o que a assessoria registrou de outro canal fica com ela. */
  note: string | null;
  receivedAt: string;
  documents: CreditorDisputeDocument[];
  documentsInVerification: number;
  documentsRejected: number;
  commercialOutcome: CreditorCommercialOutcome | null;
  outcomeAmount: number | null;
  returnDueDate: string | null;
}

export type CreditorProductRequest = 'RETURN' | 'EXCHANGE' | 'REPAIR' | 'DISCOUNT';
export type CreditorCommercialOutcome = 'REFUSED' | 'RETURN_ACCEPTED' | 'EXCHANGE_OR_REPAIR' | 'DISCOUNT' | 'CANCELLATION';

/** Dados estruturados da alegação de produto ou serviço (nunca o relato do devedor). */
export interface CreditorProductClaim {
  invoiceNumber: string | null;
  receivedOn: string | null;
  request: CreditorProductRequest;
  affectedAmount: number | null;
}

export interface CreditorDisputeDetail {
  dispute: CreditorDisputeItem;
  titles: CreditorDisputeTitle[];
  requests: CreditorDisputeRequest[];
  responses: CreditorDisputeResponse[];
  /** Só na contestação de produto ou serviço com os dados informados. */
  product: CreditorProductClaim | null;
  /** Etapa da devolução na assessoria (decisão 1863); nula = não aguardou devolução. */
  productReturn: CreditorProductReturn | null;
}

export interface CreditorProductReturn {
  status: 'AWAITING' | 'RECEIVED' | 'NOT_RETURNED' | 'CANCELLED';
  dueDate: string;
  overdue: boolean;
  receivedOn: string | null;
  /** Declaração de recebimento mais recente do credor (fase C1); nula = nenhuma. */
  report: CreditorReturnReport | null;
  /** Início da espera (yyyy-MM-dd): o recebimento informado não pode ser anterior. */
  awaitedOn: string;
}

export type CreditorReturnReportOutcome = 'RECEIVED' | 'NOT_RECEIVED';

/** Declaração de recebimento do produto devolvido: sem efeito até a assessoria confirmar (fase C1). */
export interface CreditorReturnReport {
  outcome: CreditorReturnReportOutcome;
  reportedOn: string | null;
  reportedAt: string;
  /** Feita pela própria pessoa (as do time aparecem sem o nome). */
  mine: boolean;
  /** OPEN = a assessoria confirma; DECLINED vem com o motivo. */
  status: 'OPEN' | 'CONFIRMED' | 'DECLINED' | 'SUPERSEDED';
  decidedAt: string | null;
  declineReason: string | null;
}

/** Limites da declaração de recebimento (os mesmos do servidor). */
export const RETURN_REPORT_NOTE_MAX = 1000;

export const CREDITOR_DISPUTE_TYPE_LABELS: Record<string, string> = {
  NOT_RECOGNIZED: 'Dívida não reconhecida',
  ALREADY_PAID: 'Alegação de pagamento',
  WRONG_AMOUNT: 'Valor incorreto',
  FRAUD: 'Suspeita de fraude',
  PRESCRIBED: 'Alegação de prescrição',
  PRODUCT_OR_SERVICE: 'Produto ou serviço',
  OTHER: 'Outro motivo',
};

export const CREDITOR_DISPUTE_POSITION_LABELS: Record<CreditorDisputePosition, string> = {
  CONFIRMS_DEBT: 'Confirmo a dívida',
  ACCEPTS_CLAIM: 'O devedor tem razão',
  PARTIAL: 'O devedor tem razão em parte',
  INFORMATION: 'Só envio informação ou documentos',
};

export const CREDITOR_PRODUCT_REQUEST_LABELS: Record<CreditorProductRequest, string> = {
  RETURN: 'Devolver e cancelar a compra',
  EXCHANGE: 'Trocar',
  REPAIR: 'Consertar',
  DISCOUNT: 'Abatimento no valor',
};

export const CREDITOR_COMMERCIAL_OUTCOME_LABELS: Record<CreditorCommercialOutcome, string> = {
  REFUSED: 'Recuso: o produto não tem defeito',
  RETURN_ACCEPTED: 'Aceito a devolução',
  EXCHANGE_OR_REPAIR: 'Troco ou conserto',
  DISCOUNT: 'Dou abatimento no valor',
  CANCELLATION: 'Cancelo sem devolução',
};

/** Desfechos que combinam com cada posição (mesma regra do servidor). */
export const CREDITOR_OUTCOMES_BY_POSITION: Record<CreditorDisputePosition, CreditorCommercialOutcome[]> = {
  CONFIRMS_DEBT: ['REFUSED'],
  ACCEPTS_CLAIM: ['RETURN_ACCEPTED', 'EXCHANGE_OR_REPAIR', 'CANCELLATION'],
  PARTIAL: ['EXCHANGE_OR_REPAIR', 'DISCOUNT'],
  INFORMATION: [],
};

export const CREDITOR_DISPUTE_OUTCOME_LABELS: Record<CreditorDisputeOutcome, string> = {
  UPHELD: 'Encerrada a favor do devedor',
  REJECTED: 'Encerrada: a cobrança segue',
  PARTIALLY_UPHELD: 'Encerrada: devedor com razão em parte',
  WITHDRAWN: 'Encerrada: o devedor desistiu',
};

/** Pagamento direto informado pela pessoa do credor (fatia 6): sempre em análise pela assessoria. */
export type CreditorPaymentStatus = 'IN_REVIEW' | 'CONFIRMED' | 'REJECTED' | 'REVERSED';
export type CreditorPaymentMethod = 'PIX' | 'BOLETO' | 'CARD' | 'TRANSFER' | 'CASH' | 'OTHER';
export type CreditorRejectionReason = 'PROOF_INVALID' | 'AMOUNT_OR_DATE_MISMATCH' | 'WRONG_TITLES' | 'DUPLICATE' | 'OTHER';

export interface CreditorTitleMatch {
  number: string;
  installmentNumber: number | null;
  dueDate: string | null;
  openBalance: number;
  /** O título está num acordo: o valor vai para as parcelas em aberto do acordo. */
  underAgreement: boolean;
}

export interface CreditorReportedPayment {
  id: string;
  status: CreditorPaymentStatus;
  amount: number;
  paidOn: string;
  method: CreditorPaymentMethod;
  titleNumbers: string[];
  reference: string | null;
  informedAt: string;
  decidedAt: string | null;
  rejectionReason: CreditorRejectionReason | null;
}

export interface CreditorPaymentReportRequest {
  titleNumbers: string[];
  amount: number;
  paidOn: string;
  method: CreditorPaymentMethod;
  reference: string | null;
  note: string | null;
  code: string;
}

export const CREDITOR_PAYMENT_METHOD_LABELS: Record<CreditorPaymentMethod, string> = {
  PIX: 'Pix',
  BOLETO: 'Boleto',
  CARD: 'Cartão',
  TRANSFER: 'Transferência',
  CASH: 'Dinheiro',
  OTHER: 'Outro',
};

export const CREDITOR_REJECTION_REASON_LABELS: Record<CreditorRejectionReason, string> = {
  PROOF_INVALID: 'O comprovante não permite confirmar o pagamento (ilegível, incompleto ou de outra operação).',
  AMOUNT_OR_DATE_MISMATCH: 'O valor ou a data do comprovante não conferem com o informado.',
  WRONG_TITLES: 'Os títulos informados não correspondem ao pagamento.',
  DUPLICATE: 'Este pagamento já estava registrado.',
  OTHER: 'A assessoria não pôde confirmar o pagamento. Fale com a assessoria para os detalhes.',
};

// ---------------------------------------------------------------- o que entrou no demonstrativo e arquivo de baixas

/** Tipo de movimento prestado ao credor (pagamento, estorno, desconto concedido no pagamento e o estorno dele). */
export type CreditorMovementKind = 'PAYMENT' | 'REVERSAL' | 'DISCOUNT' | 'DISCOUNT_REVERSAL';
export type CreditorTitleStatus = 'OPEN' | 'SETTLED' | 'SUSPENDED' | 'CANCELLED' | 'RETURNED';
export type CreditorAgreementStatus = 'FORMALIZED' | 'IN_PAYMENT' | 'SETTLED' | 'BROKEN' | 'CANCELLED' | 'RENEGOTIATED';

export const CREDITOR_MOVEMENT_KINDS: readonly CreditorMovementKind[] = ['PAYMENT', 'REVERSAL', 'DISCOUNT', 'DISCOUNT_REVERSAL'];

export const CREDITOR_MOVEMENT_KIND_LABELS: Record<CreditorMovementKind, string> = {
  PAYMENT: 'Pagamento',
  REVERSAL: 'Estorno',
  DISCOUNT: 'Desconto',
  DISCOUNT_REVERSAL: 'Estorno do desconto',
};

/** Divisão do valor entre os componentes do título. */
export interface CreditorMovementComponents {
  principal: number;
  interest: number;
  fine: number;
  /** Encargos (inclui a correção monetária). */
  fees: number;
  honorarium: number;
}

/**
 * Um movimento × título de um demonstrativo (`GET /statements/{id}/movements`). O `id` é o mesmo `id_movimento` do
 * arquivo de baixas. Os valores da apuração (honorários, comissão, tarifa, efeito no repasse) vêm nulos no desconto e
 * enquanto a apuração não saiu.
 */
export interface CreditorMovement {
  id: string;
  kind: CreditorMovementKind;
  /** Abre a ficha do título no portal. */
  titleId: string;
  /** Movimento estornado (no estorno e no estorno do desconto). */
  reversesId: string | null;
  /** Demonstrativo em que o movimento estornado foi prestado. */
  reversedStatementId: string | null;
  reversedStatementSequence: number | null;
  /** Data do pagamento ou do estorno. */
  occurredOn: string;
  paidOn: string;
  titleReference: string | null;
  /** Titular anonimizado: a referência não é mostrada. */
  referenceMasked: boolean;
  contractReference: string | null;
  agreementId: string | null;
  agreementAmount: number | null;
  agreementInstallmentCount: number | null;
  /** Parcelas do acordo pagas por este movimento. */
  installmentNumbers: number[];
  method: CreditorPaymentMethod | null;
  receivedBy: 'AGENCY' | 'CREDITOR';
  /** Nulo quando a divisão não está disponível ("valor total, sem divisão"). */
  components: CreditorMovementComponents | null;
  /** Negativo nos estornos. */
  total: number;
  agencyHonorarium: number | null;
  creditorHonorarium: number | null;
  commission: number | null;
  /** Percentual (10.0000 = 10%). */
  commissionRate: number | null;
  commissionRule: string | null;
  fixedFee: number | null;
  /** Efeito do movimento no repasse. */
  transferEffect: number | null;
  /** Situação do título avulso logo depois do movimento. */
  titleStatusAfter: CreditorTitleStatus | null;
  /** Situação do acordo logo depois do movimento. */
  agreementStatusAfter: CreditorAgreementStatus | null;
  currentTitleStatus: CreditorTitleStatus | null;
}

/** Somas do demonstrativo inteiro por tipo (independentes do filtro e da página); pagamentos + estornos = recuperado. */
export interface CreditorMovementTotals {
  payments: number;
  reversals: number;
  discounts: number;
  discountReversals: number;
}

/** Página de movimentos com as somas do demonstrativo e o movimento achado pelo `focus` (nulo se não está nele). */
export interface CreditorMovementPage {
  content: CreditorMovement[];
  /** Página efetivamente devolvida (com `focus`, a que contém o movimento). */
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  totals: CreditorMovementTotals;
  focusId: string | null;
}

// ---------------------------------------------------------------- consulta de títulos (Portal 2)

/** Situação do título em linguagem do credor (lista fechada; o texto fica em `title-situation.ts`). */
export type CreditorTitleSituationCode =
  | 'IN_COLLECTION'
  | 'IN_AGREEMENT'
  | 'NOT_IN_COLLECTION'
  | 'SUSPENDED_BY_YOU'
  | 'REPORTED_BY_YOU'
  | 'DISPUTED'
  | 'CONFORMITY'
  | 'LEGAL'
  | 'SUSPENDED_BY_AGENCY'
  | 'SETTLED'
  | 'CANCELLED'
  | 'RETURNED'
  | 'UNAVAILABLE';

export interface CreditorTitleSituation {
  code: CreditorTitleSituationCode;
  /** Só em CANCELLED (código do motivo; nulo sem motivo). */
  cancellationReason: string | null;
  /** Só em REPORTED_BY_YOU: o que o credor informou na carga. */
  reportedKind: 'PAID' | 'CANCELLED' | null;
  /** Só em IN_AGREEMENT. */
  paidInstallments: number | null;
  installmentCount: number | null;
}

export interface CreditorPortfolioOption {
  id: string;
  name: string;
}

export interface CreditorTitleListItem {
  titleId: string;
  /** Número do título no credor (com `/parcela` quando houver). */
  reference: string;
  /** Titular com dados eliminados: referência mascarada. */
  masked: boolean;
  contractReference: string | null;
  installmentNumber: number | null;
  documentMasked: string | null;
  situation: CreditorTitleSituation;
  openBalance: number;
  dueDate: string;
  portfolio: CreditorPortfolioOption;
  underAgreement: boolean;
}

/** Fonte fora do ar numa resposta da consulta de títulos. */
export type CreditorTitleSource = 'CASES' | 'AGREEMENTS' | 'PAYMENTS' | 'MOVEMENTS' | 'DISPUTES';

export interface CreditorTitleSearchRequest {
  term: string;
  portfolioId: string | null;
  situation: CreditorTitleSituationCode | null;
  cursor: string | null;
}

export interface CreditorTitleSearchResult {
  items: CreditorTitleListItem[];
  nextCursor: string | null;
  unavailable: CreditorTitleSource[];
}

export interface CreditorTitleAgreement {
  status: CreditorAgreementStatus;
  total: number;
  discountAmount: number;
  installmentCount: number;
  paidCount: number;
  overdueCount: number;
  next: { number: number; dueDate: string; amount: number } | null;
  createdOn: string;
}

export interface CreditorTitleMovement {
  /** Com o demonstrativo enviado: o movimento em destaque na ficha do demonstrativo. */
  movementId: string | null;
  kind: CreditorMovementKind;
  occurredOn: string;
  paidOn: string;
  amount: number;
  receivedBy: 'AGENCY' | 'CREDITOR';
  /** Nulo: ainda entra no próximo demonstrativo. */
  statementId: string | null;
  statementSequence: number | null;
}

export interface CreditorTitleReportedPayment {
  id: string;
  status: 'IN_REVIEW' | 'REJECTED';
  amount: number;
  paidOn: string;
  informedAt: string;
  decidedAt: string | null;
  rejectionReason: CreditorRejectionReason | null;
}

export interface CreditorTitleDispute {
  openedOn: string;
  situation: 'IN_PROGRESS' | 'CLOSED';
  /** Só quando a assessoria pediu a posição do credor (abre a ficha da contestação). */
  disputeId: string | null;
}

export interface CreditorTitleDetail {
  titleId: string;
  reference: string;
  masked: boolean;
  contractReference: string | null;
  installmentNumber: number | null;
  documentMasked: string | null;
  dueDate: string;
  principal: number;
  openBalance: number;
  portfolio: CreditorPortfolioOption;
  situation: CreditorTitleSituation;
  lastContactOn: string | null;
  /** Informação ao lado da situação (não é situação). */
  paymentInReview: boolean;
  agreements: CreditorTitleAgreement[];
  movements: CreditorTitleMovement[];
  reportedPayments: CreditorTitleReportedPayment[];
  disputes: CreditorTitleDispute[];
  /** Presente: a pessoa pode informar pagamento deste título (já conferido). */
  paymentReport: CreditorTitleMatch | null;
  canShowDebtorName: boolean;
  unavailable: CreditorTitleSource[];
  /** O título está suspenso (por qualquer origem): suspender "só o título" não cabe, só a cobrança do devedor. */
  titleSuspended?: boolean;
  /** Pedido de origem da suspensão que você (ou o seu time) fez pelo portal e ainda vale (situação SUSPENDED_BY_YOU). */
  suspensionRequestId?: string | null;
}

/** `POST /titles/{id}/debtor-name`: nulo = dados do titular eliminados. */
export interface CreditorDebtorName {
  name: string | null;
}

// ------------------------------------------------------------------ ficha "Devedor" (ADR 0020)

/** Tipos de fato da linha do tempo da ficha "Devedor" (filtros da tela). */
export type CreditorDebtorEventType = 'TITLES' | 'ATTENDANCE' | 'AGREEMENTS' | 'PAYMENTS' | 'DISPUTES' | 'REQUESTS' | 'LEGAL';
/** Período da linha do tempo: 12 meses (padrão), tudo ou personalizado. */
export type CreditorDebtorPeriod = 'LAST_12_MONTHS' | 'ALL' | 'CUSTOM';

export interface CreditorDebtorIndicators {
  openBalance: number;
  titlesInCollection: number;
  titlesTotal: number;
  /** Acordo em vigor mais recente; nulo sem acordo em vigor ou com a fonte fora do ar. */
  activeAgreement: { installmentCount: number; paidCount: number; titleId: string | null } | null;
  lastAttendedOn: string | null;
}

/** Fonte da situação dos títulos fora do ar (a situação aparece como "Indisponível agora"). */
export type CreditorDebtorTitleSource = 'CASES' | 'AGREEMENTS';

export interface CreditorDebtorTitlePage {
  items: CreditorTitleListItem[];
  nextCursor: string | null;
  unavailable: CreditorDebtorTitleSource[];
}

/**
 * `GET /titles/{id}/debtor`: a ficha do devedor do título, só com fatos do credor da sessão. Nunca o devedor interno,
 * o nome (vem só por "Mostrar nome") nem o documento em claro. `viewToken`: passe da abertura para as páginas seguintes
 * (cabeçalho `X-Debtor-View`; só na memória da tela).
 */
export interface CreditorDebtorAnalysis {
  anchorTitleId: string;
  documentMasked: string | null;
  company: boolean;
  canShowDebtorName: boolean;
  indicators: CreditorDebtorIndicators;
  titles: CreditorDebtorTitlePage;
  /** Títulos todos devolvidos: os fatos param neste dia. */
  visibleUntil: string | null;
  /** Indicadores fora do ar (ATTENDANCE, AGREEMENTS). */
  unavailable: string[];
  viewToken: string;
  /** Referência do título de onde a ficha foi aberta (trilha); nula ou mascarada quando o número tem dado pessoal. */
  anchorReference: string | null;
  anchorReferenceMasked: boolean;
}

export interface CreditorDebtorTimelineItem {
  occurredOn: string;
  type: CreditorDebtorEventType;
  kind: string;
  titleId: string | null;
  reference: string | null;
  referenceMasked: boolean;
  amount: number | null;
  installmentNumber: number | null;
  installmentCount: number | null;
  /** Origem da suspensão, quem recebeu o pagamento, a situação do informe ou o local do pedido. */
  detail: string | null;
  requestId: string | null;
  protocol: string | null;
  theme: string | null;
  situation: string | null;
  disputeId: string | null;
  byYou: boolean;
}

export interface CreditorDebtorTimeline {
  items: CreditorDebtorTimelineItem[];
  /** Nulo sem mais itens ou com fonte fora do ar (aí a tela oferece "Tentar novamente"). */
  nextCursor: string | null;
  unavailable: CreditorDebtorEventType[];
  from: string | null;
  until: string;
}

export interface CreditorDebtorTimelineFilter {
  types: CreditorDebtorEventType[];
  period: CreditorDebtorPeriod;
  from: string | null;
  to: string | null;
  portfolioId: string | null;
}
