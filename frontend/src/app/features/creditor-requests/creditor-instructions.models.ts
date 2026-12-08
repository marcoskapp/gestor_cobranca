/**
 * Instruções do credor na assessoria (Portal 3, ADR 0018; `CreditorInstructionController`,
 * `/api/v1/creditor-requests/instructions`). O servidor decide quem vê e age em cada tema (roteamento por tema e
 * local); a tela só mostra as ações que ele devolve.
 */
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { DeskDocument } from './creditor-requests.models';

export type InstructionTheme = 'SUSPEND' | 'RESUME' | 'INFORMATION' | 'DEBTOR_SITUATION' | 'OTHER';
export type InstructionLocation = 'TITLE' | 'CASE' | 'PORTFOLIO' | 'CREDITOR';
export type InstructionEffect = 'INFORMATION' | 'IMMEDIATE' | 'OPERATIONAL' | 'RULE';
export type InstructionSituation = 'RECEIVED' | 'IN_ANALYSIS' | 'DONE' | 'DECLINED' | 'CLOSED';
/** Filtro de situação da central (inclui os recortes de trabalho). */
export type InstructionSituationFilter =
  | 'OPEN'
  | 'RECEIVED'
  | 'IN_ANALYSIS'
  | 'AWAITING_CREDITOR'
  | 'TO_ACKNOWLEDGE'
  | 'DONE'
  | 'DECLINED'
  | 'CLOSED';
export type InstructionAction =
  | 'TAKE'
  | 'ACKNOWLEDGE'
  | 'COMPLETE'
  | 'DECLINE'
  | 'REPLY'
  | 'RECLASSIFY'
  | 'RESUME_TITLE'
  | 'RESUME_CASE';

export interface InstructionRow {
  id: string;
  protocol: string;
  creditorId: string;
  theme: InstructionTheme;
  routedTheme: InstructionTheme;
  location: InstructionLocation;
  effect: InstructionEffect;
  situation: InstructionSituation;
  /** Suspensão na hora ainda sem "Ciente". */
  toAcknowledge: boolean;
  awaitingCreditor: boolean;
  titleId: string | null;
  titleReference: string | null;
  caseId: string | null;
  portfolioId: string | null;
  assigneeUserId: string | null;
  openedAt: string;
  agencyDueOn: string | null;
  overdue: boolean;
  lastMessageAt: string | null;
  /** O usuário só lê (triagem e acompanhamento). */
  readOnly: boolean;
}

export interface InstructionMessage {
  id: string;
  sequenceNumber: number;
  kind: 'TEXT' | 'ACTION_APPLIED' | 'RECLASSIFIED' | 'SITUATION_CHANGED';
  authorType: 'CREDITOR' | 'USER' | 'SYSTEM';
  authorId: string | null;
  authorName: string | null;
  sentAt: string;
  text: string | null;
  systemCode: string | null;
  anonymized: boolean;
  documents: DeskDocument[];
}

export interface InstructionView {
  row: InstructionRow;
  reasonCode: string | null;
  effectReference: string | null;
  acknowledgedAt: string | null;
  acknowledgedBy: string | null;
  acknowledgedByName: string | null;
  assigneeName: string | null;
  /** A suspensão na hora ainda vale (título ou caso). */
  creditorHoldActive: boolean;
  actions: InstructionAction[];
  messages: InstructionMessage[];
}

export interface InstructionFilter {
  theme: InstructionTheme | null;
  location: InstructionLocation | null;
  situation: InstructionSituationFilter | null;
  creditorId: string | null;
  mine: boolean;
  overdue: boolean;
}

export const INSTRUCTION_THEME_LABELS: Record<InstructionTheme, string> = {
  SUSPEND: 'Suspender cobrança',
  RESUME: 'Retomar cobrança',
  INFORMATION: 'Informação',
  DEBTOR_SITUATION: 'Situação do devedor',
  OTHER: 'Outro assunto',
};

export const INSTRUCTION_LOCATION_LABELS: Record<InstructionLocation, string> = {
  TITLE: 'Título',
  CASE: 'Caso (devedor na carteira)',
  PORTFOLIO: 'Carteira',
  CREDITOR: 'Credor inteiro',
};

export const INSTRUCTION_SITUATION_FILTER_LABELS: Record<InstructionSituationFilter, string> = {
  OPEN: 'Abertos',
  RECEIVED: 'Recebidos',
  IN_ANALYSIS: 'Em análise',
  AWAITING_CREDITOR: 'Aguardando o credor',
  TO_ACKNOWLEDGE: 'Suspensões sem "Ciente"',
  DONE: 'Concluídos',
  DECLINED: 'Recusados',
  CLOSED: 'Encerrados',
};

