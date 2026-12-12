/** Mensagens do credor na assessoria (fase C2; `CreditorRequestController`, `/api/v1/creditor-requests`). */

export type DeskDocumentStatus = 'PENDING_SCAN' | 'AVAILABLE' | 'REJECTED' | 'FAILED' | 'REMOVED';

export interface DeskDocument {
  id: string;
  /** Nulo depois da anonimização do devedor ou do prazo de retenção. */
  fileName: string | null;
  contentType: string;
  size: number;
  sha256: string;
  status: DeskDocumentStatus;
  verdict: 'CLEAN' | 'NOT_SCANNED' | 'INFECTED' | null;
  /** Evidência criada pela juntada (nula = não juntado). */
  evidenceId: string | null;
  attachedAt: string | null;
  /** Enviado pela assessoria (não pode virar evidência). */
  fromAgency: boolean;
}

export interface DeskMessage {
  id: string;
  sequenceNumber: number;
  kind: 'TEXT' | 'FORMAL_REQUEST_SENT';
  /** CREDITOR (pessoa do credor), USER (assessoria) ou SYSTEM. */
  authorType: 'CREDITOR' | 'USER' | 'SYSTEM';
  authorId: string | null;
  /** Nome do usuário da assessoria (nulo para o credor e o sistema). */
  authorName: string | null;
  sentAt: string;
  /** Nulo no pedido formal e depois do apagamento (prazo de retenção, ou anonimização numa instrução). */
  text: string | null;
  anonymized: boolean;
  documents: DeskDocument[];
}

export interface DeskConversation {
  /** Conversa aberta (ou a última); nula se o credor ainda não escreveu. */
  requestId: string | null;
  disputeId: string;
  /** Aceita resposta (contestação aberta). */
  open: boolean;
  awaitingAgency: boolean;
  awaitingAgencySince: string | null;
  agencyDueOn: string | null;
  overdue: boolean;
  messages: DeskMessage[];
}

export type CreditorRequestSituation = 'AWAITING' | 'ANSWERED' | 'CLOSED';

export interface CreditorRequestQueueItem {
  requestId: string;
  disputeId: string;
  protocol: string;
  creditorId: string;
  situation: CreditorRequestSituation;
  awaitingAgencySince: string | null;
  agencyDueOn: string | null;
  overdue: boolean;
  lastMessageAt: string | null;
  lastCreditorMessageAt: string | null;
}

export interface CreditorRequestFilter {
  situation: CreditorRequestSituation | null;
  creditorId: string | null;
  mine: boolean;
  overdue: boolean;
}

export const CREDITOR_REQUEST_SITUATION_LABELS: Record<CreditorRequestSituation, string> = {
  AWAITING: 'Sem resposta',
  ANSWERED: 'Respondida',
  CLOSED: 'Encerrada',
};

export const DESK_DOCUMENT_STATUS_LABELS: Record<DeskDocumentStatus, string> = {
  PENDING_SCAN: 'em verificação de segurança',
  AVAILABLE: 'disponível',
  REJECTED: 'recusado pela verificação de segurança',
  FAILED: 'sem verificação (não liberado)',
  REMOVED: 'removido (prazo de guarda vencido)',
};

/** Limite da resposta da assessoria (o mesmo do servidor; só texto). */
export const CREDITOR_REPLY_MAX = 4000;
/** Documentos da resposta ao credor (os mesmos limites do servidor; decisão 1893 revista). */
export const CREDITOR_REPLY_FILES = { files: 5, fileBytes: 10 * 1024 * 1024 } as const;
export const CREDITOR_REPLY_ACCEPT = '.pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg';
