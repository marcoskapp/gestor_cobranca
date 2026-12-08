/**
 * "Meus pedidos" e as instruções à assessoria no portal do credor (Portal 3, ADR 0018;
 * `CreditorInstructionPortalController`, `/api/creditor/v1/requests` e `/titles/{id}/suspension`).
 */

export type CreditorRequestTheme = 'SUSPEND' | 'RESUME' | 'INFORMATION' | 'DEBTOR_SITUATION' | 'OTHER';
export type CreditorRequestLocation = 'TITLE' | 'CASE' | 'PORTFOLIO' | 'CREDITOR';
export type CreditorRequestEffect = 'INFORMATION' | 'IMMEDIATE' | 'OPERATIONAL' | 'RULE';
export type CreditorRequestSituation = 'RECEIVED' | 'IN_ANALYSIS' | 'DONE' | 'DECLINED' | 'CLOSED';
export type CreditorRequestTab = 'AWAITING_YOU' | 'IN_PROGRESS' | 'DONE';
export type CreditorSuspensionReason =
  | 'DIRECT_NEGOTIATION'
  | 'PAYMENT_UNDER_REVIEW'
  | 'DEBT_UNDER_REVIEW'
  | 'DEBTOR_SITUATION'
  | 'COMMERCIAL_DECISION'
  | 'OTHER';
export type CreditorSuspensionTarget = 'TITLE' | 'CASE';

export interface CreditorRequestItem {
  id: string;
  protocol: string;
  theme: CreditorRequestTheme;
  location: CreditorRequestLocation;
  effect: CreditorRequestEffect;
  situation: CreditorRequestSituation;
  titleId: string | null;
  /** Número do título (nulo fora de título ou quando indisponível). */
  reference: string | null;
  unavailable: boolean;
  portfolioId: string | null;
  openedAt: string;
  /** A assessoria perguntou e aguarda a pessoa do credor. */
  awaitingYou: boolean;
  youRespondBy: string | null;
  agencyRespondsBy: string | null;
  lastMessageAt: string | null;
  sentByYou: boolean;
}

export type CreditorRequestAuthor = 'YOU' | 'TEAM' | 'AGENCY' | 'SYSTEM';

export interface CreditorRequestDocument {
  id: string;
  fileName: string | null;
  size: number;
  status: 'IN_VERIFICATION' | 'AVAILABLE' | 'REJECTED' | 'UNAVAILABLE';
  notScanned: boolean;
  sha256: string | null;
}

export interface CreditorRequestMessage {
  id: string;
  sequenceNumber: number;
  kind: 'TEXT' | 'ACTION_APPLIED' | 'RECLASSIFIED' | 'SITUATION_CHANGED';
  author: CreditorRequestAuthor;
  sentAt: string;
  text: string | null;
  /** Registro do sistema (a tela traduz). */
  systemCode: string | null;
  documents: CreditorRequestDocument[];
}

export interface CreditorRequestDetail {
  item: CreditorRequestItem;
  reasonCode: CreditorSuspensionReason | null;
  canReply: boolean;
  /** A assessoria retomou a cobrança suspensa por este pedido. */
  resumed: boolean;
  messages: CreditorRequestMessage[];
}

export interface CreditorOpenRequest {
  theme: CreditorRequestTheme;
  location: CreditorRequestLocation;
  titleId: string | null;
  portfolioId: string | null;
  text: string;
}

export interface CreditorSuspendRequest {
  reasonCode: CreditorSuspensionReason;
  note: string | null;
  code: string;
}

/** Limites do envio (os mesmos do servidor; documentos pela quarentena da fase C2). */
export const CREDITOR_REQUEST_LIMITS = { files: 5, fileBytes: 10 * 1024 * 1024, text: 4000 } as const;

export const CREDITOR_REQUEST_THEME_LABELS: Record<CreditorRequestTheme, string> = {
  SUSPEND: 'Suspender cobrança',
  RESUME: 'Retomar cobrança',
  INFORMATION: 'Informação',
  DEBTOR_SITUATION: 'Situação do devedor',
  OTHER: 'Outro assunto',
};