export const INSTRUCTION_EFFECT_LABELS: Record<InstructionEffect, string> = {
  INFORMATION: 'Registro: leia e marque "Ciente"',
  IMMEDIATE: 'Valeu na hora: confira e marque "Ciente"',
  OPERATIONAL: 'Execute pelo fluxo de sempre e conclua',
  RULE: 'Mudança de regra: decida e conclua ou recuse',
};

export const INSTRUCTION_REASON_LABELS: Record<string, string> = {
  DIRECT_NEGOTIATION: 'Negociação direta do credor com o devedor',
  PAYMENT_UNDER_REVIEW: 'Pagamento em conferência pelo credor',
  DEBT_UNDER_REVIEW: 'Dívida em revisão pelo credor',
  DEBTOR_SITUATION: 'Situação do devedor informada pelo credor',
  COMMERCIAL_DECISION: 'Decisão comercial do credor',
  OTHER: 'Outro motivo do credor',
};

/**
 * Motivo da suspensão fora da ficha do pedido (título, caso, diálogo de retomada): "Situação do devedor" é dado sensível
 * (LGPD art. 11; SEG-20261207-66) e fica neutro — o detalhe só na ficha do pedido, para quem a abre.
 */
export function creditorReasonOutsideRequest(code: string | null | undefined): string {
  return !code || code === 'DEBTOR_SITUATION' ? SENSITIVE_REASON_TEXT : (INSTRUCTION_REASON_LABELS[code] ?? 'Outro motivo do credor');
}

/** Rótulo do motivo sensível fora do pedido (o servidor o manda nulo; SEG-20261207-68). */
export const SENSITIVE_REASON_TEXT = 'Informado no pedido do credor';

/**
 * "Suspenso em" e "Motivo do credor" (rótulo, nunca o código) para o diálogo de retomada da cobrança suspensa pelo
 * credor no portal, no caso e no título. O servidor manda o motivo sensível nulo (SEG-20261207-68): com a suspensão
 * presente e sem motivo, "Informado no pedido do credor". O formatador vem do componente (criado no contexto de
 * injeção: o `AppDatePipe` usa `inject`).
 */
export function creditorSuspensionDetails(since: string | null | undefined, reasonCode: string | null | undefined,
                                          dates: AppDatePipe): { label: string; value: string }[] {
  const details: { label: string; value: string }[] = [];
  if (since) {
    details.push({ label: 'Suspenso em', value: dates.transform(since) });
  }
  if (reasonCode || since) {
    details.push({ label: 'Motivo do credor', value: reasonCode ? creditorReasonOutsideRequest(reasonCode) : SENSITIVE_REASON_TEXT });
  }
  return details;
}

/** Motivo da retomada da cobrança suspensa pelo credor (lista fechada; o credor vê no pedido). */
export const CREDITOR_RELEASE_REASON_LABELS: Record<string, string> = {
  CREDITOR_ASKED: 'O credor pediu a retomada',
  SITUATION_RESOLVED: 'A situação que motivou a suspensão foi resolvida',
  SUSPENDED_BY_MISTAKE: 'A suspensão foi feita por engano',
};

/** Temas para os quais a reclassificação pode mudar (o servidor confere). */
export const RECLASSIFY_THEMES: readonly InstructionTheme[] = ['RESUME', 'INFORMATION', 'OTHER'];

/** Registro do sistema na conversa, para a assessoria (nunca o código cru). */
export function instructionSystemText(code: string | null): string {
  if (!code) {
    return 'Atualização do pedido.';
  }
  const [kind, detail] = code.split(':');
  switch (kind) {
    case 'TITLE_SUSPENDED':
      return `O credor suspendeu na hora a cobrança do título (${(INSTRUCTION_REASON_LABELS[detail] ?? 'motivo registrado').toLowerCase()}).`;
    case 'CASE_SUSPENDED':
      return `O credor suspendeu na hora a cobrança do caso (${(INSTRUCTION_REASON_LABELS[detail] ?? 'motivo registrado').toLowerCase()}).`;
    case 'IN_ANALYSIS':
      return 'Pedido assumido para análise.';
    case 'ACKNOWLEDGED':
      return 'Marcado como "Ciente".';
    case 'COMPLETED':
      return 'Pedido concluído.';
    case 'DECLINED':
      return 'Pedido recusado.';
    case 'RECLASSIFIED':
      return `Reclassificado para "${INSTRUCTION_THEME_LABELS[detail as InstructionTheme] ?? 'outro assunto'}".`;
    case 'RESUMED':
      return `Cobrança retomada: ${(CREDITOR_RELEASE_REASON_LABELS[detail] ?? 'pelo sistema do credor').toLowerCase()}.`;
    default:
      return 'Atualização do pedido.';
  }
}