/** O que acontece com cada tema (a tela mostra ao escolher). */
export const CREDITOR_REQUEST_THEME_HINTS: Record<CreditorRequestTheme, string> = {
  SUSPEND: 'Na carteira ou no credor inteiro, é um pedido: a assessoria analisa e responde.',
  RESUME: 'A assessoria analisa e retoma a cobrança, ou explica por que não.',
  INFORMATION: 'Fica registrado e a assessoria confirma a leitura.',
  DEBTOR_SITUATION:
    'Falecimento, recuperação judicial, superendividamento ou vulnerabilidade. Vai só para a equipe de conformidade da assessoria.',
  OTHER: 'A assessoria lê, encaminha à área certa e responde.',
};

export const CREDITOR_REQUEST_LOCATION_LABELS: Record<CreditorRequestLocation, string> = {
  TITLE: 'Título',
  CASE: 'Devedor nesta carteira',
  PORTFOLIO: 'Carteira inteira',
  CREDITOR: 'Todas as carteiras',
};

export const CREDITOR_REQUEST_SITUATION_LABELS: Record<CreditorRequestSituation, string> = {
  RECEIVED: 'Recebido',
  IN_ANALYSIS: 'Em análise',
  DONE: 'Concluído',
  DECLINED: 'Recusado',
  CLOSED: 'Encerrado',
};

export const CREDITOR_REQUEST_TAB_LABELS: Record<CreditorRequestTab, string> = {
  AWAITING_YOU: 'Aguardando você',
  IN_PROGRESS: 'Em andamento',
  DONE: 'Concluídos',
};

export const CREDITOR_SUSPENSION_REASON_LABELS: Record<CreditorSuspensionReason, string> = {
  DIRECT_NEGOTIATION: 'Estou negociando direto com o devedor',
  PAYMENT_UNDER_REVIEW: 'Pagamento em conferência',
  DEBT_UNDER_REVIEW: 'Dívida em revisão',
  DEBTOR_SITUATION: 'Situação do devedor',
  COMMERCIAL_DECISION: 'Decisão comercial',
  OTHER: 'Outro motivo',
};

const RELEASE_LABELS: Record<string, string> = {
  CREDITOR_ASKED: 'a seu pedido',
  SITUATION_RESOLVED: 'a situação que motivou a suspensão foi resolvida',
  SUSPENDED_BY_MISTAKE: 'a suspensão foi feita por engano',
  CREDITOR_SYSTEM: 'pelo seu sistema',
};

/** Registro do sistema na conversa, na voz do credor (nunca o código cru). */
export function creditorSystemText(code: string | null): string {
  if (!code) {
    return 'Atualização do pedido.';
  }
  const [kind, detail] = code.split(':');
  switch (kind) {
    case 'TITLE_SUSPENDED':
      return `Cobrança do título suspensa na hora (${reasonText(detail)}).`;
    case 'CASE_SUSPENDED':
      return `Cobrança do devedor nesta carteira suspensa na hora (${reasonText(detail)}).`;
    case 'IN_ANALYSIS':
      return 'A assessoria começou a analisar o pedido.';
    case 'ACKNOWLEDGED':
      return 'A assessoria leu e registrou.';
    case 'COMPLETED':
      return 'A assessoria concluiu o pedido.';
    case 'DECLINED':
      return 'A assessoria recusou o pedido.';
    case 'RECLASSIFIED':
      return `A assessoria passou a tratar o pedido como "${CREDITOR_REQUEST_THEME_LABELS[detail as CreditorRequestTheme] ?? 'outro assunto'}".`;
    case 'RESUMED':
      return `A assessoria retomou a cobrança: ${RELEASE_LABELS[detail] ?? 'motivo registrado'}.`;
    default:
      return 'Atualização do pedido.';
  }
}

function reasonText(code: string | undefined): string {
  const label = code ? CREDITOR_SUSPENSION_REASON_LABELS[code as CreditorSuspensionReason] : undefined;
  return label ? label.charAt(0).toLowerCase() + label.slice(1) : 'motivo registrado';
}
